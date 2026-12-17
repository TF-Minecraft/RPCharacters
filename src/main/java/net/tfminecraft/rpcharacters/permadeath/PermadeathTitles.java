package net.tfminecraft.rpcharacters.permadeath;

import org.bukkit.entity.Player;

import net.tfminecraft.rpcharacters.objects.trait.Trait;
import net.tfminecraft.rpcharacters.utils.RPTexts;
import net.tfminecraft.rpcharacters.utils.Texts;
import net.tfminecraft.rpcharacters.utils.TraitChangeService;

public final class PermadeathTitles {

	private PermadeathTitles() {
	}

	public static void showInjury(Player player, Trait trait) {
		RPTexts.longTitle(player, TraitChangeService.resolveGainedMessage(trait), " ");
	}

	public static void showPermakill(Player player, String killedName, String replacementName, PermakillCause cause) {
		RPTexts.longTitle(player, buildPermakillTitle(killedName), buildReplacementSubtitle(replacementName));
		RPTexts.send(player, buildPermakillChat(killedName, cause));
	}

	private static String buildPermakillTitle(String killedName) {
		return Texts.errorText("permadeath.died", "character", killedName);
	}

	private static String buildPermakillChat(String killedName, PermakillCause cause) {
		if (cause == PermakillCause.PERMADEATH_ZONE) {
			return Texts.errorText("permadeath.killed-in-zone", "character", killedName);
		}
		if (cause == PermakillCause.STRIKES) {
			return Texts.errorText("permadeath.killed-by-final-strike", "character", killedName);
		}
		return Texts.errorText("permadeath.killed", "character", killedName);
	}

	private static String buildReplacementSubtitle(String replacementName) {
		if (replacementName != null) {
			return Texts.line("permadeath.now-playing-as", "character", replacementName);
		}
		return Texts.errorText("permadeath.no-active-character");
	}
}
