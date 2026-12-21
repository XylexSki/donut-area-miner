package dev.areaminer.command;

import java.util.OptionalDouble;

/** Limits how often the shop may be used in one session and what may be bought. */
public final class PurchaseGuard {
	private int tries;
	private long lastTry;
	private boolean locked;

	/** @return why a new shop command is not allowed right now, or null when it is */
	public String refuse(long nowMs, int maxTries, double cooldownSeconds) {
		if (locked) {
			return "shop is off until the next start";
		}
		if (tries >= maxTries) {
			return "shop limit reached";
		}
		if (tries > 0 && nowMs - lastTry < cooldownSeconds * 1000) {
			return "shop cooldown";
		}
		return null;
	}

	/** Call before the command is sent, so a failure still counts. */
	public void recordTry(long nowMs) {
		tries++;
		lastTry = nowMs;
	}

	/** After an unclear result nothing more is bought this session. */
	public void lock() {
		locked = true;
	}

	public static boolean affordable(OptionalDouble price, double limit) {
		return price.isPresent() && price.getAsDouble() >= 0 && price.getAsDouble() <= limit;
	}
}
