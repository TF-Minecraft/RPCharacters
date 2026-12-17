package net.tfminecraft.rpcharacters.persona;

import net.tfminecraft.rpcharacters.Cache;
import net.tfminecraft.rpcharacters.utils.ClueFormatter;
import net.tfminecraft.rpcharacters.utils.Texts;

public final class AliasValidator {

	private AliasValidator() {}

	public static String validate(String alias) {
		return validate(alias, true);
	}

	public static String validate(String alias, boolean enforceMaxLength) {
		if (alias == null) {
			return Texts.errorText("char.alias-cannot-empty");
		}
		String plain = ClueFormatter.stripColor(alias);
		if (plain.isEmpty()) {
			return Texts.errorText("char.alias-cannot-empty");
		}
		String lengthError = validateLength(plain, Texts.plain("char.alias-label"), enforceMaxLength);
		if (lengthError != null) {
			return lengthError;
		}
		String allowed = Cache.personaAliasAllowedChars;
		for (int i = 0; i < plain.length(); i++) {
			char c = plain.charAt(i);
			if (!isAllowed(c, allowed)) {
				return Texts.errorText("char.alias-contains-disallowed-character", "character", c);
			}
		}
		return null;
	}

	public static String validateCharacterName(String name) {
		if (name == null || name.isBlank()) {
			return Texts.errorText("char.name-cannot-empty");
		}
		String trimmed = name.trim();
		if (containsColourCodes(trimmed)) {
			return Texts.errorText("char.colour-codes-not-allowed");
		}
		return validateLength(trimmed, Texts.plain("char.name-label"), true);
	}

	private static boolean containsColourCodes(String input) {
		String stripped = ClueFormatter.stripColor(input);
		if (!stripped.equals(input)) {
			return true;
		}
		return input.indexOf('&') >= 0 || input.indexOf('§') >= 0
				|| input.matches("(?i).*(#[a-f0-9]{6}).*");
	}

	public static String validateLength(String plain, String label) {
		return validateLength(plain, label, true);
	}

	public static String validateLength(String plain, String label, boolean enforceMaxLength) {
		int length = plain.length();
		if (length < Cache.personaDisplayNameMinLength) {
			return Texts.errorText("char.must-least-characters", "label", label, "min", Cache.personaDisplayNameMinLength);
		}
		if (enforceMaxLength && length > Cache.personaDisplayNameMaxLength) {
			return Texts.errorText("char.cannot-exceed-characters", "label", label, "max", Cache.personaDisplayNameMaxLength);
		}
		return null;
	}

	private static boolean isAllowed(char c, String allowed) {
		if (allowed == null) {
			return false;
		}
		for (int i = 0; i < allowed.length(); i++) {
			char allowedChar = allowed.charAt(i);
			if (Character.isLetter(c) && Character.isLetter(allowedChar)) {
				if (Character.toLowerCase(c) == Character.toLowerCase(allowedChar)) {
					return true;
				}
			} else if (c == allowedChar) {
				return true;
			}
		}
		return false;
	}
}
