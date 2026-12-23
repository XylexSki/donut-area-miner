package dev.areaminer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.areaminer.camera.CameraMotion;
import dev.areaminer.camera.CameraMotion.Angle;
import dev.areaminer.camera.CameraMotion.Style;
import java.util.Random;
import net.minecraft.util.Mth;
import org.junit.jupiter.api.Test;

class CameraMotionTest {
	private static double distance(Angle a, Angle b) {
		return Math.hypot(Mth.wrapDegrees(b.yaw() - a.yaw()), b.pitch() - a.pitch());
	}

	/** @return ticks needed; fails when a step is too fast or the target is never reached */
	private static int turn(Style style, Angle from, Angle to, long seed) {
		CameraMotion motion = new CameraMotion(new Random(seed));
		Angle now = from;
		for (int tick = 1; tick <= 400; tick++) {
			Angle next = motion.step(now, to, style);
			assertTrue(distance(now, next) <= style.maxSpeed() + 0.01, "too fast: " + distance(now, next));
			now = next;
			if (distance(now, to) < 0.001) {
				return tick;
			}
		}
		throw new AssertionError("never arrived with " + style);
	}

	@Test
	void everyStyleArrivesWithinTheSpeedLimit() {
		for (long seed = 0; seed < 200; seed++) {
			for (double humanize : new double[] {0, 0.4, 1}) {
				turn(new Style(1.7, 27.77, true, true, humanize), new Angle(0, 0), new Angle(170, -60), seed);
				turn(new Style(1, 90, false, false, humanize), new Angle(10, 80), new Angle(-100, -80), seed);
				turn(new Style(1, 1, true, true, humanize), new Angle(0, 0), new Angle(90, 20), seed);
			}
		}
	}

	@Test
	void equalEndpointsGiveAFixedSpeed() {
		assertEquals(9, turn(new Style(10, 10, false, true, 0), new Angle(0, 0), new Angle(90, 0), 1));
	}

	/** No flicks: the speed changes little by little, also between two ticks and when the target moves in the middle of a turn. */
	@Test
	void gentleTurnsHaveNoJerk() {
		Style style = new Style(27, 27, true, false, 0);
		CameraMotion motion = new CameraMotion(new Random(1));
		Angle now = new Angle(0, 0);
		double lastYaw = 0;
		double lastPitch = 0;
		double frame = 0.05;
		for (int tick = 0; tick < 80; tick++) {
			Angle to = tick < 6 ? new Angle(90, 10) : tick < 40 ? new Angle(60, -5) : new Angle(150, 0);
			Angle next = motion.step(now, to, style);
			Angle from = now;
			for (double t = frame; t < 1 + frame / 2; t += frame) {
				Angle at = motion.at(t);
				double yaw = (at.yaw() - from.yaw()) / frame;
				double pitch = (at.pitch() - from.pitch()) / frame;
				double jump = Math.hypot(yaw - lastYaw, pitch - lastPitch);
				assertTrue(jump < 0.6, "speed jumped by " + jump + " in tick " + tick);
				lastYaw = yaw;
				lastPitch = pitch;
				from = at;
			}
			assertEquals(0, distance(motion.at(1), next), 0.02, "the last frame is where the tick ends");
			now = next;
		}
		assertEquals(0, distance(now, new Angle(150, 0)), 0.001);
	}

	@Test
	void turnsTheShortWayAround() {
		assertEquals(2, turn(new Style(10, 10, false, false, 0), new Angle(175, 0), new Angle(-170, 0), 1));
	}
}
