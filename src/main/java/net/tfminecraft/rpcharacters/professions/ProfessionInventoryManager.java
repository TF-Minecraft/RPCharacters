package net.tfminecraft.rpcharacters.professions;

import java.util.ArrayList;
import java.util.List;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import net.tfminecraft.rpcharacters.Cache;
import net.tfminecraft.rpcharacters.managers.PlayerManager;
import net.tfminecraft.rpcharacters.objects.PlayerData;
import net.tfminecraft.rpcharacters.objects.RPCharacter;
import net.tfminecraft.rpcharacters.RPCharacters;
import net.tfminecraft.rpcharacters.utils.RPTexts;
import net.tfminecraft.rpcharacters.utils.Texts;

public final class ProfessionInventoryManager {

	// Keep the existing legacy text representation, formatting, and exact-string comparisons.
	@SuppressWarnings("deprecation")
	public void openMainMenu(Player player) {
		PlayerData pd = PlayerManager.get(player);
		RPCharacter character = pd != null ? pd.getActiveCharacter() : null;
		if (character == null) {
			Texts.error(player, "profession-menu.need-active-character-professions");
			return;
		}
		Inventory inventory = RPCharacters.plugin.getServer().createInventory(new ProfessionMenuHolder(null), 27,
				Texts.menuTitle("profession-menu.title"));
		int slot = 0;
		for (ProfessionDefinition profession : ProfessionRegistry.getProfessions()) {
			ItemStack menuItem = new ItemStack(profession.getMenuItem());
			ItemMeta meta = menuItem.getItemMeta();
			int freePoints = ProfessionPointService.getFreePoints(player, profession.getId());
			List<String> lore = meta.getLore() != null ? new ArrayList<>(meta.getLore()) : new ArrayList<>();
			lore.add(RPTexts.spacer());
			lore.add(Texts.line("profession-menu.free-points", "points", freePoints));
			meta.setLore(lore);
			menuItem.setItemMeta(meta);
			inventory.setItem(slot++, menuItem);
		}
		ItemStack spentItem = new ItemStack(Material.EMERALD, 1);
		ItemMeta spentMeta = spentItem.getItemMeta();
		spentMeta.setDisplayName(Texts.line("profession-menu.spent-points", "points", character.getTotalSpentPoints(), "max", Cache.professionMaxSpendingPoints));
		spentItem.setItemMeta(spentMeta);
		inventory.setItem(26, spentItem);
		player.openInventory(inventory);
	}

	// Keep the existing legacy text representation, formatting, and exact-string comparisons.
	@SuppressWarnings("deprecation")
	public void openProfessionMenu(Player player, ProfessionDefinition profession) {
		PlayerData pd = PlayerManager.get(player);
		RPCharacter character = pd != null ? pd.getActiveCharacter() : null;
		if (character == null) {
			return;
		}
		Inventory inventory = RPCharacters.plugin.getServer().createInventory(new ProfessionMenuHolder(profession), 54,
				Texts.menuTitle("profession-menu.profession-title", "profession", profession.getName()));
		int slot = 0;
		for (ProfessionUpgradeDefinition upgrade : profession.getUpgrades()) {
			inventory.setItem(slot++, ProfessionLoreBuilder.buildUpgradeItem(upgrade, character));
		}
		ItemStack back = new ItemStack(Material.BARRIER, 1);
		ItemMeta backMeta = back.getItemMeta();
		backMeta.setDisplayName(Texts.button("back"));
		back.setItemMeta(backMeta);
		inventory.setItem(53, back);
		player.openInventory(inventory);
	}

	public static ItemStack unlockedItem(ProfessionUpgradeDefinition upgrade, RPCharacter character) {
		return ProfessionLoreBuilder.buildUpgradeItem(upgrade, character);
	}
}
