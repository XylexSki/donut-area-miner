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
	private Angle from;
	private Angle to;
	private float seenYaw;
	private float seenPitch;
	private boolean moved;

	/** Call first in every tick. Finishes the last turn. */
	public void beginTick(LocalPlayer player) {
		noticePlayer(player);
		if (to != null) {
			apply(player, to);
			from = to = null;
		}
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
		var speed = Config.AIM_SPEED.get();
		boolean smooth = Config.INTERPOLATE.get();
		var style = new CameraMotion.Style(speed.lo(), speed.hi(), smooth, Config.VARY.get(),
				Config.HUMANIZE.get() ? Config.HUMANIZE_AMOUNT.get() / 100 : 0);
		Angle now = new Angle(player.getYRot(), player.getXRot());
		Angle next = motion.step(now, new Angle(yaw, pitch), style);
		if (smooth) {
			from = now;
			to = next;
		} else {
			apply(player, next);
		}
		return Math.hypot(Mth.wrapDegrees(yaw - now.yaw()), pitch - now.pitch()) < 0.5;
	}

	/** Call every frame. Draws the turn smoothly between two ticks. */
	public void frame(LocalPlayer player, float partialTick) {
		noticePlayer(player);
		if (to != null) {
			apply(player, new Angle(Mth.lerp(partialTick, from.yaw(), to.yaw()), Mth.lerp(partialTick, from.pitch(), to.pitch())));
		}
	}

	public void release() {
		from = to = null;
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
