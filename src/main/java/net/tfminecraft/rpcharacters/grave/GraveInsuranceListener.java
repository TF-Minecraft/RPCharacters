package net.tfminecraft.rpcharacters.grave;

import java.util.UUID;
import net.tfminecraft.rpcharacters.utils.Texts;

import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

public final class GraveInsuranceListener implements Listener {

	// Right-click-air events arrive already cancelled (no block to use), so check the item use instead.
	@EventHandler(priority = EventPriority.HIGH, ignoreCancelled = false)
	public void onPlayerInteract(PlayerInteractEvent event) {
		Action action = event.getAction();
		if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) {
			return;
		}
		if (event.useItemInHand() == Event.Result.DENY) {
			return;
		}
		if (event.getHand() != EquipmentSlot.HAND) {
			return;
		}
		if (!GraveLoader.isEnabled() || !GraveLoader.isInsuranceEnabled()) {
			return;
		}

		Player player = event.getPlayer();
		ItemStack item = player.getInventory().getItemInMainHand();
		if (!GraveLoader.isInsuranceItem(item)) {
			return;
		}

		event.setCancelled(true);
		Grave grave;
		if (GraveLoader.isInsuranceRequireTicketAtDeath()) {
			UUID boundId = GraveInsuranceTickets.boundGrave(item);
			if (boundId == null) {
				Texts.info(player, "grave.insurance-none");
				return;
			}
			grave = GraveManager.get().getById(boundId);
			if (grave == null) {
				unbind(player, item);
				Texts.info(player, "grave.insurance-gone");
				return;
			}
		} else {
			// Simple tickets can be acquired after death; old bindings do not select the grave.
			grave = GraveManager.get().findNewestByOwner(player.getUniqueId());
			if (grave == null) {
				Texts.info(player, "grave.insurance-no-grave");
				return;
			}
		}
		UUID graveId = grave.getId();
		if (!GraveLootRules.canRecover(player, grave)) {
			Texts.denied(player, "grave.locked");
			return;
		}

		// The grave may be anywhere, so hold its chunk loaded while it is emptied and removed.
		boolean[] recovered = new boolean[1];
		GraveChunkForceLoad.withForcedChunk(grave.getBlockLocation(),
				() -> recovered[0] = GraveRecover.recover(player, grave, player.getLocation()));
		if (!recovered[0] || !GraveLoader.isInsuranceConsume()) {
			if (GraveManager.get().getById(graveId) == null) {
				unbind(player, item);
			}
			return;
		}
		if (item.getAmount() <= 1) {
			player.getInventory().setItemInMainHand(null);
		} else {
			item.setAmount(item.getAmount() - 1);
		}
	}

	private static void unbind(Player player, ItemStack item) {
		GraveInsuranceTickets.unbind(item);
		player.getInventory().setItemInMainHand(item);
	}
}
