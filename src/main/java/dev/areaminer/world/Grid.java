package dev.areaminer.world;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;

/** A simplified view of the world. Tests use a map, the game uses {@link WorldGrid}. */
@FunctionalInterface
public interface Grid {
	Cell at(BlockPos pos);

	/**
	 * True when the player can safely aim at {@code point} on a face of {@code target}. Four lines just around the point
	 * must be clear too, because a line that runs along a block corner may hit either side in the game.
	 */
	default boolean sees(Vec3 eye, Vec3 point, Direction face, BlockPos target) {
		for (Direction side : Direction.values()) {
			if (side.getAxis() != face.getAxis() && !clear(eye, point.relative(side, 0.06), target)) {
				return false;
			}
		}
		return true;
	}

	private boolean clear(Vec3 eye, Vec3 point, BlockPos target) {
		// Stretch the line slightly so it ends inside the target block.
		Vec3 end = point.add(point.subtract(eye).normalize().scale(0.05));
		return BlockGetter.<Boolean, Grid>traverseBlocks(eye, end, this, (grid, pos) -> {
			if (pos.equals(target)) {
				return true;
			}
			Cell cell = grid.at(pos);
			return cell == Cell.OPEN || cell.fluid() ? null : false;
		}, grid -> false);
	}
}
