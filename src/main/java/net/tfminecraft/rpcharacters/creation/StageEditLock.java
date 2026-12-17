package net.tfminecraft.rpcharacters.creation;

import org.bukkit.entity.Player;

import net.tfminecraft.rpcharacters.aspect.ArcanumRoll;
import net.tfminecraft.rpcharacters.objects.RPCharacter;
import net.tfminecraft.rpcharacters.utils.AgeFormatter;
import net.tfminecraft.rpcharacters.utils.Texts;

public final class StageEditLock {

	public static final String BYPASS_PERMISSION = "rpchar.edit.bypass-lock";

	private StageEditLock() {}

	public static String sealedMessage() {
		return Texts.errorText("creation.aspect-arcanum-bound-character");
	}

	/**
	 * Locked for good, whatever the lock-time, bypass permission or paid changes say: the
	 * character has the Aspect of Arcanum and this is its selection stage.
	 */
	public static boolean isSealed(Stage stage, RPCharacter character) {
		return ArcanumRoll.seals(stage, character);
	}

	public static boolean canEdit(Player player, Stage stage, RPCharacter character) {
		if (isSealed(stage, character)) {
			return false;
		}
		if (player != null && player.hasPermission(BYPASS_PERMISSION)) {
			return true;
		}
		return canEdit(stage, character);
	}

	public static boolean canEdit(Stage stage, RPCharacter character) {
		if (stage == null || character == null || isSealed(stage, character)) {
			return false;
		}
		long lockMs = stage.getLockTimeMs();
		if (lockMs < 0) {
			return true;
		}
		return StageRevisions.secondsIntoWindow(stage, character) * 1000L < lockMs;
	}

	public static long lockRemainingMs(Stage stage, RPCharacter character) {
		if (stage == null || character == null || isSealed(stage, character)) {
			return 0L;
		}
		long lockMs = stage.getLockTimeMs();
		if (lockMs < 0) {
			return 0L;
		}
		long remaining = lockMs - (StageRevisions.secondsIntoWindow(stage, character) * 1000L);
		return Math.max(0L, remaining);
	}

	public static String lockLore(Stage stage, RPCharacter character) {
		if (isSealed(stage, character)) {
			return Texts.errorText("creation.locked");
		}
		if (stage == null || character == null || stage.getLockTimeMs() < 0) {
			return null;
		}
		long remaining = lockRemainingMs(stage, character);
		if (remaining <= 0) {
			return Texts.errorText("creation.locked");
		}
		return Texts.line("creation.lock", "time", AgeFormatter.formatCountdown(remaining));
	}
}
