package net.tfminecraft.rpcharacters.prison;

import java.util.logging.Logger;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import net.tfminecraft.rpcharacters.Permissions;
import net.tfminecraft.rpcharacters.RPCharacters;
import net.tfminecraft.rpcharacters.enums.Status;
import net.tfminecraft.rpcharacters.managers.PlayerManager;
import net.tfminecraft.rpcharacters.objects.PlayerData;
import net.tfminecraft.rpcharacters.objects.RPCharacter;
import net.tfminecraft.rpcharacters.permadeath.PermadeathAdminCommands;
import net.tfminecraft.rpcharacters.utils.RPTexts;
import net.tfminecraft.rpcharacters.utils.Texts;

/**
 * Prison roleplay: staff mark an imprisoned character with {@code /rpcharacter admin prison}, and its player
 * can switch into it and back out again without waiting for the character switch cooldown. The cooldown
 * still holds between the account's other characters. It counts from the last unmarked character the
 * player entered, so a marked character cannot carry a player from one free character to another.
 */
public final class PrisonSwitch {

	public static final String SUBCOMMAND = "prison";
	public static final String PERMISSION = "rpchar.prison";

	private static final Logger LOG = Logger.getLogger("RPCharacters");

	private PrisonSwitch() {}

	/** Id of the character the switch cooldown counts from, or null when no cooldown can apply. */
	static String cooldownAnchor(PlayerData account, String lastId) {
		String anchor = account.getLastFreeCharacterId() != null ? account.getLastFreeCharacterId() : lastId;
		if (anchor == null) {
			return null;
		}
		RPCharacter from = account.getCharacterById(anchor);
		return from != null && from.isPrisonSwitch() ? null : anchor;
	}

	/**
	 * Whether a running switch cooldown holds a move into {@code target} from {@code lastId}, the character
	 * the player last played: only a move away from a living unmarked character into another unmarked one.
	 */
	public static boolean cooldownApplies(PlayerData account, String lastId, RPCharacter target) {
		if (target.isPrisonSwitch() || target.getId().equalsIgnoreCase(lastId)) {
			return false;
		}
		String anchor = cooldownAnchor(account, lastId);
		if (anchor == null || anchor.equalsIgnoreCase(target.getId())) {
			return false;
		}
		RPCharacter from = account.getCharacterById(anchor);
		return from != null && from.getStatus() == Status.ALIVE;
	}

	/**
	 * Id of the character a move into {@code target} would start the switch cooldown from, or null when
	 * entering it starts none. A null {@code target} stands for a character that does not exist yet.
	 * {@link #entered} starts the cooldown exactly when this is not null.
	 */
	public static String cooldownStartsFrom(PlayerData account, String lastId, RPCharacter target) {
		if (lastId == null) {
			return null;
		}
		if (target != null && (target.isPrisonSwitch() || target.getId().equalsIgnoreCase(lastId))) {
			return null;
		}
		String anchor = cooldownAnchor(account, lastId);
		return anchor == null || (target != null && anchor.equalsIgnoreCase(target.getId())) ? null : anchor;
	}

	/** Records an entered character: only a move between unmarked characters starts the cooldown. */
	public static void entered(PlayerData account, String lastId, RPCharacter target) {
		if (target.isPrisonSwitch() || target.getId().equalsIgnoreCase(lastId)) {
			if (account.getLastFreeCharacterId() == null) {
				account.setLastFreeCharacterId(cooldownAnchor(account, lastId));
			}
			return;
		}
		if (cooldownStartsFrom(account, lastId, target) != null) {
			account.recordCharacterSwitch();
		}
		account.setLastFreeCharacterId(target.getId());
	}

	public static boolean canUse(CommandSender sender) {
		return sender.hasPermission(PERMISSION) || Permissions.isAdmin(sender);
	}

	/** {@code /rpcharacter admin prison <player> [character] [on|off]}; without on/off the mark flips. */
	public static boolean handle(CommandSender sender, String[] args, int index) {
		if (!canUse(sender)) {
			Texts.noPermission(sender);
			return true;
		}
		int end = args.length;
		Boolean wanted = null;
		if (end > index + 1 && (args[end - 1].equalsIgnoreCase("on") || args[end - 1].equalsIgnoreCase("off"))) {
			wanted = args[end - 1].equalsIgnoreCase("on");
			end--;
		}
		if (end <= index || end > index + 2) {
			Texts.usage(sender, "prison.usage");
			return true;
		}
		Player player = Bukkit.getPlayerExact(args[index]);
		PlayerData account = player == null ? null : PlayerManager.get(player);
		if (account == null) {
			Texts.error(sender, "prison.no-online-player-loaded", "input", args[index]);
			return true;
		}
		RPCharacter character = end == index + 2
				? PermadeathAdminCommands.findCharacter(account, args[index + 1])
				: account.getActiveCharacter();
		if (character == null || character.getStatus() != Status.ALIVE) {
			if (end == index + 2) {
				Texts.error(sender, "prison.no-living-character", "input", args[index + 1], "player", player.getName());
			} else {
				Texts.error(sender, "prison.no-active-character", "player", player.getName());
			}
			Texts.usage(sender, "prison.usage");
			return true;
		}
		boolean before = character.isPrisonSwitch();
		boolean marked = wanted != null ? wanted : !before;
		character.setPrisonSwitch(marked);
		if (!RPCharacters.getPlayerManager().saveCharacterNow(player.getUniqueId(), character)) {
			character.setPrisonSwitch(before);
			// A failed save may already have replaced the file, so write the old mark back before saying so.
			boolean restored = RPCharacters.getPlayerManager().saveCharacterNow(player.getUniqueId(), character);
			Texts.error(sender, restored ? "prison.not-saved" : "prison.not-saved-unknown", "character", character.getName());
			return true;
		}
		LOG.info("[RPCharacters] " + sender.getName() + " turned prison switching " + (marked ? "on" : "off")
				+ " for " + character.getName() + " (" + character.getId() + ") of " + player.getName() + ".");
		String note;
		if (marked) {
			Texts.staff(sender, "prison.prison-switching-switch-into", "character", character.getName(), "player", player.getName());
			note = Texts.line("prison.prison-switch-them-any", "character", character.getName());
		} else {
			Texts.staff(sender, "prison.prison-switching-off-normal", "character", character.getName(), "player", player.getName());
			note = Texts.line("prison.out-prison-character-switch", "character", character.getName());
		}
		// Chat waits for Play in character selection, so there the note goes into the selection, which redraws.
		if (RPCharacters.getCharacterBodies() != null) {
			RPCharacters.getCharacterBodies().feedback(player, RPTexts.formatDisplay(note));
		} else {
			RPTexts.send(player, note);
		}
		return true;
	}
}
