package net.tfminecraft.rpcharacters.grave;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import net.tfminecraft.rpcharacters.RPCharacters;
import net.tfminecraft.rpcharacters.pvp.PvpStartDeathPolicy;
import net.tfminecraft.rpcharacters.pvp.PvpStartSessions;
import net.tfminecraft.rpcharacters.pvp.PvpStrikeService;
import net.tfminecraft.tlibs.objects.api.subapi.StringFormatter;

public final class GraveDeathListener implements Listener {

	private static final String PROTECT_PERMISSION = "rpchar.grave.protect";

	private final Map<UUID, Map<Integer, ItemStack>> excludedStash = new ConcurrentHashMap<>();
	private final Map<UUID, ItemStack> splitTicket = new ConcurrentHashMap<>();
	private final Map<UUID, List<String>> placedNotice = new ConcurrentHashMap<>();
	private final Set<UUID> keepInventory = ConcurrentHashMap.newKeySet();

	@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
	public void onPlayerDeath(PlayerDeathEvent event) {
		Player victim = event.getEntity();
		if (!GraveLoader.isEnabled()) {
			return;
		}
		if (event.getKeepInventory()) {
			return;
		}
		// The PvP start mark itself ends later, in PermadeathService at MONITOR.
		PvpStrikeService.GraveContext context = PvpStrikeService.graveContext(victim,
				PvpStartSessions.isActive(victim.getUniqueId(), System.currentTimeMillis()));
		UUID killerId = context.killerId() != null ? context.killerId()
				: victim.getKiller() != null ? victim.getKiller().getUniqueId() : null;
		Player killerPlayer = killerId != null ? Bukkit.getPlayer(killerId) : null;
		boolean killedByOther = killerId != null && !killerId.equals(victim.getUniqueId());
		boolean killerCanLoot = killerPlayer != null && killedByOther && GraveLootRules.canLootGrave(killerPlayer);
		// A strike killed the character: everything goes in a grave only the killer can open.
		boolean killerOnly = context.characterDies() && killedByOther;
		boolean unlocked = !killerOnly && context.inPvpStart() && killedByOther && context.evilVictim();
		if (!killerOnly && PvpStartDeathPolicy.keepInventory(context.inPvpStart(), killedByOther, killerCanLoot, unlocked)) {
			// Set on MONITOR, after DenarEconomy's NORMAL handler has dropped the pouch.
			keepInventory.add(victim.getUniqueId());
			return;
		}
		PlayerInventory inventory = victim.getInventory();
		ItemStack[] storage = cloneArray(inventory.getStorageContents());
		ItemStack[] armor = cloneArray(inventory.getArmorContents());
		ItemStack offhand = cloneItem(inventory.getItemInOffHand());
		Map<Integer, ItemStack> stash = new HashMap<>();
		offhand = stripKept(storage, armor, offhand, stash);
		ItemStack[] offhandSlot = new ItemStack[] { offhand };
		ItemStack bundledTicket = null;
		// Insurance can't recover a killer-only grave, so a ticket in a bundle stays an ordinary item there.
		if (!killerOnly && GraveLoader.isInsuranceRequireTicketAtDeath() && GraveLoader.isInsuranceEnabled() && GraveInsuranceTickets.bindableSlot(stash) == null) {
			bundledTicket = GraveInsuranceExtract.pull(storage, armor, offhandSlot, stash.values());
			offhand = offhandSlot[0];
		}
		if (!hasStoreableItems(storage, armor, offhand) && event.getDroppedExp() <= 0) {
			// Ticket extraction may have changed a kept bundle; retain its original contents.
			stash.clear();
			stripKept(cloneArray(inventory.getStorageContents()), cloneArray(inventory.getArmorContents()),
					cloneItem(inventory.getItemInOffHand()), stash);
			if (!stash.isEmpty()) {
				excludedStash.put(victim.getUniqueId(), stash);
				removeStashedDrops(event.getDrops(), stash.values());
			}
			return;
		}

		Block chestBlock = GraveManager.get().findChestBlock(victim, victim.getLocation());
		if (chestBlock == null) {
			return;
		}

		UUID killer = killedByOther ? killerId : null;
		boolean protect = GraveLoader.isProtectByDefault() || victim.hasPermission(PROTECT_PERMISSION);
		int experience = event.getDroppedExp();
		String killerDisplay = GraveKillerDisplay.build(victim, killerPlayer);

		Grave grave = GraveManager.get().spawn(victim, chestBlock, killer, killerDisplay, experience, protect,
				storage, armor, offhand, List.of());
		if (grave == null) {
			return;
		}
		if (killerOnly) {
			grave.setKillerOnly(true);
			grave.flush();
			KillerOnlyGraves.remember(victim.getUniqueId(), grave.getId());
			PvePermakillGraves.forget(victim.getUniqueId());
		} else if (unlocked) {
			// Evil RP victims killed in a PvP start leave their items for anyone to take.
			grave.setLocked(false);
			grave.flush();
			PvePermakillGraves.forget(victim.getUniqueId());
		} else if (!killedByOther) {
			if (!PvePermakillGraves.applyPending(victim.getUniqueId(), grave)) {
				PvePermakillGraves.rememberPveGrave(victim.getUniqueId(), grave.getId());
			}
		} else {
			PvePermakillGraves.forget(victim.getUniqueId());
		}

		// Loose tickets stay unbound and come back at respawn rather than tying up a grave its owner can't open.
		GraveInsuranceTickets.Binding binding = killerOnly || !GraveLoader.isInsuranceRequireTicketAtDeath() ? GraveInsuranceTickets.Binding.NONE
				: GraveInsuranceTickets.bind(stash, grave);
		if (!binding.bound() && bundledTicket != null) {
			ItemStack bound = GraveInsuranceTickets.bindTicket(bundledTicket, grave);
			if (bound != null) {
				binding = new GraveInsuranceTickets.Binding(true, bound);
			}
		}
		if (binding.split() != null) {
			splitTicket.put(victim.getUniqueId(), binding.split());
		}
		if (!stash.isEmpty()) {
			excludedStash.put(victim.getUniqueId(), stash);
		}
		sendPlaced(victim, chestBlock, killerOnly ? GraveLoader.getMessageKillerOnly()
				: unlocked ? GraveLoader.getMessageUnlockedByStrike() : GraveLoader.getMessageUnlockHint(), binding.bound());
		event.setDroppedExp(0);
		event.getDrops().clear();
	}

	@EventHandler(priority = EventPriority.MONITOR)
	public void keepItemsAfterPouchDrop(PlayerDeathEvent event) {
		if (!keepInventory.remove(event.getEntity().getUniqueId()) || event.isCancelled()) {
			return;
		}
		// Paper still spawns getDrops() when keepInventory is set. Clear the copies
		// so the items stay in the inventory, while the pouch DenarEconomy already
		// spawned is left on the ground.
		event.getDrops().clear();
		event.setKeepInventory(true);
	}

	@EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
	public void onPlayerRespawn(PlayerRespawnEvent event) {
		Player player = event.getPlayer();
		KillerOnlyGraves.forget(player.getUniqueId());
		PvePermakillGraves.forget(player.getUniqueId());
		Map<Integer, ItemStack> stashed = excludedStash.remove(player.getUniqueId());
		if (stashed != null && !stashed.isEmpty()) {
			PlayerInventory inventory = player.getInventory();
			for (Map.Entry<Integer, ItemStack> entry : stashed.entrySet()) {
				inventory.setItem(entry.getKey(), entry.getValue());
			}
		}
		ItemStack ticket = splitTicket.remove(player.getUniqueId());
		if (ticket != null) {
			if (RPCharacters.getCharacterBodies() != null && RPCharacters.getCharacterBodies().isRespawning(player)) {
				// Recovery must retain the ticket even if the player quits before the next tick.
				giveTicket(player, ticket, event.getRespawnLocation());
			} else {
				// Wait a tick: later respawn listeners (permadeath) can still move the player.
				Bukkit.getScheduler().runTask(RPCharacters.plugin, () -> giveTicket(player, ticket, player.getLocation()));
			}
		}
		List<String> notices = placedNotice.remove(player.getUniqueId());
		if (notices != null) {
			for (String notice : notices) {
				if (notice != null && !notice.isBlank()) {
					player.sendMessage(notice);
				}
			}
		}
	}

	@EventHandler
	public void onPlayerQuit(PlayerQuitEvent event) {
		UUID playerId = event.getPlayer().getUniqueId();
		KillerOnlyGraves.forget(playerId);
		PvePermakillGraves.forget(playerId);
	}

	private static void removeStashedDrops(List<ItemStack> drops, java.util.Collection<ItemStack> kept) {
		for (ItemStack stack : kept) {
			int remaining = stack.getAmount();
			for (var iterator = drops.iterator(); iterator.hasNext() && remaining > 0;) {
				ItemStack drop = iterator.next();
				if (!stack.isSimilar(drop)) continue;
				int removed = Math.min(remaining, drop.getAmount());
				remaining -= removed;
				if (removed == drop.getAmount()) {
					iterator.remove();
				} else {
					drop.setAmount(drop.getAmount() - removed);
				}
			}
		}
	}

	private static void giveTicket(Player player, ItemStack ticket, Location overflowLocation) {
		if (!player.isOnline()) {
			return;
		}
		for (ItemStack overflow : player.getInventory().addItem(ticket).values()) {
			overflowLocation.getWorld().dropItem(overflowLocation, overflow);
		}
	}

	private static ItemStack stripKept(ItemStack[] storage, ItemStack[] armor, ItemStack offhand,
			Map<Integer, ItemStack> stash) {
		if (storage != null) {
			for (int i = 0; i < storage.length; i++) {
				if (GraveLoader.keepOutOfGrave(i, storage[i])) {
					stash.put(i, storage[i].clone());
					storage[i] = null;
				}
			}
		}
		if (armor != null) {
			for (int i = 0; i < armor.length; i++) {
				int slot = Grave.STORAGE_SLOTS + i;
				if (GraveLoader.keepOutOfGrave(slot, armor[i])) {
					stash.put(slot, armor[i].clone());
					armor[i] = null;
				}
			}
		}
		int offhandSlot = Grave.STORAGE_SLOTS + Grave.ARMOR_SLOTS;
		if (GraveLoader.keepOutOfGrave(offhandSlot, offhand)) {
			stash.put(offhandSlot, offhand.clone());
			return null;
		}
		return offhand;
	}

	private static boolean hasStoreableItems(ItemStack[] storage, ItemStack[] armor, ItemStack offhand) {
		if (storage != null) {
			for (ItemStack item : storage) {
				if (!Grave.isBlank(item)) {
					return true;
				}
			}
		}
		if (armor != null) {
			for (ItemStack item : armor) {
				if (!Grave.isBlank(item)) {
					return true;
				}
			}
		}
		return !Grave.isBlank(offhand);
	}

	private static ItemStack[] cloneArray(ItemStack[] source) {
		ItemStack[] copy = new ItemStack[source.length];
		for (int i = 0; i < source.length; i++) {
			copy[i] = cloneItem(source[i]);
		}
		return copy;
	}

	private static ItemStack cloneItem(ItemStack item) {
		return item != null ? item.clone() : null;
	}

	private void sendPlaced(Player player, Block chest, String hint, boolean insured) {
		List<String> notices = new ArrayList<>();
		String template = GraveLoader.getMessagePlaced();
		if (template != null && !template.isBlank()) {
			String world = chest.getWorld() != null ? chest.getWorld().getName() : "unknown";
			String text = template
					.replace("{x}", Integer.toString(chest.getX()))
					.replace("{y}", Integer.toString(chest.getY()))
					.replace("{z}", Integer.toString(chest.getZ()))
					.replace("{world}", world);
			notices.add(StringFormatter.formatHex(text.replace('&', '\u00A7')));
		}
		if (hint != null && !hint.isBlank()) {
			notices.add(StringFormatter.formatHex(hint.replace('&', '\u00A7')));
		}
		String bound = GraveLoader.getMessageInsuranceBound();
		if (insured && bound != null && !bound.isBlank()) {
			notices.add(StringFormatter.formatHex(bound.replace('&', '\u00A7')));
		}
		if (!notices.isEmpty()) {
			placedNotice.put(player.getUniqueId(), notices);
		}
	}
}
