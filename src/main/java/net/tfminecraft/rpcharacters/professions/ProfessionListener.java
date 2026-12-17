package net.tfminecraft.rpcharacters.professions;

import java.util.HashMap;
import java.util.Map;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;

import net.Indyuce.mmocore.api.event.PlayerLevelChangeEvent;
import net.tfminecraft.rpcharacters.Cache;
import net.tfminecraft.rpcharacters.managers.PlayerManager;
import net.tfminecraft.rpcharacters.objects.PlayerData;
import net.tfminecraft.rpcharacters.objects.RPCharacter;
import net.tfminecraft.rpcharacters.RPCharacters;
import net.tfminecraft.rpcharacters.utils.Texts;

public class ProfessionListener implements Listener {
	public static final Map<Player, String> currentProfessionMenu = new HashMap<>();
	public static final Map<Player, ProfessionUpgradeDefinition> pendingRemoval = new HashMap<>();

	private final ProfessionInventoryManager inventoryManager = new ProfessionInventoryManager();

	// Keep the existing legacy text representation, formatting, and exact-string comparisons.
	@SuppressWarnings("deprecation")
	@EventHandler
	public void onMainMenuClick(InventoryClickEvent event) {
		if (event.getClickedInventory() == null || event.getCurrentItem() == null) {
			return;
		}
		if (!(event.getView().getTopInventory().getHolder() instanceof ProfessionMenuHolder holder)
				|| holder.profession() != null) {
			return;
		}
		event.setCancelled(true);
		if (!event.getClickedInventory().equals(event.getView().getTopInventory())) {
			return;
		}
		if (!(event.getWhoClicked() instanceof Player player)) {
			return;
		}
		String itemName = event.getCurrentItem().getItemMeta().getDisplayName();
		for (ProfessionDefinition profession : ProfessionRegistry.getProfessions()) {
			if (profession.getMenuItem().getItemMeta().getDisplayName().equalsIgnoreCase(itemName)) {
				inventoryManager.openProfessionMenu(player, profession);
				currentProfessionMenu.put(player, profession.getName());
				return;
			}
		}
	}

	// Keep the existing legacy text representation, formatting, and exact-string comparisons.
	@SuppressWarnings("deprecation")
	@EventHandler
	public void onProfessionMenuClick(InventoryClickEvent event) {
		if (event.getClickedInventory() == null || event.getCurrentItem() == null) {
			return;
		}
		if (!(event.getWhoClicked() instanceof Player player)) {
			return;
		}
		String menuName = currentProfessionMenu.get(player);
		if (menuName == null) {
			return;
		}
		if (!(event.getView().getTopInventory().getHolder() instanceof ProfessionMenuHolder holder)
				|| holder.profession() == null) {
			return;
		}
		event.setCancelled(true);
		if (!event.getClickedInventory().equals(event.getView().getTopInventory())) {
			return;
		}
		if (event.getCurrentItem().getType().equals(Material.BARRIER)) {
			inventoryManager.openMainMenu(player);
			currentProfessionMenu.remove(player);
			return;
		}
		PlayerData pd = PlayerManager.get(player);
		RPCharacter character = pd != null ? pd.getActiveCharacter() : null;
		if (character == null) {
			return;
		}
		String itemName = event.getCurrentItem().getItemMeta().getDisplayName();
		for (ProfessionDefinition profession : ProfessionRegistry.getProfessions()) {
			if (!profession.getName().equalsIgnoreCase(menuName)) {
				continue;
			}
			for (ProfessionUpgradeDefinition upgrade : profession.getUpgrades()) {
				if (!upgrade.getMenuItem().getItemMeta().getDisplayName().equalsIgnoreCase(itemName)) {
					continue;
				}
				handleUpgradeClick(player, character, profession, upgrade, event);
				return;
			}
		}
	}

	// Keep the existing legacy text representation, formatting, and exact-string comparisons.
	@SuppressWarnings("deprecation")
	private void handleUpgradeClick(Player player, RPCharacter character, ProfessionDefinition profession,
			ProfessionUpgradeDefinition upgrade, InventoryClickEvent event) {
		if ((long) character.getTotalSpentPoints() + upgrade.getCost() > Cache.professionMaxSpendingPoints
				&& !character.hasProfessionUpgrade(upgrade.getId())) {
			Texts.error(player, "profession.already-maximum-amount-upgrades");
			player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
			return;
		}
		if (character.hasProfessionUpgrade(upgrade.getId())) {
			for (ProfessionUpgradeDefinition other : profession.getUpgrades()) {
				if (character.hasProfessionUpgrade(other.getId()) && other.getRequirements().contains(upgrade.getId())) {
					Texts.error(player, "profession.cannot-remove-upgrade-as");
					return;
				}
			}
			player.closeInventory();
			Texts.warning(player, "profession.sure-want-remove-upgrade");
			Texts.confirm(player, "profession.confirm-type-profession-confirm");
			pendingRemoval.put(player, upgrade);
			new BukkitRunnable() {
				@Override
				public void run() {
					pendingRemoval.remove(player, upgrade);
				}
			}.runTaskLater(RPCharacters.plugin, 1200L);
			return;
		}
		if (ProfessionPointService.getFreePoints(player, profession.getId()) < upgrade.getCost()) {
			Texts.error(player, "profession.cannot-afford-upgrade");
			player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
			return;
		}
		for (String requirement : upgrade.getRequirements()) {
			if (!character.hasProfessionUpgrade(requirement)) {
				Texts.error(player, "profession.not-yet-unlocked-upgrades");
				player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
				return;
			}
		}
		character.addProfessionUpgrade(upgrade.getId());
		ProfessionIntegrator.applyUpgrade(player, upgrade);
		RPCharacters.getPlayerManager().savePlayer(player);
		Texts.success(player, "profession.purchased-points", "upgrade", upgrade.getMenuItem().getItemMeta().getDisplayName(), "cost", upgrade.getCost());
		player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BIT, 1f, 1f);
		event.getClickedInventory().setItem(event.getSlot(),
				ProfessionInventoryManager.unlockedItem(upgrade, character));
		Bukkit.getPluginManager().callEvent(
				new ProfessionUpgradePurchasedEvent(player, character, upgrade.getId(), upgrade.getCost()));
	}

	@EventHandler
	public void onProfessionLevelUp(PlayerLevelChangeEvent event) {
		ProfessionPointService.onProfessionLevelUp(event);
	}
}
