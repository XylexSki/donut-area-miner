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
	private static final int LOOK_AHEAD = 6;
	/** Blocks to either side. The player must stay in the column of the lane. */
	private static final double SWAY = 0.15;
	/** So close to the end the view is already on what comes next, and the player steps sideways or back instead of turning around. */
	private static final double SIDESTEP = 2;
	/** Blocks straight ahead from which on it is worth running. */
	private static final double RUN = 4;
	/** How hard to steer back to the middle. Tuned together with SWAY to stay within 0.35 blocks. */
	private static final double PULL = 3;
	/** How far the current speed carries during a one-block fall, as a number of ticks at that speed. */
	private static final int SLIDE_TICKS = 6;

	private final CameraController camera;
	private final Placer placer;
	private List<Step> path = List.of();
	private Vec3 look;
	private int ticks;
	/** Where the view rests while walking. */
	private boolean resting;
	private float restYaw;
	private float restPitch;
	private int index;
	private double closest;
	private int stuck;
	/** True from the edge of a drop until the player has landed. */
	private boolean dropping;

	public Walker(CameraController camera, Placer placer) {
		this.camera = camera;
		this.placer = placer;
	}

	/** @param look what to face at the end of the path, or null */
	public void start(List<Step> path, Vec3 look) {
		this.path = path;
		this.look = look;
		resting = false;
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
		BlockPos feet = feet(player);
		ticks++;
		if (player.onGround() && !dropping) {
			skipAhead(grid, player.position(), feet.getY());
		}
		Step step = path.get(index);
		BlockPos pos = step.pos();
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
		boolean ledge = nearLedge(grid, feet);
		if (dropping || ledge || pos.getY() != feet.getY()) {
			careful(mc, player, feet, pos, delta);
		} else {
			stroll(mc, player, grid, delta);
		}
		if (Config.SNEAK.get() && pos.getY() == feet.getY() && ledge) {
			Keys.hold(mc.options.keyShift);
		}
		return Result.WALKING;
	}

	/** Goes for the furthest step that can be walked to in a straight line, so corners are cut like a player would. */
	private void skipAhead(Grid grid, Vec3 from, int y) {
		int furthest = index;
		for (int i = index; i < path.size() && i <= index + LOOK_AHEAD; i++) {
			Step step = path.get(i);
			if (step.pos().getY() != y || step.place() != null) {
				break;
			}
			if (i > index && straight(grid, from, Vec3.atBottomCenterOf(step.pos()))) {
				furthest = i;
			}
		}
		if (furthest > index) {
			index = furthest;
			resetProgress();
		}
	}

	/** True when a player walking that line touches nothing, keeps ground under both feet and stays away from harm. */
	private static boolean straight(Grid grid, Vec3 from, Vec3 to) {
		int samples = Mth.ceil(from.distanceTo(to) / 0.4);
		for (int s = 0; s <= samples; s++) {
			Vec3 at = from.lerp(to, (double) s / Math.max(1, samples));
			for (int corner = 0; corner < 4; corner++) {
				BlockPos cell = BlockPos.containing(at.x + ((corner & 1) == 0 ? -0.29 : 0.29), to.y + 0.2, at.z + ((corner & 2) == 0 ? -0.29 : 0.29));
				if (!grid.at(cell).passable() || !grid.at(cell.above()).passable() || !grid.at(cell.below()).floor()
						|| PathSearch.dangerous(grid, cell, Config.HAZARD.asInt())) {
					return false;
				}
			}
		}
		return true;
	}

	/** Open ground: weaves a little, looks further ahead than it walks and steers with the side keys. For looks only. */
	private void stroll(Minecraft mc, LocalPlayer player, Grid grid, Vec3 delta) {
		Vec3 side = new Vec3(-delta.z, 0, delta.x).normalize().scale(SWAY * Math.sin(ticks * 0.07));
		Vec3 here = player.position();
		Vec3 way = inLine(delta, delta.add(side));
		if (!straight(grid, here, here.add(way)) || !straight(grid, here.add(way), here.add(delta))) {
			way = delta;
		}
		float heading = yaw(way);
		boolean arriving = look != null && path.size() - index <= 2;
		Vec3 view = (arriving ? look : Vec3.atBottomCenterOf(path.get(Math.min(index + 2, path.size() - 1)).pos())).subtract(player.getEyePosition());
		// A spot right at the feet gives no direction, and one far to the side would mean walking blind.
		float gaze = view.horizontalDistance() < 1 ? player.getYRot() : yaw(view);
		if (Math.abs(Mth.wrapDegrees(gaze - heading)) > 60 && !sidestep(delta)) {
			gaze = heading;
		}
		float drift = 3 * Mth.sin(ticks * 0.05F);
		float nod = 1.5F * Mth.sin(ticks * 0.083F);
		if (!resting) {
			resting = true;
			restYaw = camera.resting(player).yaw() - drift;
			restPitch = camera.resting(player).pitch() - nod;
		}
		// Leave the view where it is until the way or the next block is clearly somewhere else.
		if (Math.abs(Mth.wrapDegrees(gaze - restYaw)) > (arriving ? 25 : 12)) {
			restYaw = gaze;
		}
		float pitch = arriving ? (float) -(Mth.atan2(view.y, view.horizontalDistance()) * Mth.RAD_TO_DEG) : level(restPitch);
		if (Math.abs(pitch - restPitch) > (arriving ? 12 : 0)) {
			restPitch = pitch;
		}
		camera.aim(player, restYaw + drift, restPitch + nod);
		float turn = Math.abs(press(mc, player, heading, sidestep(delta)));
		if (turn >= 112.5) {
			stuck = Math.max(0, stuck - 1); // still turning
		} else if (turn < 22.5 && delta.horizontalDistance() > RUN) {
			Keys.hold(mc.options.keySprint);
		}
	}

	/** Walks to a spot straight ahead on open floor and leaves the view alone, for walking while mining. */
	public void follow(Minecraft mc, Grid grid, BlockPos pos) {
		Vec3 here = mc.player.position();
		Vec3 delta = Vec3.atBottomCenterOf(pos).subtract(here);
		double distance = delta.horizontalDistance();
		if (Math.abs(delta.y) < 0.1 && distance > 0.25 && straight(grid, here, here.add(delta.scale(Math.min(1, 1 / distance))))) {
			press(mc, mc.player, yaw(inLine(delta, delta)), false);
		}
	}

	/** Almost in line, as in a lane: steer back to the middle at once. Otherwise the drift of many short walks adds up. */
	private static Vec3 inLine(Vec3 delta, Vec3 way) {
		if (Math.min(Math.abs(delta.x), Math.abs(delta.z)) >= 1 || Math.max(Math.abs(delta.x), Math.abs(delta.z)) <= 0.5) {
			return way;
		}
		return Math.abs(delta.x) > Math.abs(delta.z) ? new Vec3(Math.signum(delta.x) / PULL, 0, way.z) : new Vec3(way.x, 0, Math.signum(delta.z) / PULL);
	}

	/**
	 * Presses the movement keys that lead towards {@code heading}.
	 * @param back also walk backwards, otherwise wait for the view to turn
	 * @return how far the view is off
	 */
	private static float press(Minecraft mc, LocalPlayer player, float heading, boolean back) {
		float turn = Mth.wrapDegrees(heading - player.getYRot());
		if (Math.abs(turn) < 67.5) {
			Keys.hold(mc.options.keyUp);
		} else if (back && Math.abs(turn) > 112.5) {
			Keys.hold(mc.options.keyDown);
		}
		if (Math.abs(turn) > 22.5 && Math.abs(turn) < (back ? 157.5 : 112.5)) {
			Keys.hold(turn > 0 ? mc.options.keyRight : mc.options.keyLeft);
		}
		return turn;
	}

	/** Edges, climbs and drops: turn to the next block and take it straight. */
	private void careful(Minecraft mc, LocalPlayer player, BlockPos feet, BlockPos pos, Vec3 delta) {
		resting = false;
		double distance = delta.horizontalDistance();
		float heading = yaw(delta);
		boolean facing = Math.abs(Mth.wrapDegrees(heading - player.getYRot())) < 25;
		if (dropping && distance < 0.8 && (facing || !player.onGround())) {
			land(mc, player, delta);
			return;
		}
		boolean sidestep = sidestep(delta);
		if (sidestep) {
			camera.aimAt(player, look);
		} else if (distance > 0.05) {
			// On the way down to the next layer the blocks before and after it are both low, so do not look up in between.
			camera.aim(player, heading, look == null && index == path.size() - 1 ? camera.resting(player).pitch() : level(player.getXRot()));
		}
		if (pos.getY() == feet.getY()) {
			facing = Math.abs(press(mc, player, heading, sidestep)) < 112.5;
		} else if (facing) {
			Keys.hold(mc.options.keyUp);
			if (pos.getY() > feet.getY() && distance < 1.4) {
				Keys.hold(mc.options.keyJump);
			}
		}
		if (!facing) {
			stuck = Math.max(0, stuck - 1); // still turning
		}
	}

	private boolean sidestep(Vec3 delta) {
		return look != null && index == path.size() - 1 && delta.y == 0 && delta.horizontalDistance() < SIDESTEP;
	}

	/** Keeps the height the player already looks at when it is a normal one, so the view does not dip between two blocks. */
	private static float level(float pitch) {
		return Mth.clamp(pitch, -8, 12);
	}

	private static float yaw(Vec3 way) {
		return (float) (Mth.atan2(way.z, way.x) * Mth.RAD_TO_DEG) - 90;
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
