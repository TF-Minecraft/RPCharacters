package net.tfminecraft.rpcharacters.utils;

import net.tfminecraft.rpcharacters.Cache;
import net.tfminecraft.rpcharacters.objects.RPCharacter;

public final class ClueProgressFormatter {

	private ClueProgressFormatter() {}

	public static String guiTitle(RPCharacter character) {
		int stored = character.getPlayerClues().size();
		int required = character.getCluesNeeded();
		return Texts.menuTitle("clue.menu-title", "required", required, "stored", stored, "max", Cache.maxClues);
	}

	public static String progressLine(RPCharacter character) {
		int stored = character.getPlayerClues().size();
		int required = character.getCluesNeeded();
		return Texts.line("clue.required-stored-max", "required", required, "stored", stored, "max", Cache.maxClues);
	}

	public static String lackingCluesMessage(RPCharacter character) {
		return Texts.errorText("clue.character-does-not-enough", "progress", progressLine(character));
	}
}
