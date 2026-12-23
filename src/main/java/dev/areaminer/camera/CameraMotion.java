package dev.areaminer.camera;

import java.util.Random;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Works out the next camera angle, one tick at a time. No game access, so it can be tested. */
public final class CameraMotion {
	/** @param humanize 0 to 1 */
	public record Style(double minSpeed, double maxSpeed, boolean ease, boolean vary, double humanize) {
	}

	public record Angle(float yaw, float pitch) {
		public Vec3 view() {
			return Vec3.directionFromRotation(pitch, yaw);
		}
	}

	/** One axis of a gentle turn: speeds up and slows down gradually, and stays smooth when the target moves in the middle of it. */
	private static final class Glide {
		/** Higher is quicker. At 0.7 a quarter turn takes about nine ticks. */
		private static final double PACE = 0.7;

		private double speed;
		private double change;
		private double goal;

		/** @return how far it got at {@code t} ticks */
		private double at(double t) {
			return goal - (goal + b() * t + c() * t * t) * Math.exp(-PACE * t);
		}

		private double b() {
			return PACE * goal - speed;
		}

		private double c() {
			return (PACE * PACE * goal - change) / 2 - PACE * speed;
		}

		/** Goes on from where the last tick ended. */
		private void next(double newGoal) {
			double b = b();
			double c = c();
			double left = goal + b + c;
			double fade = Math.exp(-PACE);
			speed = fade * (PACE * left - b - 2 * c);
			change = fade * (2 * PACE * (b + 2 * c) - PACE * PACE * left - 2 * c);
			goal = newGoal;
		}

		private void stop() {
			speed = change = goal = 0;
		}
	}

	private final Random random;
	private final Glide glideYaw = new Glide();
	private final Glide glidePitch = new Glide();
	private Angle start;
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
		start = now;
		double yaw = Mth.wrapDegrees(target.yaw - now.yaw);
		double pitch = target.pitch - now.pitch;
		double distance = Math.hypot(yaw, pitch);
		if (lastTarget == null || Math.hypot(Mth.wrapDegrees(target.yaw - lastTarget.yaw), target.pitch - lastTarget.pitch) > 3) {
			begin(distance, style);
		}
		lastTarget = target;
		boolean still = at(1).equals(now);
		if (delay > 0 && still) {
			delay--;
			return now;
		}
		double step = speed(style);
		if (distance <= (style.ease ? 0.01 : step)) {
			stop();
			return new Angle(now.yaw + (float) yaw, target.pitch);
		}
		// Bend the path most at the start and not at all at the end, so it always arrives.
		double bend = Math.toRadians(35 * style.humanize * curve * Math.min(1, distance / startDistance));
		double cos = Math.cos(bend);
		double sin = Math.sin(bend);
		double ux = yaw / distance;
		double uy = pitch / distance;
		// Being pulled from this far ahead ends up at exactly the wanted speed.
		double lead = style.ease ? Math.min(distance, 3 * step / Glide.PACE) : step;
		double toYaw = lead * (ux * cos - uy * sin);
		double toPitch = lead * (ux * sin + uy * cos);
		if (style.ease) {
			glideYaw.next(toYaw);
			glidePitch.next(toPitch);
			return at(1);
		}
		return new Angle(now.yaw + (float) toYaw, Mth.clamp(now.pitch + (float) toPitch, -90, 90));
	}

	/** Where a gentle turn is between two ticks, {@code t} from 0 to 1. */
	public Angle at(double t) {
		return new Angle(start.yaw + (float) glideYaw.at(t), Mth.clamp(start.pitch + (float) glidePitch.at(t), -90, 90));
	}

	public void stop() {
		glideYaw.stop();
		glidePitch.stop();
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
