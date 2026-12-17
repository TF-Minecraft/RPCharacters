package net.tfminecraft.rpcharacters.command;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import net.tfminecraft.rpcharacters.Cache;
import net.tfminecraft.rpcharacters.managers.PlayerManager;
import net.tfminecraft.rpcharacters.objects.PlayerData;
import net.tfminecraft.rpcharacters.objects.RPCharacter;
import net.tfminecraft.rpcharacters.RPCharacters;
import net.tfminecraft.rpcharacters.utils.ClueFormatter;
import net.tfminecraft.rpcharacters.utils.RPTexts;
import net.tfminecraft.rpcharacters.utils.Texts;
import net.tfminecraft.rpcharacters.calendar.BirthdayValidator;
import net.tfminecraft.rpcharacters.calendar.FantasyCalendar;
import net.tfminecraft.rpcharacters.identity.NameColour;
import net.tfminecraft.rpcharacters.identity.TempAliasService;
import net.tfminecraft.rpcharacters.persona.AliasValidator;
import net.tfminecraft.rpcharacters.persona.DescriptionValidator;
import net.tfminecraft.rpcharacters.persona.NameColourParser;
import net.tfminecraft.rpcharacters.profile.ProfileManager;
import net.tfminecraft.rpcharacters.persona.PermissionGroupService;
import net.tfminecraft.rpcharacters.persona.PersonaCooldownManager;

public final class CharCommand {

	private static final Set<String> SUBCOMMANDS = Set.of(
			"alias", "namecolour", "gender", "description", "profile", "override", "birthday", "mail");

	private static final String FIELD_ALIAS = "alias";
	private static final String FIELD_GENDER = "gender";
	private static final String FIELD_DESCRIPTION = "description";

	private CharCommand() {}

	public static boolean isPersonaSubcommand(String subcommand) {
		return subcommand != null && SUBCOMMANDS.contains(subcommand.toLowerCase(Locale.ROOT));
	}

	public static boolean handle(CommandSender sender, String label, String[] args) {
		if (args.length == 0) {
			Texts.usage(sender, "char.usage-alias-namecolour-gender", "label", label);
			return true;
		}

		String sub = args[0].toLowerCase(Locale.ROOT);
		if (sub.equals("override")) {
			return handleOverride(sender, label, args);
		}
		if (sub.equals("profile")) {
			if (!(sender instanceof Player player)) {
				Texts.playersOnly(sender);
				return true;
			}
			return handleProfile(player, args);
		}

		if (!(sender instanceof Player player)) {
			Texts.playersOnly(sender);
			return true;
		}

		switch (sub) {
			case "mail":
				return handleMail(player, label, args);
			case "alias":
				return handleAlias(player, label, args);
			case "namecolour":
				return handleNamecolour(player, label, args);
			case "gender":
				return handleGender(player, label, args);
			case "description":
				return handleDescription(player, label, args);
			case "birthday":
				return handleBirthday(player, label, args);
			default:
				Texts.error(player, "char.unknown-subcommand-alias-namecolour");
				return true;
		}
	}

	private static boolean handleMail(Player player, String label, String[] args) {
		if (args.length > 2 || (args.length == 2
				&& !args[1].equalsIgnoreCase("on") && !args[1].equalsIgnoreCase("off"))) {
			Texts.usage(player, "char.usage-mail-off", "label", label);
			return true;
		}
		RPCharacter character = requireActiveCharacter(player);
		if (character == null) {
			return true;
		}
		boolean listed = args.length == 1 ? !character.isMailListed() : args[1].equalsIgnoreCase("on");
		character.setMailListed(listed);
		RPCharacters.getPlayerManager().savePlayer(player);
		Texts.success(player, listed ? "char.mail-listed" : "char.mail-unlisted");
		return true;
	}

	private static boolean handleAlias(Player player, String label, String[] args) {
		if (!player.hasPermission(Cache.personaSetPermission)) {
			Texts.error(player, "char.not-permission-change-alias");
			return true;
		}
		RPCharacter character = requireActiveCharacter(player);
		if (character == null) {
			return true;
		}
		if (args.length < 2) {
			Texts.usage(player, "char.usage-alias-name-clear", "label", label);
			return true;
		}
		String aliasInput = String.join(" ", Arrays.copyOfRange(args, 1, args.length)).trim();
		if (aliasInput.equalsIgnoreCase("clear")) {
			character.clearAlias();
			RPCharacters.getPlayerManager().savePlayer(player);
			Texts.success(player, "char.alias-cleared");
			return true;
		}
		if (isOnCooldown(player, FIELD_ALIAS, Cache.personaAliasCooldownSeconds)) {
			return true;
		}
		String error = AliasValidator.validate(aliasInput);
		if (error != null) {
			RPTexts.send(player, error);
			return true;
		}
		character.setAlias(aliasInput);
		applyCooldown(player, FIELD_ALIAS, Cache.personaAliasCooldownSeconds);
		RPCharacters.getPlayerManager().savePlayer(player);
		Texts.success(player, "char.alias-set", "alias", character.getAlias());
		return true;
	}

	private static boolean handleNamecolour(Player player, String label, String[] args) {
		if (!PermissionGroupService.canUseNameColour(player)) {
			Texts.error(player, "char.not-permission-change-name");
			return true;
		}
		RPCharacter character = requireActiveCharacter(player);
		if (character == null) {
			return true;
		}
		if (args.length < 2) {
			Texts.usage(player, "char.usage-namecolour-hex-hex", "label", label);
			return true;
		}
		if (args[1].equalsIgnoreCase("clear")) {
			character.setNameColour(null);
			character.setNameColourStaffOverride(false);
			RPCharacters.getPlayerManager().savePlayer(player);
			Texts.success(player, "char.name-colour-cleared");
			return true;
		}
		List<String> hexArgs = Arrays.asList(Arrays.copyOfRange(args, 1, args.length));
		Optional<String> validationError = PermissionGroupService.validateNameColourHexes(player, hexArgs, false);
		if (validationError.isPresent()) {
			RPTexts.send(player, validationError.get());
			return true;
		}
		List<String> parsed = parseHexColours(player, hexArgs);
		if (parsed == null) {
			return true;
		}
		character.setNameColour(NameColour.of(parsed));
		character.setNameColourStaffOverride(false);
		RPCharacters.getPlayerManager().savePlayer(player);
		Texts.success(player, "char.name-colour-updated");
		return true;
	}

	private static boolean handleGender(Player player, String label, String[] args) {
		if (!player.hasPermission(Cache.personaSetPermission)) {
			Texts.error(player, "char.not-permission-change-gender");
			return true;
		}
		RPCharacter character = requireActiveCharacter(player);
		if (character == null) {
			return true;
		}
		if (args.length < 2) {
			Texts.usage(player, "char.usage-gender", "label", label, "options", String.join("|", Cache.personaGenders));
			return true;
		}
		if (isOnCooldown(player, FIELD_GENDER, Cache.personaGenderCooldownSeconds)) {
			return true;
		}
		String value = resolveGenderValue(args[1]);
		if (value == null) {
			Texts.error(player, "char.invalid-gender-allowed", "options", String.join(", ", Cache.personaGenders));
			return true;
		}
		character.setGender(value);
		applyCooldown(player, FIELD_GENDER, Cache.personaGenderCooldownSeconds);
		RPCharacters.getPlayerManager().savePlayer(player);
		Texts.success(player, "char.gender-set", "value", value);
		return true;
	}

	private static boolean handleDescription(Player player, String label, String[] args) {
		if (!player.hasPermission(Cache.personaSetPermission)) {
			Texts.error(player, "char.not-permission-change-description");
			return true;
		}
		RPCharacter character = requireActiveCharacter(player);
		if (character == null) {
			return true;
		}
		if (args.length < 2) {
			Texts.usage(player, "char.usage-description-text-clear", "label", label);
			return true;
		}
		if (args[1].equalsIgnoreCase("clear")) {
			character.setPersonaDescription(null);
			RPCharacters.getPlayerManager().savePlayer(player);
			Texts.success(player, "char.description-cleared");
			return true;
		}
		if (isOnCooldown(player, FIELD_DESCRIPTION, Cache.personaDescriptionCooldownSeconds)) {
			return true;
		}
		String raw = String.join(" ", Arrays.copyOfRange(args, 1, args.length));
		String text = player.hasPermission(Cache.personaDescriptionColorsPermission)
				? raw.trim()
				: ClueFormatter.stripColor(RPTexts.formatGui(raw));
		String error = DescriptionValidator.validate(text);
		if (error != null) {
			RPTexts.send(player, error);
			return true;
		}
		character.setPersonaDescription(text);
		applyCooldown(player, FIELD_DESCRIPTION, Cache.personaDescriptionCooldownSeconds);
		RPCharacters.getPlayerManager().savePlayer(player);
		Texts.success(player, "char.description-updated");
		net.tfminecraft.rpcharacters.wardrobe.WardrobeDescriptions.sendCharacterDescriptionHint(player);
		return true;
	}

	private static boolean handleBirthday(Player player, String label, String[] args) {
		if (!player.hasPermission(Cache.personaSetPermission)) {
			Texts.error(player, "char.not-permission-change-birthday");
			return true;
		}
		RPCharacter character = requireActiveCharacter(player);
		if (character == null) {
			return true;
		}
		if (args.length < 2) {
			Texts.usage(player, "char.usage-birthday-dd-mm", "label", label);
			return true;
		}
		if (args[1].equalsIgnoreCase("clear")) {
			character.setBirthday(null);
			RPCharacters.getPlayerManager().savePlayer(player);
			Texts.success(player, "char.birthday-cleared");
			return true;
		}
		String birthdayInput = String.join(" ", Arrays.copyOfRange(args, 1, args.length)).trim();
		String birthdayIso = FantasyCalendar.parseBirthdayInput(birthdayInput);
		if (birthdayIso == null) {
			Texts.error(player, "char.invalid-birthday-fantasy-date");
			return true;
		}
		String validationError = BirthdayValidator.validateForCharacter(character, birthdayIso);
		if (validationError != null) {
			RPTexts.send(player, validationError);
			return true;
		}
		character.setBirthday(birthdayIso);
		RPCharacters.getPlayerManager().savePlayer(player);
		Texts.success(player, "char.birthday-set", "birthday", FantasyCalendar.formatBirthday(character.getBirthday()));
		return true;
	}

	private static boolean handleProfile(Player viewer, String[] args) {
		if (!viewer.hasPermission(Cache.profilePermission)) {
			Texts.error(viewer, "char.not-permission-view-character");
			return true;
		}
		Player target = viewer;
		if (args.length >= 2) {
			Player named = Bukkit.getPlayerExact(args[1]);
			if (named == null) {
				Texts.error(viewer, "char.player-not-found");
				return true;
			}
			target = named;
		}
		ProfileManager.showProfile(viewer, target, true);
		return true;
	}

	private static boolean handleOverride(CommandSender sender, String label, String[] args) {
		if (!sender.hasPermission(Cache.personaOverridePermission)) {
			Texts.error(sender, "char.not-permission-override-persona");
			return true;
		}
		if (args.length < 4) {
			Texts.usage(sender, "char.usage-override-player-alias", "label", label);
			return true;
		}
		Player target = Bukkit.getPlayerExact(args[1]);
		if (target == null) {
			Texts.error(sender, "char.player-not-found");
			return true;
		}
		PlayerData data = PlayerManager.get(target);
		if (data == null || !data.hasActiveCharacter()) {
			Texts.error(sender, "char.player-no-active-character");
			return true;
		}
		RPCharacter character = data.getActiveCharacter();
		String field = args[2].toLowerCase(Locale.ROOT);
		switch (field) {
			case "alias":
				return overrideAlias(sender, target, character, args);
			case "tempalias":
				return overrideTempalias(sender, target, args);
			case "gender":
				return overrideGender(sender, target, character, args);
			case "description":
				return overrideDescription(sender, target, character, args);
			case "namecolour":
				return overrideNamecolour(sender, target, character, args);
			case "birthday":
				return overrideBirthday(sender, target, character, args);
			case "playtime":
				return overridePlaytime(sender, target, data, args);
			default:
				Texts.error(sender, "char.unknown-field-alias-tempalias");
				return true;
		}
	}

	private static boolean overrideAlias(CommandSender sender, Player target, RPCharacter character, String[] args) {
		String aliasInput = String.join(" ", Arrays.copyOfRange(args, 3, args.length)).trim();
		if (aliasInput.equalsIgnoreCase("clear")) {
			character.clearAlias();
			RPCharacters.getPlayerManager().savePlayer(target);
			Texts.staff(sender, "char.cleared-alias", "player", target.getName());
			return true;
		}
		String error = AliasValidator.validate(aliasInput, false);
		if (error != null) {
			RPTexts.send(sender, error);
			return true;
		}
		character.setAlias(aliasInput);
		RPCharacters.getPlayerManager().savePlayer(target);
		Texts.staff(sender, "char.set-alias", "player", target.getName(), "alias", character.getAlias());
		return true;
	}

	private static boolean overrideTempalias(CommandSender sender, Player target, String[] args) {
		String aliasInput = String.join(" ", Arrays.copyOfRange(args, 3, args.length)).trim();
		if (aliasInput.equalsIgnoreCase("clear")) {
			TempAliasService.clear(target);
			Texts.staff(sender, "char.cleared-temp-alias", "player", target.getName());
			return true;
		}
		String error = AliasValidator.validate(aliasInput, false);
		if (error != null) {
			RPTexts.send(sender, error);
			return true;
		}
		error = TempAliasService.setPlain(target, aliasInput);
		if (error != null) {
			RPTexts.send(sender, error);
			return true;
		}
		Texts.staff(sender, "char.set-temp-alias", "player", target.getName(), "name", TempAliasService.getPlain(target));
		return true;
	}

	private static boolean overrideGender(CommandSender sender, Player target, RPCharacter character, String[] args) {
		String value = resolveGenderValue(args[3]);
		if (value == null) {
			Texts.error(sender, "char.invalid-gender-allowed", "options", String.join(", ", Cache.personaGenders));
			return true;
		}
		character.setGender(value);
		RPCharacters.getPlayerManager().savePlayer(target);
		Texts.staff(sender, "char.set-gender", "player", target.getName(), "value", value);
		return true;
	}

	private static boolean overrideDescription(CommandSender sender, Player target, RPCharacter character, String[] args) {
		if (args[3].equalsIgnoreCase("clear")) {
			character.setPersonaDescription(null);
			RPCharacters.getPlayerManager().savePlayer(target);
			Texts.staff(sender, "char.cleared-description", "player", target.getName());
			return true;
		}
		String raw = String.join(" ", Arrays.copyOfRange(args, 3, args.length));
		String text = sender.hasPermission(Cache.personaDescriptionColorsPermission)
				? raw.trim()
				: ClueFormatter.stripColor(RPTexts.formatGui(raw));
		String error = DescriptionValidator.validate(text);
		if (error != null) {
			RPTexts.send(sender, error);
			return true;
		}
		character.setPersonaDescription(text);
		RPCharacters.getPlayerManager().savePlayer(target);
		Texts.staff(sender, "char.updated-description", "player", target.getName());
		return true;
	}

	private static boolean overrideNamecolour(CommandSender sender, Player target, RPCharacter character, String[] args) {
		if (args[3].equalsIgnoreCase("clear")) {
			character.setNameColour(null);
			character.setNameColourStaffOverride(false);
			RPCharacters.getPlayerManager().savePlayer(target);
			Texts.staff(sender, "char.cleared-name-colour", "player", target.getName());
			return true;
		}
		List<String> hexArgs = Arrays.asList(Arrays.copyOfRange(args, 3, args.length));
		Optional<String> validationError = PermissionGroupService.validateNameColourHexes(target, hexArgs, true);
		if (validationError.isPresent()) {
			RPTexts.send(sender, validationError.get());
			return true;
		}
		List<String> parsed = parseHexColours(sender, hexArgs);
		if (parsed == null) {
			return true;
		}
		character.setNameColour(NameColour.of(parsed));
		character.setNameColourStaffOverride(true);
		RPCharacters.getPlayerManager().savePlayer(target);
		Texts.staff(sender, "char.updated-name-colour", "player", target.getName());
		return true;
	}

	private static boolean overrideBirthday(CommandSender sender, Player target, RPCharacter character, String[] args) {
		if (args[3].equalsIgnoreCase("clear")) {
			character.setBirthday(null);
			RPCharacters.getPlayerManager().savePlayer(target);
			Texts.staff(sender, "char.cleared-birthday", "player", target.getName());
			return true;
		}
		String birthdayInput = String.join(" ", Arrays.copyOfRange(args, 3, args.length)).trim();
		String birthdayIso = FantasyCalendar.parseBirthdayInput(birthdayInput);
		if (birthdayIso == null) {
			Texts.error(sender, "char.invalid-birthday-fantasy-date");
			return true;
		}
		String validationError = BirthdayValidator.validateForCharacter(character, birthdayIso);
		if (validationError != null) {
			RPTexts.send(sender, validationError);
			return true;
		}
		character.setBirthday(birthdayIso);
		RPCharacters.getPlayerManager().savePlayer(target);
		Texts.staff(sender, "char.set-birthday", "player", target.getName(), "birthday", FantasyCalendar.formatBirthday(character.getBirthday()));
		return true;
	}

	private static boolean overridePlaytime(CommandSender sender, Player target, PlayerData data, String[] args) {
		String value = String.join(" ", Arrays.copyOfRange(args, 3, args.length)).trim();
		long now = java.time.Instant.now().getEpochSecond();
		int createdAt;
		if (value.equalsIgnoreCase("clear")) {
			createdAt = (int) now;
		} else {
			Integer parsed = parsePlaytimeSeconds(value);
			if (parsed == null) {
				Texts.error(sender, "char.invalid-age-30h-1800s");
				return true;
			}
			createdAt = (int) Math.max(0L, now - parsed);
		}
		data.setCreatedAtEpochSeconds(createdAt);
		RPCharacters.getPlayerManager().savePlayer(target);
		Texts.staff(sender, "char.set-account-age", "player", target.getName(), "time", net.tfminecraft.rpcharacters.utils.AgeFormatter.formatAge(data.getAgeSeconds()));
		return true;
	}

	private static Integer parsePlaytimeSeconds(String value) {
		if (value == null || value.isBlank()) {
			return null;
		}
		String trimmed = value.trim().toLowerCase(Locale.ROOT);
		try {
			if (trimmed.endsWith("s")) {
				int seconds = Integer.parseInt(trimmed.substring(0, trimmed.length() - 1).trim());
				return seconds < 0 ? null : seconds;
			}
			String hoursText = trimmed.endsWith("h") ? trimmed.substring(0, trimmed.length() - 1).trim() : trimmed;
			double seconds = Double.parseDouble(hoursText) * 3600.0;
			if (!Double.isFinite(seconds) || seconds < 0 || seconds > Integer.MAX_VALUE) {
				return null;
			}
			return (int) Math.round(seconds);
		} catch (NumberFormatException ex) {
			return null;
		}
	}

	private static RPCharacter requireActiveCharacter(Player player) {
		PlayerData data = PlayerManager.get(player);
		if (data == null || !data.hasActiveCharacter()) {
			Texts.error(player, "char.must-active-character");
			return null;
		}
		return data.getActiveCharacter();
	}

	private static String resolveGenderValue(String input) {
		for (String allowed : Cache.personaGenders) {
			if (allowed.equalsIgnoreCase(input)) {
				return allowed;
			}
		}
		return null;
	}

	private static boolean isOnCooldown(Player player, String field, int cooldownSeconds) {
		if (player.hasPermission(Cache.personaBypassCooldownPermission)) {
			return false;
		}
		PersonaCooldownManager cooldowns = PersonaCooldownManager.get();
		if (!cooldowns.isOnCooldown(player, field, cooldownSeconds)) {
			return false;
		}
		int remaining = cooldowns.getRemainingSeconds(player, field);
		Texts.denied(player, "char.wait-s", "remaining", remaining);
		return true;
	}

	private static void applyCooldown(Player player, String field, int cooldownSeconds) {
		if (player.hasPermission(Cache.personaBypassCooldownPermission)) {
			return;
		}
		PersonaCooldownManager.get().applyCooldown(player, field, cooldownSeconds);
	}

	private static List<String> parseHexColours(CommandSender sender, List<String> hexArgs) {
		List<String> parsed = new ArrayList<>();
		for (String arg : hexArgs) {
			Optional<String> hex = NameColourParser.parse(arg);
			if (hex.isEmpty()) {
				Texts.error(sender, "char.invalid-hex-colour", "arg", arg);
				return null;
			}
			parsed.add(hex.get());
		}
		return parsed;
	}
}
