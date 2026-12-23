package net.tfminecraft.rpcharacters.wardrobe;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import net.tfminecraft.tlibs.objects.api.subapi.StringFormatter;

import net.tfminecraft.rpcharacters.Cache;
import net.tfminecraft.rpcharacters.RPCharacters;
import net.tfminecraft.rpcharacters.objects.PermissionGroupDefinition;
import net.tfminecraft.rpcharacters.managers.PlayerManager;
import net.tfminecraft.rpcharacters.objects.PlayerData;
import net.tfminecraft.rpcharacters.objects.RPCharacter;
import net.tfminecraft.rpcharacters.utils.ClueFormatter;
import net.tfminecraft.rpcharacters.utils.RPTexts;
import net.tfminecraft.rpcharacters.utils.Texts;

/**
 * In-game wardrobe picker: green = filled, yellow = empty, red = locked.
 */
public final class WardrobeGui {


	/** Middle row of the 27-slot menu, one button per swappable slot (base, Skin 2 … Skin 5). */
	private static final int[] BUTTON_SLOTS = { 11, 12, 13, 14, 15 };

	private WardrobeGui() {}

	static NamespacedKey slotKey() {
		return new NamespacedKey(RPCharacters.plugin, "wardrobe_slot");
	}
	/** Open GUI if cache ready; otherwise refresh then open. */
	public static void open(Player player) {
		if (player == null || !player.isOnline()) {
			return;
		}
		WardrobeSnapshot snapshot = WardrobeCache.get(player);
		if (snapshot == null) {
			Inventory expectedInventory = player.getOpenInventory().getTopInventory();
			PlayerData owner = PlayerManager.get(player);
			RPCharacter expectedCharacter = owner != null ? owner.getActiveCharacter() : null;
			Texts.info(player, "wardrobe-menu.loading-wardrobe-opening-when");
			WardrobeService.refreshActiveAsync(player, () -> {
				if (!player.isOnline()
						|| player.getOpenInventory().getTopInventory() != expectedInventory) {
					return;
				}
				PlayerData current = PlayerManager.get(player);
				if (current == null || current.getActiveCharacter() != expectedCharacter) {
					return;
				}
				if (WardrobeCache.get(player) != null) {
					openNow(player);
				} else {
					Texts.error(player, "wardrobe-menu.could-not-load-wardrobe");
				}
			});
			return;
		}
		openNow(player);
	}

	// Existing GUI text uses the same legacy formatter. Keep the existing legacy text representation, formatting, and exact-string comparisons.
	@SuppressWarnings("deprecation")
	public static void openNow(Player player) {
		WardrobeSnapshot snapshot = WardrobeCache.get(player);
		if (player == null || !player.isOnline() || snapshot == null) {
			return;
		}
		WardrobeDescriptionInput.cancel(player);
		WardrobeGuiHolder holder = new WardrobeGuiHolder(player);
		Inventory inv = Bukkit.createInventory(
			holder,
			27,
			Texts.menuTitle("wardrobe-menu.wardrobe")
		);
		holder.setInventory(inv);
		List<String> slotIds = WardrobeSlots.swappable();
		for (int i = 0; i < slotIds.size() && i < BUTTON_SLOTS.length; i++) {
			inv.setItem(BUTTON_SLOTS[i], buildButton(snapshot, slotIds.get(i)));
		}
		player.openInventory(inv);
	}

	public static void refreshOpen(Player player) {
		if (player == null || !player.isOnline()) {
			return;
		}
		if (!(player.getOpenInventory().getTopInventory().getHolder()
			instanceof WardrobeGuiHolder)) {
			return;
		}
		openNow(player);
	}

	/** Close wardrobe GUI if open (required before skin apply to avoid client desync). */
	public static boolean closeIfOpen(Player player) {
		if (player == null || !player.isOnline()) {
			return false;
		}
		if (!(player.getOpenInventory().getTopInventory().getHolder()
			instanceof WardrobeGuiHolder)) {
			return false;
		}
		player.closeInventory();
		return true;
	}

	public static String readSlotId(ItemStack item) {
		if (item == null || !item.hasItemMeta()) {
			return null;
		}
		String raw = item.getItemMeta().getPersistentDataContainer()
			.get(slotKey(), PersistentDataType.STRING);
		if (raw == null || raw.isBlank()) {
			return null;
		}
		return raw.trim().toLowerCase();
	}

	// Existing GUI text uses the same legacy formatter. Keep the existing legacy text representation, formatting, and exact-string comparisons.
	@SuppressWarnings("deprecation")
	private static ItemStack buildButton(WardrobeSnapshot snapshot, String slotId) {
		WardrobeSlotData data = snapshot.getSlot(slotId);
		boolean unlocked = isUnlocked(snapshot, slotId, data);
		boolean filled = data != null && data.isFilled() && data.canApply();
		boolean active = snapshot.getActiveSlot() != null
			&& snapshot.getActiveSlot().equalsIgnoreCase(slotId);

		Material mat;
		if (!unlocked) {
			mat = Material.RED_CONCRETE;
		} else if (filled) {
			mat = Material.GREEN_CONCRETE;
		} else {
			mat = Material.YELLOW_CONCRETE;
		}

		ItemStack item = new ItemStack(mat);
		ItemMeta meta = item.getItemMeta();
		String label = WardrobeService.labelForSlot(snapshot, slotId);
		List<String> lore = new ArrayList<>();

		if (!unlocked) {
			meta.setDisplayName(Texts.line("wardrobe-menu.locked"));
			lore.add(RPTexts.formatGui(RPTexts.MUTED + label));
			lore.add(getUnlockRequirementLore(minSlotsFor(slotId)));
			if (data != null && data.isFilled()) {
				lore.add(Texts.line("wardrobe-menu.saved-skin-stays-here"));
			}
		} else if (filled) {
			meta.setDisplayName(RPTexts.formatGui(Texts.code("success") + label));
			if (active) {
				lore.add(Texts.line("wardrobe-menu.active"));
			} else {
				lore.add(Texts.line("wardrobe-menu.click-equip"));
			}
			if (snapshot.supportsDescriptions()) {
				addDescriptionLore(lore, slotId, data);
			}
		} else {
			meta.setDisplayName(RPTexts.formatGui(Texts.code("warning") + label));
			lore.add(Texts.line("wardrobe-menu.empty"));
			lore.add(Texts.line("wardrobe-menu.upload-website-character-wardrobe"));
		}

		meta.setLore(lore);
		meta.getPersistentDataContainer().set(
			slotKey(),
			PersistentDataType.STRING,
			slotId
		);
		item.setItemMeta(meta);
		return item;
	}

	@SuppressWarnings("deprecation")
	static void addDescriptionLore(List<String> lore, String slotId, WardrobeSlotData data) {
		lore.add(RPTexts.spacer());
		if (WardrobeSnapshot.SLOT_BASE.equals(slotId)) {
			lore.add(Texts.line("wardrobe-menu.uses-character-description"));
			lore.add(Texts.line("wardrobe-menu.rpcharacter-description"));
			return;
		}
		String description = data != null ? data.getDescription() : null;
		if (description == null) {
			lore.add(Texts.line("wardrobe-menu.uses-character-description"));
		} else {
			lore.add(Texts.line("wardrobe-menu.description-while-worn"));
			for (String line : ClueFormatter.wrapLore(RPTexts.MUTED + description)) {
				lore.add(RPTexts.formatGui(line));
			}
		}
		lore.add(Texts.line("wardrobe-menu.shift-click-set-description"));
	}

	static boolean isUnlocked(
		WardrobeSnapshot snapshot,
		String slotId,
		WardrobeSlotData data
	) {
		if (data != null) {
			return data.isUnlocked();
		}
		// The website lists every slot; this only covers an older site without the newer ones.
		int index = WardrobeSlots.indexOf(slotId);
		return index >= 0 && index < snapshot.getSwappableSlots();
	}

	static int minSlotsFor(String slotId) {
		return WardrobeSlots.requiredSkins(slotId);
	}

	/**
	 * Lowest-tier visible group that grants at least {@code minSlots} wardrobe skins.
	 */
	static Optional<PermissionGroupDefinition> getMinimumVisibleUnlockGroup(
		int minSlots
	) {
		int defaultSlots = Cache.permissionGroupDefaults.getOrDefault(
			PermissionGroupDefinition.KEY_WARDROBE_SKIN_SLOTS,
			1
		);
		return Cache.permissionGroups.stream()
			.filter(PermissionGroupDefinition::isVisible)
			.filter(group -> group.getPerk(
				PermissionGroupDefinition.KEY_WARDROBE_SKIN_SLOTS,
				defaultSlots
			) >= minSlots)
			.min(Comparator.comparingInt(PermissionGroupDefinition::getTier));
	}

	static String getUnlockRequirementLore(int minSlots) {
		Optional<PermissionGroupDefinition> group =
			getMinimumVisibleUnlockGroup(minSlots);
		if (group.isEmpty()) {
			return Texts.line("wardrobe-menu.need-higher-rank");
		}
		String rawName = group.get().getDisplayName();
		if (rawName == null || rawName.isBlank()) {
			rawName = group.get().getId();
		}
		return Texts.line("wardrobe-menu.need-rank", "rank", formatGroupDisplayName(rawName));
	}

	static String formatGroupDisplayName(String raw) {
		if (raw == null || raw.isBlank()) {
			return raw;
		}
		return StringFormatter.formatHex(raw.replace('&', '\u00A7'));
	}

	static String unlockChatMessage(int minSlots) {
		Optional<PermissionGroupDefinition> group =
			getMinimumVisibleUnlockGroup(minSlots);
		if (group.isEmpty()) {
			return Texts.errorText("wardrobe-menu.need-higher-rank-chat");
		}
		String rawName = group.get().getDisplayName();
		if (rawName == null || rawName.isBlank()) {
			rawName = group.get().getId();
		}
		return Texts.errorText("wardrobe-menu.need-rank-chat", "rank", formatGroupDisplayName(rawName));
	}
}
