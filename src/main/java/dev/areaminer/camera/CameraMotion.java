package dev.areaminer.camera;

import java.util.Random;
import net.minecraft.util.Mth;

/** Works out the next camera angle, one tick at a time. No game access, so it can be tested. */
public final class CameraMotion {
	/** @param humanize 0 to 1 */
	public record Style(double minSpeed, double maxSpeed, boolean ease, boolean vary, double humanize) {
	}

	public record Angle(float yaw, float pitch) {
	}

	private final Random random;
	private Angle lastTarget;
	private double startDistance;
	private double speed;
	private double speedGoal;
	private double curve;
	private int delay;

	public CameraMotion(Random random) {
		this.random = random;
	}

	/** Moves from {@code now} towards {@code target}, never by more than {@code maxSpeed} degrees. */
	public Angle step(Angle now, Angle target, Style style) {
		double yaw = Mth.wrapDegrees(target.yaw - now.yaw);
		double pitch = target.pitch - now.pitch;
		double distance = Math.hypot(yaw, pitch);
		if (lastTarget == null || Math.hypot(Mth.wrapDegrees(target.yaw - lastTarget.yaw), target.pitch - lastTarget.pitch) > 3) {
			begin(distance, style);
		}
		lastTarget = target;
		if (delay > 0) {
			delay--;
			return now;
		}
		double step = speed(style);
		if (style.ease) {
			step = Math.min(step, Math.max(style.minSpeed, distance * 0.6));
		}
		if (distance <= step) {
			return new Angle(now.yaw + (float) yaw, target.pitch);
		}
		// Bend the path most at the start and not at all at the end, so it always arrives.
		double bend = Math.toRadians(35 * style.humanize * curve * Math.min(1, distance / startDistance));
		double cos = Math.cos(bend);
		double sin = Math.sin(bend);
		double ux = yaw / distance;
		double uy = pitch / distance;
		return new Angle(now.yaw + (float) (step * (ux * cos - uy * sin)),
				Mth.clamp(now.pitch + (float) (step * (ux * sin + uy * cos)), -90, 90));
	}

	private void begin(double distance, Style style) {
		startDistance = Math.max(distance, 1);
		speed = pick(style);
		speedGoal = pick(style);
		curve = random.nextDouble() * 2 - 1;
		delay = distance > 5 ? (int) Math.round(random.nextDouble() * 4 * style.humanize) : 0;
	}

	private double speed(Style style) {
		if (style.vary) {
			speed += (speedGoal - speed) * 0.25;
			if (Math.abs(speedGoal - speed) < 0.1 * (style.maxSpeed - style.minSpeed)) {
				speedGoal = pick(style);
			}
		}
		// The range can change in the GUI in the middle of a turn.
		return Mth.clamp(speed, style.minSpeed, style.maxSpeed);
	}

	private double pick(Style style) {
		return style.minSpeed + random.nextDouble() * (style.maxSpeed - style.minSpeed);
	}
}
