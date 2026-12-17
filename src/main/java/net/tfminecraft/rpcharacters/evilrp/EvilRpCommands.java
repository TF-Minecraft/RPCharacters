package net.tfminecraft.rpcharacters.evilrp;

import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import net.tfminecraft.rpcharacters.RPCharacters;
import net.tfminecraft.rpcharacters.enums.Status;
import net.tfminecraft.rpcharacters.managers.PlayerManager;
import net.tfminecraft.rpcharacters.objects.PlayerData;
import net.tfminecraft.rpcharacters.objects.RPCharacter;
import net.tfminecraft.rpcharacters.pvp.PvpStrikeService;
import net.tfminecraft.rpcharacters.pvp.StrikeChoice;
import net.tfminecraft.rpcharacters.utils.Texts;

/** {@code /rpcharacter strikes}, the spare/strike buttons and {@code /rpcharacter admin strikes}. */
public final class EvilRpCommands {

	public static final String ADMIN_USAGE = "/rpcharacter admin strikes <view|add|remove|set|startsession|endsession> <player> ...";

	private EvilRpCommands() {
	}

	public static boolean handleOwnStrikes(Player player) {
		PlayerData pd = PlayerManager.get(player);
		if (pd == null || !pd.hasActiveCharacter()) {
			Texts.error(player, "evil-rp-admin.need-active-character");
			return true;
		}
		sendSummary(player, pd.getActiveCharacter(), null);
		return true;
	}

	/** {@code /rpcharacter spare|strike|kill|wound|maim <victim>}, run from the buttons after a /pvp start win. */
	public static boolean handleDecision(Player player, String[] args, StrikeChoice choice) {
		if (args.length != 2) {
			Texts.error(player, "evil-rp-admin.buttons-chat-after-defeating");
			return true;
		}
		UUID victimId;
		try {
			victimId = UUID.fromString(args[1]);
		} catch (IllegalArgumentException ex) {
			Player victim = Bukkit.getPlayerExact(args[1]);
			victimId = victim != null ? victim.getUniqueId() : null;
		}
		PvpStrikeService.choose(player, victimId, choice);
		return true;
	}

	/** {@code args[actionIndex]} is the action, followed by the player. */
	public static boolean handleAdmin(CommandSender sender, String[] args, int actionIndex) {
		if (args.length < actionIndex + 2) {
			Texts.usage(sender, "evil-rp-admin.usage", "usage", ADMIN_USAGE);
			return true;
		}
		String action = args[actionIndex].toLowerCase(java.util.Locale.ROOT);
		int playerIndex = actionIndex + 1;
		Player player = Bukkit.getPlayerExact(args[playerIndex]);
		if (player == null) {
			Texts.error(sender, "evil-rp-admin.no-player-found");
			return true;
		}
		PlayerData pd = PlayerManager.get(player);
		if (pd == null) {
			Texts.error(sender, "evil-rp-admin.player-data-not-loaded", "player", player.getName());
			return true;
		}

		switch (action) {
			case "view" -> {
				RPCharacter character = resolveCharacter(sender, pd, player, args, playerIndex + 1, args.length);
				if (character != null) {
					sendSummary(sender, character, player.getName());
				}
			}
			case "add" -> {
				int end = args.length;
				boolean quiet = end > playerIndex + 1 && args[end - 1].equalsIgnoreCase("quiet");
				if (quiet) {
					end--;
				}
				RPCharacter character = resolveCharacter(sender, pd, player, args, playerIndex + 1, end);
				if (character == null || !requireAlive(sender, character)) {
					return true;
				}
				if (quiet) {
					long now = System.currentTimeMillis();
					EvilRpService.applyDecay(character, now);
					character.setEvilRpStrikes((int) Math.min(Integer.MAX_VALUE, (long) character.getEvilRpStrikes() + 1));
					character.setLastStrikeAtMs(now);
					RPCharacters.getPlayerManager().savePlayer(player);
					Texts.staff(sender, "evil-rp-admin.added-strike-without-any", "character", character.getName(), "count", character.getEvilRpStrikes());
					return true;
				}
				StrikeOutcome outcome = EvilRpService.applyStrike(player, character);
				Texts.staff(sender, "evil-rp-admin.added-strike", "count", character.getEvilRpStrikes(), "character", character.getName(), "outcome", describe(outcome));
			}
			case "remove" -> {
				RPCharacter character = resolveCharacter(sender, pd, player, args, playerIndex + 1, args.length);
				if (character == null) {
					return true;
				}
				if (character.getEvilRpStrikes() <= 0) {
					Texts.error(sender, "evil-rp-admin.no-strikes", "character", character.getName());
					return true;
				}
				setStrikes(sender, player, character, character.getEvilRpStrikes() - 1, false);
			}
			case "set" -> {
				if (args.length < playerIndex + 2) {
					Texts.usage(sender, "evil-rp-admin.usage-rpcharacter-admin-strikes");
					return true;
				}
				int count;
				try {
					count = Integer.parseInt(args[playerIndex + 1]);
				} catch (NumberFormatException ex) {
					Texts.error(sender, "evil-rp-admin.count-must-number");
					return true;
				}
				if (count < 0 || count >= StrikeOutcome.MAX_STRIKES) {
					Texts.error(sender, "evil-rp-admin.count-must-between-0", "max", (StrikeOutcome.MAX_STRIKES - 1));
					return true;
				}
				RPCharacter character = resolveCharacter(sender, pd, player, args, playerIndex + 2, args.length);
				if (character != null) {
					setStrikes(sender, player, character, count, true);
				}
			}
			case "startsession" -> {
				if (!EvilRpService.recordPlay(player, false)) {
					Texts.error(sender, "evil-rp-admin.no-living-active-character", "player", player.getName());
					return true;
				}
				Texts.staff(sender, "evil-rp-admin.started-evil-rp-session", "name", pd.getActiveCharacter().getName());
			}
			case "endsession" -> {
				RPCharacter character = resolveCharacter(sender, pd, player, args, playerIndex + 1, args.length);
				if (character == null) {
					return true;
				}
				character.setEvilRpSessionEndsAtMs(0L);
				RPCharacters.getPlayerManager().savePlayer(player);
				Texts.staff(sender, "evil-rp-admin.ended-evil-rp-session", "character", character.getName());
			}
			default -> Texts.usage(sender, "evil-rp-admin.usage", "usage", ADMIN_USAGE);
		}
		return true;
	}

	/** {@code account} is the player it is about, or null when that is the reader. */
	private static void sendSummary(CommandSender sender, RPCharacter character, String account) {
		EvilRpService.applyDecay(character, System.currentTimeMillis());
		if (account == null) {
			Texts.info(sender, "evil-rp-admin.own-strikes", "count", character.getEvilRpStrikes(), "max", StrikeOutcome.MAX_STRIKES);
		} else {
			Texts.info(sender, "evil-rp-admin.strikes", "character", character.getName(), "player", account,
					"count", character.getEvilRpStrikes(), "max", StrikeOutcome.MAX_STRIKES);
		}
		if (EvilRpService.isInSession(character)) {
			Texts.info(sender, "evil-rp-admin.session-left", "time", EvilRpService.formatRemaining(EvilRpService.remainingMs(character)));
		} else {
			Texts.info(sender, "evil-rp-admin.no-evil-rp-session");
		}
	}

	/** {@code resetStrikeAge} starts the decay clock over, so staff-set strikes don't wear off at once. */
	private static void setStrikes(CommandSender sender, Player player, RPCharacter character, int count,
			boolean resetStrikeAge) {
		character.setEvilRpStrikes(count);
		if (count > 0 && (resetStrikeAge || character.getLastStrikeAtMs() <= 0L)) {
			character.setLastStrikeAtMs(System.currentTimeMillis());
		}
		RPCharacters.getPlayerManager().savePlayer(player);
		Texts.staff(sender, "evil-rp-admin.set-strikes-injuries-were", "character", character.getName(), "count", count);
	}

	private static String describe(StrikeOutcome outcome) {
		return switch (outcome) {
			case HEALING_INJURY -> Texts.plain("evil-rp-admin.healing-injury");
			case PERMANENT_INJURY -> Texts.plain("evil-rp-admin.permanent-injury");
			case DEATH -> Texts.plain("evil-rp-admin.character-killed");
		};
	}

	private static boolean requireAlive(CommandSender sender, RPCharacter character) {
		if (character.getStatus() == Status.ALIVE) {
			return true;
		}
		Texts.error(sender, "evil-rp-admin.character-not-alive");
		return false;
	}

	/** Uses {@code args[index]} as the character when present before {@code end}, else the active one. */
	private static RPCharacter resolveCharacter(CommandSender sender, PlayerData pd, Player player, String[] args,
			int index, int end) {
		if (index < end) {
			RPCharacter found = findCharacter(pd, args[index]);
			if (found == null) {
				Texts.error(sender, "evil-rp-admin.no-character-found-matching", "input", args[index], "player", player.getName());
			}
			return found;
		}
		if (!pd.hasActiveCharacter()) {
			Texts.error(sender, "evil-rp-admin.no-active-character", "player", player.getName());
			return null;
		}
		return pd.getActiveCharacter();
	}

	private static RPCharacter findCharacter(PlayerData pd, String query) {
		RPCharacter bySlug = pd.getCharacterBySlug(query);
		if (bySlug != null) {
			return bySlug;
		}
		RPCharacter byId = pd.getCharacterById(query);
		if (byId != null) {
			return byId;
		}
		for (RPCharacter character : pd.getCharacters()) {
			if (character.getName() != null && character.getName().equalsIgnoreCase(query)) {
				return character;
			}
		}
		return null;
	}
}
