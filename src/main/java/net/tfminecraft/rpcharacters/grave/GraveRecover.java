package net.tfminecraft.rpcharacters.grave;

import java.util.Map;
import net.tfminecraft.rpcharacters.utils.Texts;

import org.bukkit.Location;
import org.bukkit.entity.Player;

final class GraveRecover {

	private GraveRecover() {}

	/**
	 * Transfers all grave loot and XP to the player. Overflow drops at {@code overflowAt}.
	 *
	 * @return {@code true} when items or XP were transferred (insurance may consume a charge)
	 */
	static boolean recover(Player player, Grave grave, Location overflowAt) {
		if (grave.isEmpty()) {
			Texts.info(player, "grave.empty");
			GraveManager.get().despawn(grave);
			return false;
		}
		Location dropAt = overflowAt != null ? overflowAt.clone() : graveOverflowLocation(grave, player);
		GraveLootDrop.TransferResult result = GraveLootDrop.transferToPlayer(player, grave, dropAt);
		Texts.success(player, grave.isOwner(player.getUniqueId()) ? "grave.recovered" : "grave.looted");
		if (result.overflowDropped()) {
			Texts.warning(player, "grave.inventory-full");
		}
		GraveManager.get().despawn(grave);
		return result.transferred();
	}

	static Location graveOverflowLocation(Grave grave) {
		Location dropAt = grave.getBlockLocation();
		if (dropAt == null) {
			return null;
		}
		return dropAt.clone().add(0.5, 0.5, 0.5);
	}

	static Location graveOverflowLocation(Grave grave, Player player) {
		Location dropAt = graveOverflowLocation(grave);
		if (dropAt != null) {
			return dropAt;
		}
		return player != null ? player.getLocation() : null;
	}
}
