package net.tfminecraft.rpcharacters.loaders;

import java.io.File;
import java.io.IOException;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import net.tfminecraft.tlibs.interfaces.LoaderInterface;

/** Settings for {@code /duel}, read from duel.yml. */
public final class DuelLoader implements LoaderInterface {

	private static int challengeRange = 16;
	private static int challengeSeconds = 30;
	private static int countdownSeconds = 3;
	private static int leashRange = 32;
	private static int maxMinutes = 10;
	private static int announceRadius = 0;

	@Override
	public void load(File configFile) {
		FileConfiguration config = new YamlConfiguration();
		try {
			config.load(configFile);
		} catch (IOException | InvalidConfigurationException e) {
			e.printStackTrace();
		}

		challengeRange = Math.max(1, config.getInt("challenge-range", 16));
		challengeSeconds = Math.max(1, config.getInt("challenge-seconds", 30));
		countdownSeconds = Math.max(0, config.getInt("countdown-seconds", 3));
		leashRange = Math.max(1, config.getInt("leash-range", 32));
		maxMinutes = Math.max(0, config.getInt("max-minutes", 10));
		announceRadius = Math.max(0, config.getInt("announce-radius", 0));
	}

	public static int getChallengeRange() {
		return challengeRange;
	}

	public static long getChallengeMs() {
		return challengeSeconds * 1000L;
	}

	public static int getChallengeSeconds() {
		return challengeSeconds;
	}

	public static int getCountdownSeconds() {
		return countdownSeconds;
	}

	public static int getLeashRange() {
		return leashRange;
	}

	/** 0 when duels have no time limit. */
	public static long getMaxMs() {
		return maxMinutes * 60_000L;
	}

	/** 0 when nobody else is told about duels. */
	public static int getAnnounceRadius() {
		return announceRadius;
	}

}
