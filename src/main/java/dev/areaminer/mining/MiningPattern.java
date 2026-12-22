package dev.areaminer.mining;

import dev.areaminer.config.Config.Plane;
import dev.areaminer.world.Cell;
import dev.areaminer.world.Grid;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

/** The 3x3 shape. */
public final class MiningPattern {
	private MiningPattern() {
	}

	/** The direction the 3x3 of such a tool faces when {@code face} is hit while looking along {@code look}. */
	public static Direction.Axis axis(Plane plane, Vec3 look, Direction face) {
		return switch (plane) {
			case FACE -> face.getAxis();
			case LOOK -> Direction.getApproximateNearest(look).getAxis();
			case FACING -> Math.abs(look.x) > Math.abs(look.z) ? Direction.Axis.X : Direction.Axis.Z;
			case AUTO -> throw new IllegalArgumentException("Auto stands for the other three");
		};
	}

	/** Nine positions in the plane at right angles to {@code normal}, top row first. */
	public static List<BlockPos> plane(BlockPos center, Direction.Axis normal) {
		List<BlockPos> out = new ArrayList<>(9);
		for (int a = 1; a >= -1; a--) {
			for (int b = -1; b <= 1; b++) {
				out.add(switch (normal) {
					case X -> center.offset(0, a, b);
					case Y -> center.offset(b, 0, a);
					case Z -> center.offset(b, a, 0);
				});
			}
		}
		return out;
	}

	/**
	 * The first 3x3 in front of the player that still holds a block to mine, or an empty list.
	 * Sideways it covers feet level and the two blocks above, so the floor stays intact.
	 */
	public static List<BlockPos> forward(Grid grid, BlockPos feet, Direction facing, int depth) {
		BlockPos start = facing == Direction.DOWN ? feet : feet.above();
		for (int d = 1; d <= depth; d++) {
			List<BlockPos> plane = plane(start.relative(facing, d), facing.getAxis());
			if (plane.stream().anyMatch(p -> grid.at(p) == Cell.MINE)) {
				return plane;
			}
		}
		return List.of();
	}
}
