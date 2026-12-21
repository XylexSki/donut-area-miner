package dev.areaminer;

import dev.areaminer.config.Config.OnProblem;

/** Decides whether mining may go on this tick. */
public final class Safety {
	public enum Action { RUN, PAUSE, STOP }

	public record Verdict(Action action, String reason) {
	}

	/**
	 * @param sinceInputMs time since the player last touched a control
	 * @param toolReady    a usable tool is in hand or can be fetched
	 * @param freeSlots    empty inventory slots
	 */
	public record Snapshot(boolean alive, float health, boolean inLava, boolean foreignScreen, boolean windowActive,
			long sinceInputMs, boolean toolReady, int freeSlots) {
	}

	public record Limits(double minHealth, double inputWaitSeconds, int minFreeSlots, OnProblem onProblem) {
	}

	private static final Verdict RUN = new Verdict(Action.RUN, "");

	private Safety() {
	}

	public static Verdict check(Snapshot s, Limits limits) {
		if (!s.alive) {
			return new Verdict(Action.STOP, "You died");
		}
		if (s.inLava) {
			return new Verdict(Action.STOP, "In lava");
		}
		if (limits.minHealth > 0 && s.health <= limits.minHealth) {
			return new Verdict(Action.STOP, "Low health");
		}
		if (s.foreignScreen) {
			return new Verdict(Action.PAUSE, "Menu open");
		}
		if (!s.windowActive) {
			return new Verdict(Action.PAUSE, "Click the game window");
		}
		// At a wait of 0 a control that is held right now (sinceInput = 0) still pauses.
		if (s.sinceInputMs <= limits.inputWaitSeconds * 1000) {
			return new Verdict(Action.PAUSE, "You have control");
		}
		Action problem = limits.onProblem == OnProblem.STOP ? Action.STOP : Action.PAUSE;
		if (!s.toolReady) {
			return new Verdict(problem, "Tool missing or worn out");
		}
		if (s.freeSlots < limits.minFreeSlots) {
			return new Verdict(problem, "Inventory full");
		}
		return RUN;
	}
}
