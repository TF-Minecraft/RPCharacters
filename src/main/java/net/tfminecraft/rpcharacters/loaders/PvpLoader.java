package net.tfminecraft.rpcharacters.loaders;

import java.io.File;
import java.io.IOException;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import net.tfminecraft.tlibs.armour.ArmorType;
import net.tfminecraft.tlibs.interfaces.LoaderInterface;

public final class PvpLoader implements LoaderInterface {

	private static int startRadius = 16;
	private static int startWarnSeconds = 10;
	private static int startCountdownFrom = 5;
	private static int startActiveMinutes = 15;
	private static int knockoutSeconds = 30;
	private static int blindnessAmplifier = 4;
	private static int knockoutBlindnessSeconds = 60;
	private static int lethalConfirmSeconds = 30;
	private static long freezePeriodTicks = 1L;
	private static int decisionSeconds = 300;
	private static int sameTargetCooldownHours = 24;
	private static boolean strikeDecayEnabled = false;
	private static int strikeDecayDays = 14;
	private static int helmetDonSeconds = 1;
	private static int chestplateDonSeconds = 4;
	private static int leggingsDonSeconds = 3;
	private static int bootsDonSeconds = 2;
	private static int donSlownessAmplifier = 1;

	@Override
	public void load(File configFile) {
		FileConfiguration config = new YamlConfiguration();
		try {
			config.load(configFile);
		} catch (IOException | InvalidConfigurationException e) {
			e.printStackTrace();
		}

		startRadius = Math.max(0, config.getInt("start-radius", 16));
		startWarnSeconds = Math.max(1, config.getInt("start-warn-seconds", 10));
		startCountdownFrom = Math.max(1, config.getInt("start-countdown-from", 5));
		startActiveMinutes = Math.max(0, config.getInt("start-active-minutes", 15));
		knockoutSeconds = Math.max(1, config.getInt("knockout-seconds", 30));
		blindnessAmplifier = Math.max(0, config.getInt("blindness-amplifier", 4));
		knockoutBlindnessSeconds = Math.max(0, config.getInt("knockout-blindness-seconds", 60));
		lethalConfirmSeconds = Math.max(1, config.getInt("lethal-confirm-seconds", 30));
		freezePeriodTicks = Math.max(1L, config.getLong("freeze-period-ticks", 1L));
		decisionSeconds = Math.max(1, config.getInt("strikes.decision-seconds", 300));
		sameTargetCooldownHours = Math.max(0, config.getInt("strikes.same-target-cooldown-hours", 24));
		strikeDecayEnabled = config.getBoolean("strikes.decay.enabled", false);
		strikeDecayDays = Math.max(1, config.getInt("strikes.decay.days", 14));
		helmetDonSeconds = Math.max(0, config.getInt("armour.don-seconds.helmet", 1));
		chestplateDonSeconds = Math.max(0, config.getInt("armour.don-seconds.chestplate", 4));
		leggingsDonSeconds = Math.max(0, config.getInt("armour.don-seconds.leggings", 3));
		bootsDonSeconds = Math.max(0, config.getInt("armour.don-seconds.boots", 2));
		donSlownessAmplifier = Math.max(-1, config.getInt("armour.slowness-amplifier", 1));
	}

	public static int getStartRadius() {
		return startRadius;
	}

	public static int getStartWarnSeconds() {
		return startWarnSeconds;
	}

	public static int getStartCountdownFrom() {
		return startCountdownFrom;
	}

	public static int getStartActiveMinutes() {
		return startActiveMinutes;
	}

	public static long getStartActiveMs() {
		return startActiveMinutes * 60_000L;
	}

	public static int getKnockoutSeconds() {
		return knockoutSeconds;
	}

	public static int getBlindnessAmplifier() {
		return blindnessAmplifier;
	}

	/** How long a knockout blinds, counted from when the player goes down. 0 for no blindness. */
	public static int getKnockoutBlindnessSeconds() {
		return knockoutBlindnessSeconds;
	}

	public static int getLethalConfirmSeconds() {
		return lethalConfirmSeconds;
	}

	public static long getLethalConfirmMs() {
		return lethalConfirmSeconds * 1000L;
	}

	public static long getFreezePeriodTicks() {
		return freezePeriodTicks;
	}

	public static int getDecisionSeconds() {
		return decisionSeconds;
	}

	public static long getDecisionMs() {
		return decisionSeconds * 1000L;
	}

	public static int getSameTargetCooldownHours() {
		return sameTargetCooldownHours;
	}

	/** 0 when the cooldown is disabled. */
	public static long getSameTargetCooldownMs() {
		return sameTargetCooldownHours * 3_600_000L;
	}

	public static boolean isStrikeDecayEnabled() {
		return strikeDecayEnabled;
	}

	public static long getStrikeDecayMs() {
		return strikeDecayDays * 86_400_000L;
	}

	/** How long putting on a piece in this slot takes. 0 equips it at once. */
	public static long getDonMs(ArmorType type) {
		int seconds = switch (type) {
			case HELMET -> helmetDonSeconds;
			case CHESTPLATE -> chestplateDonSeconds;
			case LEGGINGS -> leggingsDonSeconds;
			case BOOTS -> bootsDonSeconds;
		};
		return seconds * 1000L;
	}

	/** -1 when fastening armour does not slow the player. */
	public static int getDonSlownessAmplifier() {
		return donSlownessAmplifier;
	}
}
