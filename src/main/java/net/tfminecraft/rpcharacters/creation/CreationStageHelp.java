package net.tfminecraft.rpcharacters.creation;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.bukkit.entity.Player;

import net.tfminecraft.tlibs.shaded.lang3.text.WordUtils;
import net.tfminecraft.rpcharacters.Cache;
import net.tfminecraft.rpcharacters.creation.stages.AttributesStage;
import net.tfminecraft.rpcharacters.creation.stages.ClueStage;
import net.tfminecraft.rpcharacters.creation.stages.InfoStage;
import net.tfminecraft.rpcharacters.creation.stages.QuestionStage;
import net.tfminecraft.rpcharacters.creation.stages.SelectionStage;
import net.tfminecraft.rpcharacters.creation.stages.SetterStage;
import net.tfminecraft.rpcharacters.creation.stages.SummaryStage;
import net.tfminecraft.rpcharacters.creation.stages.WardrobeStage;
import net.tfminecraft.rpcharacters.objects.Question;
import net.tfminecraft.rpcharacters.objects.RPCharacter;
import net.tfminecraft.rpcharacters.utils.ClueFormatter;
import net.tfminecraft.rpcharacters.utils.RPTexts;
import net.tfminecraft.rpcharacters.utils.Texts;

/**
 * On-demand chat recap of the creation stage a player is on, including
 * instructions already shown during the stage and the available controls.
 */
public final class CreationStageHelp {

	private static final String STAGE_ID_SUFFIX = "_stage";

	private CreationStageHelp() {
	}

	/** Sends the recap. Read-only: never re-runs the stage or touches inventories. */
	public static void send(Player p, CharacterCreation cc) {
		if (cc.getWizard() != null) {
			cc.getWizard().resume();
			return;
		}
		Stage stage = cc.getActiveStage();
		if (stage == null) {
			Texts.error(p, "creation-help.there-nothing-recap-right");
			return;
		}
		RPTexts.send(p, RPTexts.separator());
		Texts.info(p, "creation-help.stage", "stage", stageName(stage));
		List<String> lines = bodyLines(stage, cc);
		if (lines.isEmpty()) {
			sendBody(p, Texts.line("creation-help.no-extra-information-stage"));
		}
		for (String line : lines) {
			sendBody(p, line);
		}
		for (String hint : hintLines(cc)) {
			sendPlain(p, hint);
		}
		RPTexts.send(p, RPTexts.separator());
	}

	private static List<String> bodyLines(Stage stage, CharacterCreation cc) {
		List<String> lines = new ArrayList<>();
		if (stage instanceof InfoStage info) {
			for (String message : info.getMessages()) {
				String body = messageBody(InfoStage.substitutePlaceholders(message));
				if (!body.isBlank()) {
					lines.add(Texts.configLine(body));
				}
			}
		} else if (stage instanceof ClueStage clue) {
			lines.addAll(clueLines(clue, cc.getCharacter()));
		} else if (stage instanceof SetterStage setter) {
			String body = messageBody(setter.getMessage());
			if (!body.isBlank()) {
				lines.add(Texts.configLine(body));
			}
		} else if (stage instanceof QuestionStage question) {
			lines.addAll(questionLines(question));
		} else if (stage instanceof SelectionStage selection) {
			lines.addAll(selectionLines(selection));
		} else if (stage instanceof AttributesStage attributes) {
			lines.add(Texts.line("creation-help.spend-points-menu-then"));
			lines.add(Texts.line("creation-help.points-left", "remaining", attributes.getRemaining(), "pool", attributes.getPool()));
			lines.add(Texts.line("creation-help.highest-rank-per-attribute", "max", attributes.getMaxRank()));
			lines.add(Texts.line("creation-help.menu-reopens-itself-if"));
		} else if (stage instanceof SummaryStage) {
			lines.add(Texts.line("creation-help.check-every-entry-menu"));
			lines.add(Texts.line("creation-help.click-entry-redo-stage"));
		} else if (stage instanceof WardrobeStage) {
			lines.add(Texts.line("creation-help.skins-live-website-game"));
		}
		return lines;
	}

	private static List<String> clueLines(ClueStage clue, RPCharacter character) {
		List<String> lines = new ArrayList<>();
		String template = clue.getMessage();
		if (character == null) {
			lines.add(Texts.configLine(messageBody(template)));
			return lines;
		}
		int current = character.getPlayerClues().size() + 1;
		int needed = character.getCluesNeeded();
		lines.add(Texts.configLine(messageBody(template
				.replace("{current}", String.valueOf(current))
				.replace("{needed}", String.valueOf(needed)))));
		lines.add(Texts.line("creation-help.each-clue-must-characters", "min", Cache.clueMinLength, "max", Cache.clueMaxLength));
		return lines;
	}

	private static List<String> questionLines(QuestionStage question) {
		List<String> lines = new ArrayList<>();
		List<Question> questions = question.getQuestions();
		int index = question.getCurrentQuestion();
		if (index >= 0 && index < questions.size()) {
			lines.add(Texts.line("creation-help.question", "number", (index + 1), "count", questions.size()));
			lines.add(Texts.configLine(questions.get(index).getQuestion()));
		}
		lines.add(Texts.line("creation-help.type-answer-chat"));
		return lines;
	}

	private static List<String> selectionLines(SelectionStage selection) {
		List<String> lines = new ArrayList<>();
		lines.add(Texts.line("creation-help.pick-options-menu-then"));
		int min = selection.getMinSelections();
		int max = selection.getMaxSelections();
		if (max > 1) {
			lines.add(Texts.line("creation-help.may-pick-them", "min", min, "max", max));
		} else if (min > 0) {
			lines.add(Texts.line("creation-help.must-pick", "min", min));
		}
		if (selection.hasPoints()) {
			lines.add(Texts.line("creation-help.points-left-2", "points", selection.getPoints(), "initial_points", selection.getInitialPoints()));
		}
		lines.add(Texts.line("creation-help.menu-reopens-itself-if"));
		return lines;
	}

	private static List<String> hintLines(CharacterCreation cc) {
		List<String> hints = new ArrayList<>();
		if (cc.canNext()) {
			hints.add(Texts.line("creation-help.rpcharacter-next-move"));
		}
		if (cc.isPreview()) {
			hints.add(Texts.line("creation-help.rpcharacter-cancel-leave-preview"));
			return hints;
		}
		hints.add(Texts.line("creation-help.rpcharacter-back-redo-stage"));
		if (!cc.isEditing()) {
			hints.add(Texts.line("creation-help.rpcharacter-cancel-start-over"));
		}
		return hints;
	}

	/** Readable stage name: the stage title when it has one, otherwise what it sets, otherwise its id. */
	// Preserve configured stage-name capitalization.
	@SuppressWarnings("deprecation")
	private static String stageName(Stage stage) {
		if (stage instanceof InfoStage info) {
			for (String message : info.getMessages()) {
				if (message == null || !message.toLowerCase(Locale.ROOT).startsWith("title(")) {
					continue;
				}
				String plain = ClueFormatter.stripColor(Texts.configLine(messageBody(message)));
				if (!plain.isBlank()) {
					return plain;
				}
			}
		}
		if (stage instanceof SetterStage setter && setter.getTarget() != null && !setter.getTarget().isBlank()) {
			return WordUtils.capitalize(setter.getTarget().replace('_', ' ').trim());
		}
		return prettyId(stage.getId());
	}

	// Keep the existing display-name capitalization rules used by configuration and item names.
	@SuppressWarnings("deprecation")
	private static String prettyId(String id) {
		if (id == null || id.isBlank()) {
			return Texts.plain("creation.help-title");
		}
		String cleaned = id.toLowerCase(Locale.ROOT);
		if (cleaned.endsWith(STAGE_ID_SUFFIX)) {
			cleaned = cleaned.substring(0, cleaned.length() - STAGE_ID_SUFFIX.length());
		}
		return WordUtils.capitalize(cleaned.replace('_', ' ').trim());
	}

	/** Pulls the display text out of {@code title(...)}, {@code subtitle(...)} or {@code chat(...)} copy. */
	private static String messageBody(String raw) {
		if (raw == null || raw.isBlank()) {
			return "";
		}
		int open = raw.indexOf('(');
		int close = raw.lastIndexOf(')');
		if (open < 0 || close < open) {
			return raw.trim();
		}
		return raw.substring(open + 1, close).trim();
	}

	private static void sendBody(Player p, String body) {
		Texts.list(p, "creation-help.line", "text", RPTexts.formatGui(body));
	}

	private static void sendPlain(Player p, String line) {
		p.sendMessage(RPTexts.formatGui(line));
	}
}
