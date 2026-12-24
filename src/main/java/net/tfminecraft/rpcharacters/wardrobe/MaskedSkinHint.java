package net.tfminecraft.rpcharacters.wardrobe;

import java.util.ArrayList;
import java.util.List;

import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import net.tfminecraft.rpcharacters.RPCharacters;
import net.tfminecraft.rpcharacters.identity.MaskService;
import net.tfminecraft.rpcharacters.managers.PlayerManager;
import net.tfminecraft.rpcharacters.objects.PlayerData;
import net.tfminecraft.rpcharacters.objects.RPCharacter;
import net.tfminecraft.rpcharacters.utils.Texts;

/** Tells a player, once per character, that a mask only changes their look with a skin in the Masked slot. */
final class MaskedSkinHint {

	private MaskedSkinHint() {
	}

	static void tellOnce(Player player) {
		if (!MaskService.isMasked(player)) {
			return;
		}
		PlayerData data = PlayerManager.get(player);
		RPCharacter character = data != null ? data.getActiveCharacter() : null;
		WardrobeSnapshot snapshot = WardrobeCache.get(player);
		// Until this character's wardrobe has loaded it is unknown whether the slot is empty; the load calls this again.
		if (character == null || snapshot == null
				|| !character.getId().equalsIgnoreCase(snapshot.getCharacterId())) {
			return;
		}
		WardrobeSlotData masked = snapshot.getSlot(WardrobeSnapshot.SLOT_MASKED);
		if (masked != null && masked.isFilled()) {
			return;
		}
		NamespacedKey key = new NamespacedKey(RPCharacters.plugin, "masked_skin_hint");
		PersistentDataContainer stored = player.getPersistentDataContainer();
		List<String> told = stored.getOrDefault(key, PersistentDataType.LIST.strings(), List.of());
		if (told.contains(character.getId())) {
			return;
		}
		List<String> updated = new ArrayList<>(told);
		updated.add(character.getId());
		stored.set(key, PersistentDataType.LIST.strings(), updated);
		Texts.tip(player, "wardrobe.mask-keeps-skin");
	}
}
