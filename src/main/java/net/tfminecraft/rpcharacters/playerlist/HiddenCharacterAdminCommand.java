package net.tfminecraft.rpcharacters.playerlist;

import java.util.Locale;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import net.tfminecraft.rpcharacters.Cache;
import net.tfminecraft.rpcharacters.Permissions;
import net.tfminecraft.rpcharacters.RPCharacters;
import net.tfminecraft.rpcharacters.identity.DisplayIdentityService;
import net.tfminecraft.rpcharacters.managers.PlayerManager;
import net.tfminecraft.rpcharacters.objects.PlayerData;
import net.tfminecraft.rpcharacters.objects.RPCharacter;
import net.tfminecraft.rpcharacters.utils.Texts;

/**
 * {@code /rpcharacter admin hide <player> [on|off]}: staff hide or unhide the
 * character another online player is playing. Without on/off it only reports
 * the current state, since a blind toggle on someone else can flip it the
 * wrong way. {@code /rpcharacter sethidden} stays for your own characters.
 */
public final class HiddenCharacterAdminCommand {

	public static final String SUBCOMMAND = "hide";

	private HiddenCharacterAdminCommand() {}

	public static boolean canUse(CommandSender sender) {
		return sender.hasPermission(Cache.personaCharacterHiddenPermission) || Permissions.isAdmin(sender);
	}

	public static boolean handle(CommandSender sender, String[] args, int index) {
		if (!canUse(sender)) {
			Texts.noPermission(sender);
			return true;
		}
		if (args.length <= index || args.length > index + 2) {
			Texts.usage(sender, "hide-admin.usage");
			return true;
		}
		Player target = Bukkit.getPlayerExact(args[index]);
		PlayerData data = target == null ? null : PlayerManager.get(target);
		RPCharacter character = data == null ? null : data.getActiveCharacter();
		if (character == null) {
			Texts.error(sender, target == null ? "common.player-not-online" : "common.no-active-character", "player", args[index]);
			return true;
		}
		String who = Texts.line("hide-admin.character", "name", DisplayIdentityService.resolveCharacterName(character), "player", target.getName());
		if (args.length == index + 1) {
			Texts.staff(sender, character.isHidden() ? "hide-admin.is-hidden" : "hide-admin.not-hidden", "who", who);
			return true;
		}
		String mode = args[index + 1].toLowerCase(Locale.ROOT);
		if (!mode.equals("on") && !mode.equals("off")) {
			Texts.usage(sender, "hide-admin.usage");
			return true;
		}
		boolean hide = mode.equals("on");
		if (character.isHidden() == hide) {
			Texts.staff(sender, hide ? "hide-admin.already-hidden" : "hide-admin.not-hidden", "who", who);
			return true;
		}
		character.setHidden(hide);
		RPCharacters.getPlayerManager().savePlayer(target);
		HiddenCharacterListing.refresh(target);
		Texts.staff(sender, hide ? "hide-admin.hidden" : "hide-admin.shown", "who", who);
		if (!target.equals(sender)) {
			Texts.info(target, hide ? "player-list.staff-hid" : "player-list.staff-unhid");
		}
		return true;
	}
}
