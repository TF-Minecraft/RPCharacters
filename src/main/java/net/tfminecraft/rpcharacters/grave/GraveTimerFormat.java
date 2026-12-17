package net.tfminecraft.rpcharacters.grave;

import net.tfminecraft.rpcharacters.utils.Texts;

public final class GraveTimerFormat {

	private GraveTimerFormat() {
	}

	public static String timerLine(Grave grave) {
		int expireSeconds = GraveLoader.getExpireSeconds();
		if (expireSeconds <= 0 || grave == null) {
			return null;
		}
		long remaining = GraveExpiryLogic.remainingMillis(
				grave.getCreated(), System.currentTimeMillis(), expireSeconds);
		String line = remaining <= 0 ? Texts.line("grave.timer-expiring")
				: Texts.line("grave.timer", "time", GraveExpiryLogic.formatRemainingTime(remaining));
		return line.isBlank() ? null : line;
	}
}
