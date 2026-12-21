package dev.areaminer.nav;

import dev.areaminer.action.Keys;
import dev.areaminer.action.Placer;
import dev.areaminer.camera.CameraController;
import dev.areaminer.config.Config;
import dev.areaminer.nav.PathSearch.Step;
import dev.areaminer.world.Grid;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Follows a path with the normal movement keys and re-checks every step before taking it. */
public final class Walker {
	public enum Result { WALKING, ARRIVED, BLOCKED }

	private static final int STUCK_TICKS = 40;
	/** How far the current speed carries during a one-block fall, as a number of ticks at that speed. */
	private static final int SLIDE_TICKS = 6;

	private final CameraController camera;
	private final Placer placer;
	private List<Step> path = List.of();
	private int index;
	private double closest;
	private int stuck;
	/** True from the edge of a drop until the player has landed. */
	private boolean dropping;

	public Walker(CameraController camera, Placer placer) {
		this.camera = camera;
		this.placer = placer;
	}

	public void start(List<Step> path) {
		this.path = path;
		index = 0;
		resetProgress();
	}

	public void cancel() {
		path = List.of();
		index = 0;
	}

	public boolean active() {
		return index < path.size();
	}

	/** Remaining steps, for drawing. */
	public List<Step> remaining() {
		return path.subList(Math.min(index, path.size()), path.size());
	}

	/** The step being taken, or the last one when it failed. */
	public BlockPos next() {
		return path.get(index).pos();
	}

	public Result tick(Minecraft mc, Grid grid, int toolSlot) {
		LocalPlayer player = mc.player;
		Step step = path.get(index);
		BlockPos pos = step.pos();
		BlockPos feet = feet(player);
		if (step.place() != null && !grid.at(step.place()).floor()) {
			resetProgress();
			return placer.tick(mc, grid, step.place(), toolSlot, true) == Placer.Result.FAILED ? Result.BLOCKED : Result.WALKING;
		}
		if (!grid.at(pos).passable() || !grid.at(pos.above()).passable() || !grid.at(pos.below()).floor()) {
			return Result.BLOCKED;
		}
		Vec3 delta = Vec3.atBottomCenterOf(pos).subtract(player.position());
		double distance = delta.horizontalDistance();
		if (distance < 0.3 && feet.getY() == pos.getY() && player.onGround()) {
			index++;
			resetProgress();
			return active() ? Result.WALKING : Result.ARRIVED;
		}
		if (distance + Math.abs(delta.y) < closest - 0.05) {
			closest = distance + Math.abs(delta.y);
			stuck = 0;
		} else if (++stuck > STUCK_TICKS) {
			return Result.BLOCKED;
		}
		dropping = feet.getY() > pos.getY() || dropping && !player.onGround();
		float yaw = (float) (Mth.atan2(delta.z, delta.x) * Mth.RAD_TO_DEG) - 90;
		boolean facing = Math.abs(Mth.wrapDegrees(yaw - player.getYRot())) < 25;
		if (dropping && distance < 0.8 && (facing || !player.onGround())) {
			land(mc, player, delta);
			return Result.WALKING;
		}
		if (distance > 0.05) {
			camera.aim(player, yaw, 20);
		}
		if (facing) {
			Keys.hold(mc.options.keyUp);
			if (pos.getY() > feet.getY() && distance < 1.4) {
				Keys.hold(mc.options.keyJump);
			}
		} else {
			stuck = Math.max(0, stuck - 1); // still turning
		}
		if (Config.SNEAK.get() && pos.getY() == feet.getY() && nearLedge(grid, feet)) {
			Keys.hold(mc.options.keyShift);
		}
		return Result.WALKING;
	}

	/** Air hardly slows the player, so take the edge slowly and brake, or they fly past the landing block. Keeps the view still. */
	private static void land(Minecraft mc, LocalPlayer player, Vec3 delta) {
		Vec3 ahead = Vec3.directionFromRotation(0, player.getYRot());
		double left = delta.dot(ahead);
		double speed = player.getDeltaMovement().dot(ahead);
		if (player.onGround()) {
			if (speed < 0.05) {
				Keys.hold(mc.options.keyUp);
			}
		} else if (speed * SLIDE_TICKS > left) {
			Keys.hold(mc.options.keyDown);
		} else if (left > 0.1) {
			Keys.hold(mc.options.keyUp);
		}
	}

	/** The block the player's feet are in, tolerant of blocks that are slightly lower than a full cube. */
	public static BlockPos feet(LocalPlayer player) {
		return BlockPos.containing(player.getX(), player.getY() + 0.2, player.getZ());
	}

	private static boolean nearLedge(Grid grid, BlockPos feet) {
		for (Direction side : Direction.Plane.HORIZONTAL) {
			BlockPos next = feet.relative(side);
			if (!grid.at(next).floor() && !grid.at(next.below()).floor() && !grid.at(next.below(2)).floor()) {
				return true;
			}
		}
		return false;
	}

	private void resetProgress() {
		closest = Double.MAX_VALUE;
		stuck = 0;
		dropping = false;
	}
}
