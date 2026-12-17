package net.tfminecraft.rpcharacters.calendar;

import net.tfminecraft.rpcharacters.Cache;
import net.tfminecraft.rpcharacters.objects.RPCharacter;
import net.tfminecraft.rpcharacters.objects.races.Race;
import net.tfminecraft.rpcharacters.utils.Texts;

public final class BirthdayValidator {

	private BirthdayValidator() {}

	public static String validateForCharacter(RPCharacter character, String birthdayIso) {
		if (character == null) {
			return Texts.errorText("birthday.no-character-found");
		}
		if (birthdayIso == null || birthdayIso.isBlank()) {
			return Texts.errorText("birthday.invalid-birthday");
		}
		Race race = character.getRace();
		if (race == null) {
			return Texts.errorText("birthday.select-race-before-setting");
		}
		int age = AgeCalculator.computeAgeYears(birthdayIso, FantasyCalendar.getCurrentDate());
		int ageMin = Cache.calendarAgeMinimum;
		int ageMax = race.getAgeMax();
		if (age < ageMin || age > ageMax) {
			return Texts.errorText("birthday.age-must-between-race", "age_min", ageMin, "age_max", ageMax);
		}
		return null;
	}
}
