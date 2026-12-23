package net.tfminecraft.rpcharacters.profile;

import java.util.ArrayList;
import java.util.List;

import net.tfminecraft.rpcharacters.Cache;
import net.tfminecraft.rpcharacters.objects.RPCharacter;
import net.tfminecraft.rpcharacters.identity.DisplayIdentityService;
import net.tfminecraft.rpcharacters.identity.PersonaService;
import net.tfminecraft.rpcharacters.utils.RPTexts;
import net.tfminecraft.rpcharacters.utils.Texts;

public final class ProfileFormatter {

	public static final List<String> DEFAULT_SHEET_FORMAT = List.of(
			"<text>Gender: <val>{gender}",
			"<text>Age: <val>{age}",
			"<text>Birthday: <val>{birthday}",
			"<text>Race: <val>{race}",
			"",
			"<text>Description:",
			"<val>{description}");

	private ProfileFormatter() {}

	public static List<String> format(RPCharacter character) {
		return format(character, Cache.profileFormatLines);
	}

	public static List<String> formatSheet(RPCharacter character) {
		return format(character, Cache.profileSheetFormatLines);
	}

	private static List<String> format(RPCharacter character, List<String> templates) {
		List<String> lines = new ArrayList<>();
		for (String template : templates) {
			if (template == null) {
				lines.add("");
				continue;
			}
			lines.add(Texts.configLine(template,
					"display_tab", RPTexts.formatGui(DisplayIdentityService.resolveDisplayTab(character)),
					"gender", Texts.codes(PersonaService.resolveGender(character)),
					"age", Texts.codes(PersonaService.resolveAge(character)),
					"birthday", Texts.codes(PersonaService.resolveBirthday(character)),
					"race", Texts.codes(PersonaService.resolveRace(character)),
					"description", Texts.codes(PersonaService.resolveDescription(character))));
		}
		return lines;
	}
}
