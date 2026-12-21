package dev.areaminer.mining;

import dev.areaminer.config.Config.Plane;
import dev.areaminer.config.Config.Priority;
import dev.areaminer.config.Config.ToolMode;
import dev.areaminer.world.Area;
import dev.areaminer.world.Cell;
import dev.areaminer.world.Grid;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Picks the next block to hit from where the player stands. */
public record TargetSelector(Grid grid, Area area, double reach, ToolMode mode, Plane plane, Priority priority) {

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
			// Hit from the side, a 3x3 around a block at feet level takes the floor with it. From above it does not.
			boolean low = mode == ToolMode.AREA_3X3 && cursor.getY() == feet.getY() && facing != Direction.DOWN;
			for (Direction from : low ? List.of(facing, Direction.DOWN) : List.of(facing)) {
				Target target = look(eye, cursor.immutable(), from);
				if (target == null || !safe(eye, feet, target)) {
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

	/** Everything the hit is expected to break. */
	public List<BlockPos> breaks(Vec3 eye, Target target) {
		if (mode == ToolMode.SINGLE) {
			return List.of(target.pos());
		}
		Direction normal = plane == Plane.FACE ? target.face() : Direction.getApproximateNearest(target.point().subtract(eye));
		return MiningPattern.plane(target.pos(), normal.getAxis());
	}

	/** Rejects hits that would let fluid in or remove the only ground under the player. */
	public boolean safe(Vec3 eye, BlockPos feet, Target target) {
		for (BlockPos broken : breaks(eye, target)) {
			if (grid.at(broken).passable()) {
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

	private double score(Vec3 eye, BlockPos feet, Direction facing, Target target, List<BlockPos> front) {
		int wanted = 0;
		int spill = 0;
		for (BlockPos broken : breaks(eye, target)) {
			if (!area.contains(broken)) {
				spill += grid.at(broken).passable() ? 0 : 1;
			} else if (grid.at(broken) == Cell.MINE) {
				wanted++;
			}
		}
		int row = front.indexOf(target.pos());
		// One by one goes top row first. A 3x3 tool wants the middle block (index 4) of the pattern.
		double order = row < 0 ? 100 : mode == ToolMode.SINGLE ? row * 0.5 : front.get(4).distManhattan(target.pos()) * 2;
		double score = order + spill * 8 - wanted * 3;
		return score + switch (priority) {
			case NEAREST -> eye.distanceTo(target.point());
			case TOP_DOWN -> (feet.getY() - target.pos().getY()) * 5;
			case LEAST_TURN -> {
				Vec3 look = Vec3.atLowerCornerOf(facing.getUnitVec3i());
				yield 10 * (1 - target.point().subtract(eye).normalize().dot(look));
			}
		};
	}
}
