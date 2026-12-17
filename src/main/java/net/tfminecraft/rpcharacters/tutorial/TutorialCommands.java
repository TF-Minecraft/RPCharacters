package net.tfminecraft.rpcharacters.tutorial;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import net.tfminecraft.rpcharacters.RPCharacters;
import net.tfminecraft.rpcharacters.managers.PlayerManager;
import net.tfminecraft.rpcharacters.objects.PlayerData;
import net.tfminecraft.rpcharacters.utils.Texts;

/** {@code /rpcharacter tutorial dismiss <id>} and {@code /rpcharacter admin tutorial reset <player> [id]}. */
public final class TutorialCommands {

	private TutorialCommands() {
	}

	public static boolean handle(Player player, String[] args) {
		if (args.length != 3 || !args[1].equalsIgnoreCase("dismiss")) {
			Texts.usage(player, "tutorial.usage-rpcharacter-tutorial-dismiss");
			return true;
		}
		return dismiss(player, args[2]);
	}

	public static boolean dismiss(Player player, String id) {
		if (!TutorialService.dismiss(player, id)) {
			Texts.error(player, "tutorial.theres-no-tutorial-called", "id", id);
			return true;
		}
		Texts.success(player, "tutorial.got-wont-see-tutorial");
		return true;
	}

	/** {@code args[actionIndex]} is {@code reset}, followed by the player and an optional tutorial id. */
	public static boolean handleAdmin(CommandSender sender, String[] args, int actionIndex) {
		if (args.length < actionIndex + 2 || !args[actionIndex].equalsIgnoreCase("reset")) {
			Texts.usage(sender, "tutorial.usage-rpcharacter-admin-tutorial");
			return true;
		}
		Player target = Bukkit.getPlayerExact(args[actionIndex + 1]);
		PlayerData pd = target != null ? PlayerManager.get(target) : null;
		if (pd == null) {
			Texts.error(sender, "tutorial.no-player-found");
			return true;
		}
		if (args.length > actionIndex + 2) {
			pd.setTutorialDismissed(args[actionIndex + 2], false);
		} else {
			pd.clearDismissedTutorials();
		}
		RPCharacters.getPlayerManager().savePlayer(target);
		Texts.staff(sender, "tutorial.reset-tutorials-show-again", "player", target.getName());
		return true;
	}
}
