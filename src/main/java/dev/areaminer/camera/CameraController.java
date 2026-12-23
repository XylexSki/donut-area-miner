package dev.areaminer.camera;

import dev.areaminer.camera.CameraMotion.Angle;
import dev.areaminer.config.Config;
import java.util.Random;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Turns the player and notices when the player turns the camera themselves. */
public final class CameraController {
	private final CameraMotion motion = new CameraMotion(new Random());
	/** What the camera is turning to. Kept until it gets there, so no turn stops halfway. */
	private Angle goal;
	/** Where it is at the end of this tick, or null when it stands still. */
	private Angle to;
	private float seenYaw;
	private float seenPitch;
	private boolean moved;

	/** Call first in every tick. Finishes the turn of the last one. */
	public void beginTick(LocalPlayer player) {
		noticePlayer(player);
		if (to != null) {
			apply(player, to);
			to = null;
		}
	}

	/** Call last in every tick. */
	public void endTick(LocalPlayer player) {
		if (goal == null) {
			return;
		}
		Angle now = angle(player);
		if (Math.abs(now.yaw() - goal.yaw()) < 0.01 && Math.abs(now.pitch() - goal.pitch()) < 0.01) {
			release();
		} else {
			to = motion.step(now, goal, style());
		}
	}

	/** Where the camera points once the last turn is finished. */
	public Angle resting(LocalPlayer player) {
		return goal != null ? goal : angle(player);
	}

	/** @return true when the player moved the camera since the last call */
	public boolean takePlayerMoved() {
		boolean result = moved;
		moved = false;
		return result;
	}

	/** @return true once the camera points there */
	public boolean aimAt(LocalPlayer player, Vec3 point) {
		Vec3 d = point.subtract(player.getEyePosition());
		return aim(player, (float) (Mth.atan2(d.z, d.x) * Mth.RAD_TO_DEG) - 90,
				(float) -(Mth.atan2(d.y, d.horizontalDistance()) * Mth.RAD_TO_DEG));
	}

	/** @return true once the camera points there */
	public boolean aim(LocalPlayer player, float yaw, float pitch) {
		Angle now = angle(player);
		goal = new Angle(now.yaw() + Mth.wrapDegrees(yaw - now.yaw()), pitch);
		if (!Config.INTERPOLATE.get()) {
			Angle next = motion.step(now, goal, style());
			release();
			apply(player, next);
		}
		return Math.hypot(Mth.wrapDegrees(yaw - now.yaw()), pitch - now.pitch()) < 0.5;
	}

	/** Call every frame. Draws the turn smoothly between two ticks. */
	public void frame(LocalPlayer player, float partialTick) {
		noticePlayer(player);
		if (to != null) {
			apply(player, motion.at(partialTick));
		}
	}

	/** Leaves the camera where it is. */
	public void release() {
		goal = to = null;
		motion.stop();
	}

	private static Angle angle(LocalPlayer player) {
		return new Angle(player.getYRot(), player.getXRot());
	}

	private static CameraMotion.Style style() {
		var speed = Config.AIM_SPEED.get();
		return new CameraMotion.Style(speed.lo(), speed.hi(), Config.INTERPOLATE.get(), Config.VARY.get(),
				Config.HUMANIZE.get() ? Config.HUMANIZE_AMOUNT.get() / 100 : 0);
	}

	private void noticePlayer(LocalPlayer player) {
		if (Math.abs(player.getYRot() - seenYaw) > 0.01 || Math.abs(player.getXRot() - seenPitch) > 0.01) {
			moved = true;
			release();
		}
		seenYaw = player.getYRot();
		seenPitch = player.getXRot();
	}

	private void apply(LocalPlayer player, Angle angle) {
		player.setYRot(angle.yaw());
		player.setXRot(angle.pitch());
		seenYaw = player.getYRot();
		seenPitch = player.getXRot();
	}
}
