package dev.areaminer.mining;

import dev.areaminer.config.Config.Plane;
import dev.areaminer.config.Config.Priority;
import dev.areaminer.config.Config.ToolMode;
import dev.areaminer.world.Area;
import dev.areaminer.world.Cell;
import dev.areaminer.world.Grid;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Direction.Axis;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Picks the next block to hit from where the player stands. A hit that might break anything outside {@code area} is never picked.
 * @param planes the ways the tool may line up its 3x3. While there are several, a hit has to be fine for all of them.
 */
public record TargetSelector(Grid grid, Area area, double reach, ToolMode mode, Set<Plane> planes, Priority priority) {
	/**
	 * A hit that may tell what kind of tool this is.
	 * @param clues per direction of the 3x3, the blocks that go only if the tool lines up that way
	 */
	public record Hit(Target target, Vec3 look, Set<BlockPos> breaks, Map<Axis, List<BlockPos>> clues) {
	}

	/**
	 * @param within the part of the area to pick from
	 * @return the best safe, visible block in reach, or null
	 */
	public Target select(Vec3 eye, BlockPos feet, Direction facing, Area within) {
		List<BlockPos> front = MiningPattern.forward(grid, feet, facing, Mth.ceil(reach));
		Target best = null;
		double bestScore = Double.MAX_VALUE;
		int r = Mth.ceil(reach);
		for (BlockPos cursor : BlockPos.betweenClosed(BlockPos.containing(eye).offset(-r, -r, -r), BlockPos.containing(eye).offset(r, r, r))) {
			if (!within.contains(cursor) || grid.at(cursor) != Cell.MINE) {
				continue;
			}
			// Hit from the side, a 3x3 around a block at feet level takes the floor with it. From above some tools do not.
			boolean low = mode == ToolMode.AREA_3X3 && cursor.getY() == feet.getY() && facing != Direction.DOWN;
			for (Direction from : low ? List.of(facing, Direction.DOWN) : List.of(facing)) {
				Target target = look(eye, cursor.immutable(), from);
				if (target == null || !safe(target.point().subtract(eye), feet, target)) {
					continue;
				}
				double score = score(eye, feet, facing, target, front);
				if (score < bestScore) {
					best = target;
					bestScore = score;
				}
			}
		}
		return best;
	}

	/**
	 * Finds the empty place where a block would have to be so that breaking it clears the most, or null.
	 * @param blocked places that did not work
	 */
	public Target patch(Vec3 eye, BlockPos feet, Area within, Predicate<BlockPos> blocked) {
		Target best = null;
		long most = 0;
		for (Direction to : Direction.Plane.HORIZONTAL) {
			for (int up = 0; mode == ToolMode.AREA_3X3 && up < 3; up++) {
				// Two blocks away the view is level enough for every kind of tool.
				BlockPos pos = feet.relative(to, 2).above(up);
				Target target = new Target(pos, to.getOpposite(), Vec3.atCenterOf(pos).relative(to, -0.5));
				boolean holds = up < 2 && grid.at(pos.below()).floor() || grid.at(pos.relative(to)).floor();
				if (grid.at(pos) != Cell.OPEN || !holds || blocked.test(pos) || !grid.sees(eye, target.point(), target.face(), pos)) {
					continue;
				}
				long count = MiningPattern.plane(pos, to.getAxis()).stream().filter(p -> within.contains(p) && grid.at(p) == Cell.MINE).count();
				if (count > most && safe(target.point().subtract(eye), feet, target)) {
					best = target;
					most = count;
				}
			}
		}
		return best;
	}

	/** Finds a face of {@code pos} the player can see and reach, preferring the one straight ahead. */
	public Target look(Vec3 eye, BlockPos pos, Direction facing) {
		Target best = null;
		double bestRank = Double.MAX_VALUE;
		for (Direction face : Direction.values()) {
			Cell next = grid.at(pos.relative(face));
			if (next != Cell.OPEN && !next.fluid()) {
				continue;
			}
			for (Vec3 point : aimPoints(pos, face)) {
				double distance = eye.distanceTo(point);
				boolean towardsEye = eye.subtract(point).dot(Vec3.atLowerCornerOf(face.getUnitVec3i())) > 0.05;
				double rank = face == facing.getOpposite() ? 0 : distance;
				if (distance <= reach && towardsEye && rank < bestRank && grid.sees(eye, point, face, pos)) {
					best = new Target(pos, face, point);
					bestRank = rank;
					break;
				}
			}
		}
		return best;
	}

	/** The middle of the face first, then points towards its edges for blocks that are partly covered. */
	public static List<Vec3> aimPoints(BlockPos pos, Direction face) {
		Vec3 middle = Vec3.atCenterOf(pos).relative(face, 0.5);
		List<Vec3> out = new ArrayList<>(List.of(middle));
		for (Direction side : Direction.values()) {
			if (side.getAxis() != face.getAxis()) {
				out.add(middle.relative(side, 0.3));
			}
		}
		return out;
	}

	/** The directions the 3x3 may face when {@code face} is hit while looking along {@code look}. */
	private Set<Axis> axes(Vec3 look, Direction face) {
		Set<Axis> out = EnumSet.noneOf(Axis.class);
		planes.forEach(plane -> out.add(MiningPattern.axis(plane, look, face)));
		return out;
	}

	/** Everything the hit may break. */
	public Set<BlockPos> breaks(Vec3 look, Target target) {
		if (mode == ToolMode.SINGLE) {
			return Set.of(target.pos());
		}
		Set<BlockPos> out = new LinkedHashSet<>();
		axes(look, target.face()).forEach(axis -> out.addAll(MiningPattern.plane(target.pos(), axis)));
		return out;
	}

	public Hit hit(Vec3 look, Target target) {
		Map<Axis, List<BlockPos>> clues = new EnumMap<>(Axis.class);
		Set<Axis> axes = mode == ToolMode.SINGLE ? Set.of() : axes(look, target.face());
		for (Axis axis : axes) {
			List<BlockPos> only = new ArrayList<>(MiningPattern.plane(target.pos(), axis));
			axes.stream().filter(other -> other != axis).forEach(other -> only.removeAll(MiningPattern.plane(target.pos(), other)));
			only.removeIf(pos -> grid.at(pos) != Cell.MINE);
			if (axes.size() > 1 && !only.isEmpty()) {
				clues.put(axis, only);
			}
		}
		return new Hit(target, look, breaks(look, target), clues);
	}

	/**
	 * Drops the kinds of tool that would not have broken what is gone since {@code hit}.
	 * @return true when that told something
	 */
	public static boolean learn(Grid world, Set<Plane> planes, Hit hit) {
		for (Map.Entry<Axis, List<BlockPos>> clue : hit.clues.entrySet()) {
			if (clue.getValue().stream().noneMatch(pos -> world.at(pos) == Cell.MINE)) {
				planes.removeIf(plane -> MiningPattern.axis(plane, hit.look, hit.target.face()) != clue.getKey());
				return true;
			}
		}
		return false;
	}

	/** Rejects hits that might break something outside the area, let fluid in or remove the only ground under the player. */
	public boolean safe(Vec3 look, BlockPos feet, Target target) {
		for (BlockPos broken : breaks(look, target)) {
			Cell cell = grid.at(broken);
			// The target itself may be outside: the block placed to open a layer.
			if (cell != Cell.OPEN && !cell.fluid() && !area.contains(broken) && !broken.equals(target.pos())) {
				return false;
			}
			if (cell.passable()) {
				continue;
			}
			for (Direction side : Direction.values()) {
				if (side != Direction.DOWN && grid.at(broken.relative(side)).fluid()) {
					return false;
				}
			}
			if (broken.equals(feet.below()) && !grid.at(broken.below()).floor()) {
				return false;
			}
		}
		return true;
	}

	/** Without the blocks next to it, no 3x3 inside the area reaches a corner any more. */
	private boolean strandsCorner(Set<BlockPos> breaks) {
		for (BlockPos pos : breaks) {
			for (Direction side : Direction.Plane.HORIZONTAL) {
				BlockPos next = pos.relative(side);
				boolean corner = area.contains(next) && !area.contains(next.relative(side)) && (!area.contains(next.relative(side.getClockWise())) || !area.contains(next.relative(side.getCounterClockWise())));
				if (corner && !breaks.contains(next) && grid.at(next) == Cell.MINE) {
					return true;
				}
			}
		}
		return false;
	}

	private double score(Vec3 eye, BlockPos feet, Direction facing, Target target, List<BlockPos> front) {
		Vec3 way = target.point().subtract(eye);
		Set<BlockPos> breaks = breaks(way, target);
		long wanted = breaks.stream().filter(pos -> grid.at(pos) == Cell.MINE).count();
		// Hits that every kind of tool makes the same way come first.
		int doubt = mode == ToolMode.SINGLE ? 0 : axes(way, target.face()).size() - 1;
		int row = front.indexOf(target.pos());
		// One by one goes top row first. A 3x3 tool wants the middle block (index 4) of the pattern.
		double order = row < 0 ? 100 : mode == ToolMode.SINGLE ? row * 0.5 : front.get(4).distManhattan(target.pos()) * 2;
		double score = order + doubt * 20 - wanted * 3 + (mode == ToolMode.AREA_3X3 && strandsCorner(breaks) ? 50 : 0);
		return score + switch (priority) {
			case NEAREST -> eye.distanceTo(target.point());
			case TOP_DOWN -> (feet.getY() - target.pos().getY()) * 5;
			case LEAST_TURN -> {
				Vec3 look = Vec3.atLowerCornerOf(facing.getUnitVec3i());
				yield 10 * (1 - way.normalize().dot(look));
			}
		};
	}
}
