package net.tfminecraft.rpcharacters.wardrobe;

import org.bukkit.entity.Player;

import net.tfminecraft.rpcharacters.Cache;
import net.tfminecraft.rpcharacters.managers.PlayerManager;
import net.tfminecraft.rpcharacters.objects.PlayerData;
import net.tfminecraft.rpcharacters.persona.DescriptionValidator;
import net.tfminecraft.rpcharacters.persona.PersonaCooldownManager;
import net.tfminecraft.rpcharacters.utils.ClueFormatter;
import net.tfminecraft.rpcharacters.utils.RPTexts;
import net.tfminecraft.rpcharacters.utils.Texts;

/**
 * Wardrobe skin descriptions: what others read while a skin is worn, in place of the
 * character description. Shared by the wardrobe menu prompt and the command. Base never
 * has one; the text is saved on the website with the skin.
 */
public final class WardrobeDescriptions {

	static final String COOLDOWN_FIELD = "wardrobe_description";
	static final String DESCRIPTION_COMMAND = "/rpcharacter description";
	static final String WARDROBE_COMMAND = "/rpcharacter wardrobe";
	/** The website keeps at most this many characters, colour codes included. */
	static final int MAX_RAW_LENGTH = 1024;

	private WardrobeDescriptions() {}

	/** Whether the player may set a description on this skin; tells them why not. */
	static boolean canDescribe(Player player, String slotId) {
		if (!player.hasPermission(Cache.personaSetPermission)) {
			Texts.error(player, "wardrobe.not-permission-change-description");
			return false;
		}
		PlayerData pd = PlayerManager.get(player);
		if (pd == null || !pd.hasActiveCharacter()) {
			Texts.error(player, "wardrobe.need-active-character");
			return false;
		}
		WardrobeSnapshot snapshot = WardrobeCache.get(player);
		if (snapshot == null || !pd.getActiveCharacter().getId().equalsIgnoreCase(snapshot.getCharacterId())) {
			Texts.info(player, "wardrobe.wardrobe-still-loading-try");
			return false;
		}
		if (!snapshot.supportsDescriptions()) {
			Texts.error(player, "wardrobe.skin-descriptions-not-available");
			return false;
		}
		if (WardrobeSnapshot.SLOT_BASE.equals(slotId)) {
			Texts.info(player, "wardrobe.base-uses-character-description", "command", DESCRIPTION_COMMAND);
			return false;
		}
		WardrobeSlotData data = snapshot.getSlot(slotId);
		if (data == null || !data.isUnlocked() || !data.isFilled()) {
			Texts.error(player, "wardrobe.skin-slot-empty-locked");
			return false;
		}
		return true;
	}

	/**
	 * Check and save {@code raw} ("clear" removes it) for the skin.
	 * @return false when the text itself was refused, so a chat prompt can ask again
	 */
	static boolean submit(Player player, String slotId, String raw) {
		if (!canDescribe(player, slotId)) {
			return true;
		}
		String trimmed = raw == null ? "" : raw.trim();
		String text = null;
		if (!trimmed.equalsIgnoreCase("clear")) {
			if (isOnCooldown(player)) {
				return true;
			}
			text = player.hasPermission(Cache.personaDescriptionColorsPermission)
				? trimmed
				: ClueFormatter.stripColor(RPTexts.formatGui(trimmed)).trim();
			String error = DescriptionValidator.validate(text);
			if (error != null) {
				RPTexts.send(player, error);
				return false;
			}
			if (text.length() > MAX_RAW_LENGTH) {
				Texts.error(player, "wardrobe.description-too-long-its");
				return false;
			}
			// Applied before the website call, like /rpcharacter description, so repeats wait.
			applyCooldown(player);
		}
		String label = WardrobeService.labelForSlot(WardrobeCache.get(player), slotId);
		boolean clearing = text == null;
		WardrobeService.setDescription(player, slotId, text, error -> {
			if (error != null) {
				RPTexts.send(player, error);
				return;
			}
			if (clearing) {
				Texts.success(player, "wardrobe.others-now-read-character", "label", label);
				return;
			}
			Texts.success(player, "wardrobe.description-saved-others-read", "label", label);
		});
		return true;
	}

	/** Line after equipping a skin, so players learn the feature where they change skins. */
	static void sendEquipHint(Player player, String slotId) {
		WardrobeSnapshot snapshot = WardrobeCache.get(player);
		if (snapshot == null || !snapshot.supportsDescriptions()
				|| WardrobeSnapshot.SLOT_BASE.equals(slotId)) {
			return;
		}
		WardrobeSlotData data = snapshot.getSlot(slotId);
		if (data != null && data.getDescription() != null) {
			Texts.info(player, "wardrobe.others-now-read-skins");
		} else {
			Texts.tip(player, "wardrobe.shift-click-skin-give", "command", WARDROBE_COMMAND);
		}
	}

	/** Line after /rpcharacter description while a non-Base skin is worn. */
	public static void sendCharacterDescriptionHint(Player player) {
		WardrobeSlotData worn = WardrobeService.wornDescribableSlot(player);
		if (worn == null) {
			return;
		}
		String label = WardrobeService.labelForSlot(WardrobeCache.get(player), worn.getSlot());
		if (worn.getDescription() != null) {
			Texts.info(player, "wardrobe.while-wear-others-read", "label", label, "command", WARDROBE_COMMAND);
		} else {
			Texts.tip(player, "wardrobe.main-description-set-one", "label", label, "command", WARDROBE_COMMAND);
		}
	}

	private static boolean isOnCooldown(Player player) {
		if (player.hasPermission(Cache.personaBypassCooldownPermission)) {
			return false;
		}
		PersonaCooldownManager cooldowns = PersonaCooldownManager.get();
		if (!cooldowns.isOnCooldown(player, COOLDOWN_FIELD, Cache.personaDescriptionCooldownSeconds)) {
			return false;
		}
		int remaining = cooldowns.getRemainingSeconds(player, COOLDOWN_FIELD);
		Texts.error(player, "wardrobe.wait-s", "remaining", remaining);
		return true;
	}

	private static void applyCooldown(Player player) {
		if (player.hasPermission(Cache.personaBypassCooldownPermission)) {
			return;
		}
		PersonaCooldownManager.get().applyCooldown(player, COOLDOWN_FIELD, Cache.personaDescriptionCooldownSeconds);
	}
}
