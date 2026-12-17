package net.tfminecraft.rpcharacters.classpick;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.logging.Logger;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import net.tfminecraft.rpcharacters.RPCharacters;
import net.tfminecraft.rpcharacters.creation.Stage;
import net.tfminecraft.rpcharacters.creation.StageEditLock;
import net.tfminecraft.rpcharacters.creation.StageRevisions;
import net.tfminecraft.rpcharacters.identity.DisplayIdentityService;
import net.tfminecraft.rpcharacters.managers.PlayerManager;
import net.tfminecraft.rpcharacters.objects.PlayerData;
import net.tfminecraft.rpcharacters.objects.RPCharacter;
import net.tfminecraft.rpcharacters.paidchange.PaidChangeRule;
import net.tfminecraft.rpcharacters.paidchange.PaidChangeService;
import net.tfminecraft.rpcharacters.utils.AgeFormatter;
import net.tfminecraft.rpcharacters.utils.Texts;

/**
 * {@code /rpcharacter admin classpicks <player> [reset|freesubclass|paid <count>]}: staff read or
 * change the class pick state of the character another online player is playing.
 * <ul>
 * <li>no action: show the class, the free window, the paid change count and what picks cost;</li>
 * <li>{@code reset}: what {@code resetclasses} does, for this character only. Its class stage
 * window starts again now, paid change prices start over and its next subclass is free;</li>
 * <li>{@code freesubclass}: only make the next subclass pick free;</li>
 * <li>{@code paid <count>}: set how many paid class changes it has made, which picks the next
 * price from the class paid-change rule.</li>
 * </ul>
 * The class itself is never changed. Uses the {@code resetclasses} permission.
 */
public final class ClassPickAdminCommand {

	public static final String SUBCOMMAND = "classpicks";
	public static final List<String> ACTIONS = List.of("reset", "freesubclass", "paid");

	private static final Logger LOG = Logger.getLogger("RPCharacters");

	private ClassPickAdminCommand() {}

	public static boolean canUse(CommandSender sender) {
		return ClassPickReset.canUse(sender);
	}

	public static boolean handle(CommandSender sender, String[] args, int index) {
		if (!canUse(sender)) {
			Texts.noPermission(sender);
			return true;
		}
		if (args.length <= index || args.length > index + 3) {
			Texts.usage(sender, "class-admin.picks-usage");
			return true;
		}
		Player target = Bukkit.getPlayerExact(args[index]);
		PlayerData data = target == null ? null : PlayerManager.get(target);
		RPCharacter character = data == null ? null : data.getActiveCharacter();
		if (character == null) {
			Texts.error(sender, target == null ? "common.player-not-online" : "common.no-active-character", "player", args[index]);
			return true;
		}
		Stage stage = ClassPickService.classStage();
		PaidChangeRule rule = PaidChangeService.ruleFor(stage);
		String who = Texts.line("class-admin.character", "name", DisplayIdentityService.resolveCharacterName(character), "player", target.getName());
		if (args.length == index + 1) {
			sendInfo(sender, who, character, stage, rule);
			return true;
		}
		String action = args[index + 1].toLowerCase(Locale.ROOT);
		boolean paid = action.equals("paid");
		if (!ACTIONS.contains(action) || paid != (args.length == index + 3)) {
			Texts.usage(sender, "class-admin.picks-usage");
			return true;
		}
		if (character.getPendingClassPick() != null || character.getPendingPaidChange() != null) {
			Texts.staff(sender, "class-admin.class-payment-still-being", "who", who);
			return true;
		}
		switch (action) {
			case "reset" -> {
				if (stage == null) {
					Texts.error(sender, "class-admin.there-no-class-stage");
					return true;
				}
				reset(character, stage, rule, Instant.now().getEpochSecond());
				Texts.staff(sender, "class-admin.picks-reset", "who", who, "window", window(stage));
			}
			case "freesubclass" -> {
				character.setSubclassPicked(false);
				Texts.staff(sender, "class-admin.subclass-freed", "who", who);
			}
			default -> {
				if (rule == null) {
					Texts.error(sender, "class-admin.there-no-class-paid", "amount", ClassPickService.priceText(ClassPickService.settings().changeCost()));
					return true;
				}
				Integer count = parseCount(args[index + 2]);
				if (count == null) {
					Texts.error(sender, "class-admin.count-must-whole-number");
					return true;
				}
				character.setPaidChangeCount(rule.getStageId(), count);
				Texts.staff(sender, "class-admin.paid-count-set", "who", who, "count", count,
						"amount", ClassPickService.priceText(rule.costAfter(count)));
			}
		}
		RPCharacters.getPlayerManager().savePlayer(target);
		LOG.info("[RPCharacters] " + sender.getName() + " ran classpicks " + action
				+ (paid ? " " + args[index + 2] : "") + " for " + target.getName() + " (character " + character.getId() + ").");
		if (!target.equals(sender) && !action.equals("paid")) {
			if (action.equals("reset")) {
				Texts.success(target, "class.staff-reset", "window", window(stage));
			} else {
				Texts.success(target, "class.staff-freed-subclass");
			}
		}
		return true;
	}

	/** One character's {@code resetclasses}: a fresh class window from now, no paid changes, a free subclass. */
	static void reset(RPCharacter character, Stage stage, PaidChangeRule rule, long nowEpochSeconds) {
		String key = StageRevisions.key(stage);
		character.setStageRevision(key, Math.max(stage.getRevision(), character.getStageRevision(key)), nowEpochSeconds);
		character.setPaidChangeCount(key, 0);
		if (rule != null) {
			character.setPaidChangeCount(rule.getStageId(), 0);
		}
		character.setSubclassPicked(false);
	}

	private static void sendInfo(CommandSender sender, String who, RPCharacter character, Stage stage, PaidChangeRule rule) {
		String className = character.hasMMOClass() ? character.getMMOClass() : "none";
		Texts.staff(sender, "class-admin.class", "who", who, "class_name", className);
		long freeFor = stage == null ? 0L : StageEditLock.lockRemainingMs(stage, character);
		boolean open = stage != null && StageEditLock.canEdit(stage, character);
		if (!open) {
			Texts.staff(sender, "class-admin.free-changes-closed");
		} else if (freeFor > 0) {
			Texts.staff(sender, "class-admin.free-changes-for", "time", AgeFormatter.formatCountdown(freeFor));
		} else {
			Texts.staff(sender, "class-admin.free-changes-always");
		}
		Texts.staff(sender, ClassPickService.freeSubclassOpen(character) ? "class-admin.subclass-free" : "class-admin.subclass-not-free");
		if (rule == null) {
			Texts.staff(sender, "class-admin.class-changes-cost", "amount", ClassPickService.priceText(ClassPickService.settings().changeCost()));
			return;
		}
		int paid = character.getPaidChangeCount(rule.getStageId());
		Texts.staff(sender, "class-admin.paid-class-changes-next", "paid", paid, "amount", ClassPickService.priceText(rule.costAfter(paid)));
	}

	private static String window(Stage stage) {
		return stage.getLockTimeMs() < 0 ? "always" : "for " + AgeFormatter.formatCountdown(stage.getLockTimeMs());
	}

	private static Integer parseCount(String token) {
		try {
			int count = Integer.parseInt(token);
			return count < 0 ? null : count;
		} catch (NumberFormatException e) {
			return null;
		}
	}
}
