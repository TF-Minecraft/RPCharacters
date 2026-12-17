package net.tfminecraft.rpcharacters.persona;

import net.tfminecraft.rpcharacters.Cache;
import net.tfminecraft.rpcharacters.utils.ClueFormatter;
import net.tfminecraft.rpcharacters.utils.Texts;

public final class DescriptionValidator {

	private DescriptionValidator() {}

	public static String validate(String description) {
		if (description == null) {
			return Texts.errorText("char.description-cannot-empty");
		}
		String plain = ClueFormatter.stripColor(description).trim();
		if (plain.isEmpty()) {
			return Texts.errorText("char.description-cannot-empty");
		}
		int length = plain.length();
		if (length < Cache.characterDescriptionMinLength) {
			return Texts.errorText("char.description-must-least-characters", "min", Cache.characterDescriptionMinLength);
		}
		if (length > Cache.characterDescriptionMaxLength) {
			return Texts.errorText("char.description-cannot-exceed-characters", "max", Cache.characterDescriptionMaxLength);
		}
		return null;
	}
}
