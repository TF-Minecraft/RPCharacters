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

import net.tfminecraft.rpcharacters.loaders.SkillPointTomeLoader;
import net.tfminecraft.rpcharacters.objects.PlayerData;
import net.tfminecraft.rpcharacters.objects.SkillPointTomeDefinition;
import net.tfminecraft.rpcharacters.utils.Texts;
import net.tfminecraft.rpcharacters.mmocore.ClassService;

public class SkillPointTomeListener implements Listener {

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
		SkillPointTomeDefinition tome = SkillPointTomeLoader.resolve(item);
		if (tome == null) {
			return;
		}

		PlayerData pd = PlayerManager.get(player);
		if (pd == null || !pd.hasActiveCharacter()) {
			Texts.denied(player, "tome.need-active-character-skill");
			return;
		}

		event.setCancelled(true);
		if (!ClassService.tryGrantItemSkillPoints(player, tome.getSkillPoints())) {
			Texts.denied(player, "tome.cant-skill-point-tomes");
			return;
		}

		int points = tome.getSkillPoints();
		Texts.reward(player, points == 1 ? "tome.skill-point" : "tome.skill-points", "points", points);
		player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.4f);

		if (item.getAmount() <= 1) {
			player.getInventory().setItemInMainHand(null);
		} else {
			item.setAmount(item.getAmount() - 1);
		}
	}
}
