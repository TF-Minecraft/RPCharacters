package net.tfminecraft.rpcharacters.aspect;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;
import java.util.random.RandomGenerator;

import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import net.tfminecraft.rpcharacters.RPCharacters;
import net.tfminecraft.rpcharacters.creation.Stage;
import net.tfminecraft.rpcharacters.creation.stages.SelectionStage;
import net.tfminecraft.rpcharacters.loaders.TraitLoader;
import net.tfminecraft.rpcharacters.managers.CreationManager;
import net.tfminecraft.rpcharacters.objects.RPCharacter;
import net.tfminecraft.rpcharacters.objects.trait.Trait;
import net.tfminecraft.rpcharacters.utils.RPTexts;
import net.tfminecraft.rpcharacters.utils.Texts;
import net.tfminecraft.rpcharacters.utils.TraitChangeService;

/**
 * Each character gets one roll for the Aspect of Arcanum once it has played long enough. On a
 * win, Arcanum replaces the character's chosen aspect (every trait sharing Arcanum's key), and
 * that selection stage stays locked while the character has Arcanum. Characters already past
 * the threshold roll on their next playtime tick.
 */
public final class ArcanumRoll {

	public enum Outcome {
		/** Disabled, not played long enough, or already rolled. */
		NOT_DUE,
		/** Rolled, but the character already had Arcanum (granted by hand). */
		ALREADY_HAS,
		MISSED,
		WON
	}

	public record Settings(boolean enabled, String traitId, int oneIn, int afterSeconds) {
		public static final Settings DEFAULT = new Settings(true, "aspect7", 150, 3600);

		public static Settings from(ConfigurationSection section) {
			if (section == null) {
				return DEFAULT;
			}
			String traitId = section.getString("trait", DEFAULT.traitId());
			int oneIn = Math.max(1, section.getInt("one-in", DEFAULT.oneIn()));
			double hours = section.getDouble("after-hours", DEFAULT.afterSeconds() / 3600.0);
			int afterSeconds = (int) Math.max(0L, Math.round(hours * 3600.0));
			return new Settings(section.getBoolean("enabled", DEFAULT.enabled()), traitId, oneIn, afterSeconds);
		}
	}

	private static volatile Settings settings = Settings.DEFAULT;

	private ArcanumRoll() {
	}

	public static void configure(Settings next) {
		settings = next == null ? Settings.DEFAULT : next;
	}

	public static Settings settings() {
		return settings;
	}

	/** The Arcanum trait, or null when the configured id is not loaded. */
	public static Trait arcanum() {
		return TraitLoader.getByString(settings.traitId());
	}

	/** Called from the playtime tick, on the main thread, after the character was credited. */
	public static void check(Player player, RPCharacter character) {
		if (player == null || character == null) {
			return;
		}
		if (CreationManager.activeCreators.containsKey(player)) {
			// An open edit session would write its own selection back over the swap. Roll next tick.
			return;
		}
		Trait arcanum = arcanum();
		if (arcanum == null) {
			return;
		}
		Outcome outcome = roll(character, arcanum, settings, ThreadLocalRandom.current());
		switch (outcome) {
			case NOT_DUE -> {
				return;
			}
			case WON -> grant(player, character, arcanum);
			case ALREADY_HAS, MISSED -> RPCharacters.getPlayerManager().savePlayer(player);
		}
		Bukkit.getLogger().info("[RPCharacters] Arcanum roll for " + player.getName() + " ("
				+ character.getName() + "): " + outcome.name().toLowerCase(Locale.ROOT).replace('_', ' '));
	}

	/**
	 * Decides this character's roll and marks it rolled. Changes no traits: on {@link Outcome#WON}
	 * the caller swaps Arcanum in.
	 */
	public static Outcome roll(RPCharacter character, Trait arcanum, Settings settings, RandomGenerator random) {
		if (!settings.enabled() || character.isArcanumRolled()
				|| character.getOnlinePlaytimeSeconds() < settings.afterSeconds()) {
			return Outcome.NOT_DUE;
		}
		character.setArcanumRolled(true);
		if (hasTrait(character, arcanum)) {
			return Outcome.ALREADY_HAS;
		}
		return random.nextInt(settings.oneIn()) == 0 ? Outcome.WON : Outcome.MISSED;
	}

	/** The traits Arcanum takes the place of: the character's other traits with its key. */
	public static List<Trait> replacedBy(RPCharacter character, Trait arcanum) {
		List<Trait> replaced = new ArrayList<>();
		String key = arcanum.getTraitData().getKey();
		if (key == null) {
			return replaced;
		}
		for (Trait trait : character.getTraits()) {
			if (!trait.getId().equalsIgnoreCase(arcanum.getId())
					&& key.equalsIgnoreCase(trait.getTraitData().getKey())) {
				replaced.add(trait);
			}
		}
		return replaced;
	}

	/** True when the character has Arcanum and the stage is the trait selection it belongs to. */
	public static boolean seals(Stage stage, RPCharacter character) {
		if (!(stage instanceof SelectionStage selection) || character == null
				|| !"trait".equalsIgnoreCase(selection.getTarget())) {
			return false;
		}
		Trait arcanum = arcanum();
		return arcanum != null && arcanum.getTraitData().getKey() != null
				&& arcanum.getTraitData().getKey().equalsIgnoreCase(selection.getKey())
				&& hasTrait(character, arcanum);
	}

	private static boolean hasTrait(RPCharacter character, Trait trait) {
		for (Trait owned : character.getTraits()) {
			if (owned.getId().equalsIgnoreCase(trait.getId())) {
				return true;
			}
		}
		return false;
	}

	private static void grant(Player player, RPCharacter character, Trait arcanum) {
		TraitChangeService.replaceTraits(player, character, replacedBy(character, arcanum), arcanum);
		RPTexts.title(player, arcanum.getName(), Texts.line("trait.arcanum-awakens"), 20, 100, 40);
		TraitChangeService.sendGainedMessage(player, arcanum);
		player.playSound(player.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1.0f, 1.0f);
	}
}
