package net.tfminecraft.rpcharacters.permadeath;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import net.tfminecraft.rpcharacters.managers.PlayerManager;
import net.tfminecraft.rpcharacters.objects.PlayerData;
import net.tfminecraft.rpcharacters.objects.RPCharacter;
import net.tfminecraft.rpcharacters.utils.Texts;
import net.tfminecraft.rpcharacters.enums.Status;

public final class PermadeathAdminCommands {

	private PermadeathAdminCommands() {
	}

	public static boolean handleInjure(CommandSender sender, String[] args) {
		return handleInjure(sender, args, 1, "/rpcharacter injure <player> [character] [permanent]");
	}

	public static boolean handleInjure(CommandSender sender, String[] args, int playerArgIndex, String usage) {
		InjureTarget target = resolveInjureTarget(sender, args, playerArgIndex, usage);
		if (target == null) {
			return true;
		}
		if (!target.character.getStatus().equals(Status.ALIVE)) {
			Texts.error(sender, "permadeath-admin.character-not-alive");
			return true;
		}

		boolean applied = target.permanent
				? PermadeathService.applyRandomPermanentInjury(target.player, target.character)
				: PermadeathService.applyRandomInjury(target.player, target.character);
		if (!applied) {
			Texts.error(sender, "permadeath-admin.no-injuries-left-receive", "character", target.character.getName());
			return true;
		}

		Texts.staff(sender, target.permanent ? "permadeath-admin.applied-random-permanent" : "permadeath-admin.applied-random", "character", target.character.getName(), "player", target.player.getName());
		return true;
	}

	public static boolean handlePermakill(CommandSender sender, String[] args) {
		return handlePermakill(sender, args, 1, "permakill");
	}

	public static boolean handlePermakill(CommandSender sender, String[] args, int playerArgIndex, String commandName) {
		ResolvedTarget target = resolveTarget(sender, args, playerArgIndex, commandName);
		if (target == null) {
			return true;
		}
		if (!target.character.getStatus().equals(Status.ALIVE)) {
			Texts.error(sender, "permadeath-admin.character-already-dead");
			return true;
		}
		if (!PermadeathService.killCharacter(target.player, target.character, PermakillCause.COMMAND)) {
			Texts.error(sender, "permadeath-admin.permakill-cancelled");
			return true;
		}
		Texts.staff(sender, "permadeath-admin.killed", "character", target.character.getName(), "player", target.player.getName());
		return true;
	}

	private static InjureTarget resolveInjureTarget(CommandSender sender, String[] args, int playerArgIndex,
			String usage) {
		if (args.length <= playerArgIndex) {
			Texts.usage(sender, "permadeath-admin.usage", "usage", usage);
			return null;
		}

		int endIndex = args.length - 1;
		boolean permanent = false;
		if (endIndex > playerArgIndex && args[endIndex].equalsIgnoreCase("permanent")) {
			permanent = true;
			endIndex--;
		}

		Player player = Bukkit.getPlayerExact(args[playerArgIndex]);
		if (player == null) {
			Texts.error(sender, "permadeath-admin.no-player-found");
			return null;
		}

		PlayerData pd = PlayerManager.get(player);
		if (pd == null) {
			Texts.error(sender, "permadeath-admin.player-data-not-loaded", "player", player.getName());
			return null;
		}

		RPCharacter character;
		if (endIndex > playerArgIndex) {
			character = findCharacter(pd, args[playerArgIndex + 1]);
			if (character == null) {
				Texts.error(sender, "permadeath-admin.no-character-found-matching", "input", args[playerArgIndex + 1], "player", player.getName());
				return null;
			}
		} else {
			if (!pd.hasActiveCharacter()) {
				Texts.error(sender, "permadeath-admin.no-active-character", "player", player.getName());
				return null;
			}
			character = pd.getActiveCharacter();
		}

		return new InjureTarget(player, character, permanent);
	}

	private static ResolvedTarget resolveTarget(CommandSender sender, String[] args, int playerArgIndex,
			String commandName) {
		if (args.length <= playerArgIndex) {
			Texts.usage(sender, "permadeath-admin.usage-rpcharacter-admin-player", "command_name", commandName);
			return null;
		}

		Player player = Bukkit.getPlayerExact(args[playerArgIndex]);
		if (player == null) {
			Texts.error(sender, "permadeath-admin.no-player-found");
			return null;
		}

		PlayerData pd = PlayerManager.get(player);
		if (pd == null) {
			Texts.error(sender, "permadeath-admin.player-data-not-loaded", "player", player.getName());
			return null;
		}

		RPCharacter character;
		if (args.length > playerArgIndex + 1) {
			character = findCharacter(pd, args[playerArgIndex + 1]);
			if (character == null) {
				Texts.error(sender, "permadeath-admin.no-character-found-matching", "input", args[playerArgIndex + 1], "player", player.getName());
				return null;
			}
		} else {
			if (!pd.hasActiveCharacter()) {
				Texts.error(sender, "permadeath-admin.no-active-character", "player", player.getName());
				return null;
			}
			character = pd.getActiveCharacter();
		}

		return new ResolvedTarget(player, character);
	}

	/** By slug, then id, then name (ignoring case). */
	public static RPCharacter findCharacter(PlayerData pd, String query) {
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

	private static final class InjureTarget {
		private final Player player;
		private final RPCharacter character;
		private final boolean permanent;

		private InjureTarget(Player player, RPCharacter character, boolean permanent) {
			this.player = player;
			this.character = character;
			this.permanent = permanent;
		}
	}

	private static final class ResolvedTarget {
		private final Player player;
		private final RPCharacter character;

		private ResolvedTarget(Player player, RPCharacter character) {
			this.player = player;
			this.character = character;
		}
	}
}
