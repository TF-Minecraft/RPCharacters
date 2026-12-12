package net.tfminecraft.rpcharacters.grave;

import org.bukkit.entity.Player;

import net.tfminecraft.rpcharacters.managers.PlayerManager;
import net.tfminecraft.rpcharacters.objects.PlayerData;
import net.tfminecraft.rpcharacters.objects.RPCharacter;
import net.tfminecraft.rpcharacters.objects.trait.Trait;
import net.tfminecraft.rpcharacters.objects.trait.TraitData;

public final class GraveLootRules {

	private static final String ADMIN_PERMISSION = "rpchar.grave.admin";

	private GraveLootRules() {}

	public static boolean canRecover(Player player, Grave grave) {
		if (player == null || grave == null) {
			return false;
		}
		if (player.hasPermission(ADMIN_PERMISSION)) {
			return true;
		}
		if (grave.isKillerOnly()) {
			return player.getUniqueId().equals(grave.getKiller());
		}
		if (grave.isOwner(player.getUniqueId()) || !grave.isLocked()) {
			return true;
		}
		return PvePermakillGraves.isAlly(player, grave);
	}

	/** Whether this player could take items from a grave they had just made by killing someone. */
	public static boolean canLootGrave(Player player) {
		if (player == null) {
			return false;
		}
		if (player.hasPermission(ADMIN_PERMISSION)) {
			return true;
		}
		return hasCanLootGravesTrait(player);
	}

	public static boolean canSteal(Player player, Grave grave) {
		if (player == null || grave == null || canRecover(player, grave)) {
			return false;
		}
		if (!grave.isLocked() || !hasCanLootGravesTrait(player)) {
			return false;
		}
		return grave.getKiller() != null && grave.getKiller().equals(player.getUniqueId());
	}

	public static boolean hasCanLootGravesTrait(Player player) {
		PlayerData data = PlayerManager.get(player);
		if (data == null || !data.hasActiveCharacter()) {
			return false;
		}
		RPCharacter character = data.getActiveCharacter();
		if (character == null) {
			return false;
		}
		for (Trait trait : character.getTraits()) {
			if (trait == null) {
				continue;
			}
			TraitData traitData = trait.getTraitData();
			if (traitData != null && traitData.canLootGraves()) {
				return true;
			}
		}
		return false;
	}
}
