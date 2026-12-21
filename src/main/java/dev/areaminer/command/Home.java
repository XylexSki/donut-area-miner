package dev.areaminer.command;

import dev.areaminer.config.Config;
import dev.areaminer.config.Config.HomeVia;
import java.util.Random;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Util;

/** Saves a checkpoint per layer and returns to it when the player ends up outside the area. */
public final class Home {
	private enum State { IDLE, SAVING, RETURNING }

	private static final long RETURN_TIMEOUT_MS = 10_000;

	private final Random random = new Random();
	private State state = State.IDLE;
	private BlockPos saved;
	private long at;

	public void reset() {
		state = State.IDLE;
		saved = null;
	}

	/** @return true while the player should stand still */
	public boolean tick(Minecraft mc, boolean insideArea) {
		long now = Util.getMillis();
		if (state == State.SAVING && now >= at) {
			send(mc, slot(Config.SETHOME_CMD.get()));
			at = now + delay();
			state = State.IDLE;
		} else if (state == State.RETURNING && now >= at && (insideArea || now >= at + RETURN_TIMEOUT_MS)) {
			state = State.IDLE;
		}
		return state != State.IDLE || now < at;
	}

	/** Saves once for every new layer. Call only when the player stands somewhere safe. */
	public void checkpoint(Minecraft mc, BlockPos feet) {
		if (saved != null && saved.getY() == feet.getY()) {
			return;
		}
		saved = feet.immutable();
		if (Config.HOME_VIA.get() == HomeVia.HOME) {
			send(mc, slot(Config.DELHOME_CMD.get()));
			state = State.SAVING;
			at = Util.getMillis() + delay();
		}
	}

	/** @return false when there is no checkpoint to return to */
	public boolean goBack(Minecraft mc) {
		if (saved == null) {
			return false;
		}
		send(mc, Config.HOME_VIA.get() == HomeVia.HOME ? slot(Config.HOME_CMD.get()) : Config.TP_CMD.get()
				.replace("%x%", saved.getX() + ".5").replace("%y%", saved.getY() + "").replace("%z%", saved.getZ() + ".5"));
		saved = null; // one return per checkpoint
		state = State.RETURNING;
		at = Util.getMillis() + delay();
		return true;
	}

	private long delay() {
		return (long) (Config.COMMAND_DELAY.get().sample(random) * 1000);
	}

	private static String slot(String command) {
		return command.replace("%slot%", Config.HOME_SLOT.asInt() + "");
	}

	static void send(Minecraft mc, String command) {
		mc.player.connection.sendCommand(command.substring(1));
	}
}
