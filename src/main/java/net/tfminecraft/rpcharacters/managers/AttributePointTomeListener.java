package net.tfminecraft.rpcharacters.managers;

import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import net.tfminecraft.rpcharacters.loaders.AttributePointTomeLoader;
import net.tfminecraft.rpcharacters.objects.AttributePointTomeDefinition;
import net.tfminecraft.rpcharacters.objects.PlayerData;
import net.tfminecraft.rpcharacters.utils.Texts;
import net.tfminecraft.rpcharacters.mmocore.AttributePointService;

public class AttributePointTomeListener implements Listener {

	// Not ignoreCancelled: Bukkit fires air clicks already cancelled. useItemInHand still respects protections.
	@EventHandler(priority = EventPriority.HIGH)
	public void onPlayerInteract(PlayerInteractEvent event) {
		Action action = event.getAction();
		if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) {
			return;
		}
		if (event.getHand() != EquipmentSlot.HAND || event.useItemInHand() == Event.Result.DENY) {
			return;
		}

		Player player = event.getPlayer();
		ItemStack item = player.getInventory().getItemInMainHand();
		AttributePointTomeDefinition tome = AttributePointTomeLoader.resolve(item);
		if (tome == null) {
			return;
		}

		PlayerData pd = PlayerManager.get(player);
		if (pd == null || !pd.hasActiveCharacter()) {
			Texts.denied(player, "tome.need-active-character-attribute");
			return;
		}

		event.setCancelled(true);
		if (!AttributePointService.tryGrantItemAttributePoints(player, tome.getAttributePoints())) {
			Texts.denied(player, "tome.cant-attribute-point-tomes");
			return;
		}

		int points = tome.getAttributePoints();
		Texts.reward(player, points == 1 ? "tome.attribute-point" : "tome.attribute-points", "points", points);
		player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.4f);

		if (item.getAmount() <= 1) {
			player.getInventory().setItemInMainHand(null);
		} else {
			item.setAmount(item.getAmount() - 1);
		}
	}
}
