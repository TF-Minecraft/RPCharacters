package net.tfminecraft.rpcharacters.utils;

import java.util.List;
import java.util.Map;

import org.bukkit.entity.Player;

import net.tfminecraft.rpcharacters.loaders.TraitLoader;
import net.tfminecraft.rpcharacters.objects.RPCharacter;
import net.tfminecraft.rpcharacters.objects.trait.Trait;
import net.tfminecraft.rpcharacters.RPCharacters;
import net.tfminecraft.rpcharacters.mmocore.AttributePointService;

public final class TraitChangeService {

	private TraitChangeService() {
	}

	public static void addTrait(Player player, RPCharacter character, Trait trait) {
		if (character.isActive()) {
			Map<String, Integer> before = Integrator.snapshot(character);
			character.addTrait(trait);
			character.update();
			new Integrator().reapply(player, before, character);
			AttributePointService.refreshAfterCreationLayerChange(player, character);
		} else {
			character.addTrait(trait);
			character.update();
		}

		RPCharacters.getPlayerManager().savePlayer(player);
		RPCharacters.getPlayerManager().reevaluateFreeze(player);
	}

	public static void removeTrait(Player player, RPCharacter character, Trait trait) {
		if (character.isActive()) {
			Map<String, Integer> before = Integrator.snapshot(character);
			character.removeTrait(trait);
			character.update();
			new Integrator().reapply(player, before, character);
			AttributePointService.refreshAfterCreationLayerChange(player, character);
		} else {
			character.removeTrait(trait);
			character.update();
		}

		RPCharacters.getPlayerManager().savePlayer(player);
		RPCharacters.getPlayerManager().reevaluateFreeze(player);
	}

	/** Removes {@code removed} and adds {@code added} as one change: one reapply, one save. */
	public static void replaceTraits(Player player, RPCharacter character, List<Trait> removed, Trait added) {
		Map<String, Integer> before = character.isActive() ? Integrator.snapshot(character) : null;
		for (Trait trait : removed) {
			character.removeTrait(trait);
		}
		character.addTrait(added);
		character.update();
		if (before != null) {
			new Integrator().reapply(player, before, character);
			AttributePointService.refreshAfterCreationLayerChange(player, character);
		}

		RPCharacters.getPlayerManager().savePlayer(player);
		RPCharacters.getPlayerManager().reevaluateFreeze(player);
	}

	/**
	 * Gives a character its saved traits and race back once their config is loaded again. Doesn't save.
	 *
	 * @return true when something came back
	 */
	public static boolean restoreMissing(Player player, RPCharacter character) {
		if (!character.hasMissingContent()) {
			return false;
		}
		Map<String, Integer> before = Integrator.snapshot(character);
		if (!character.restoreMissing()) {
			return false;
		}
		character.update();
		if (character.isActive()) {
			new Integrator().reapply(player, before, character);
		}
		return true;
	}

	public static void sendGainedMessage(Player player, Trait trait) {
		RPTexts.send(player, resolveGainedMessage(trait));
	}

	public static String resolveGainedMessage(Trait trait) {
		String message = trait.getGainedMessage();
		if (message != null && !message.isBlank()) {
			return message;
		}
		return Texts.line("trait.gained-trait", "trait", trait.getName());
	}

	public static void sendLostMessage(Player player, Trait trait) {
		RPTexts.send(player, resolveLostMessage(trait));
	}

	public static String resolveLostMessage(Trait trait) {
		String message = trait.getLostMessage();
		if (message != null && !message.isBlank()) {
			return message;
		}
		return Texts.errorText("trait.lost-trait", "trait", trait.getName());
	}

	public static boolean replaceInjuryWithProsthetic(Player player, RPCharacter character, String injuryId,
			String prostheticId) {
		Trait injury = findOwnedTrait(character, injuryId);
		Trait prosthetic = TraitLoader.getByString(prostheticId);
		if (injury == null || prosthetic == null) {
			return false;
		}

		removeTrait(player, character, injury);
		sendLostMessage(player, injury);
		addTrait(player, character, prosthetic);
		sendGainedMessage(player, prosthetic);
		return true;
	}

	public static boolean replaceProsthetic(Player player, RPCharacter character, String fromId, String toId) {
		Trait fromTrait = findOwnedTrait(character, fromId);
		Trait toTrait = TraitLoader.getByString(toId);
		if (fromTrait == null || toTrait == null) {
			return false;
		}

		removeTrait(player, character, fromTrait);
		sendLostMessage(player, fromTrait);
		addTrait(player, character, toTrait);
		sendGainedMessage(player, toTrait);
		return true;
	}

	private static Trait findOwnedTrait(RPCharacter character, String traitId) {
		if (traitId == null || traitId.isBlank()) {
			return null;
		}
		for (Trait trait : character.getTraits()) {
			if (trait.getId().equalsIgnoreCase(traitId)) {
				return trait;
			}
		}
		return null;
	}
}
