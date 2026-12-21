package dev.areaminer.world;

import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/** Inclusive block box. */
public record Area(BlockPos min, BlockPos max) {
	/** The box between two opposite corners, in any order. */
	public static Area between(BlockPos a, BlockPos b) {
		return new Area(BlockPos.min(a, b), BlockPos.max(a, b));
	}

	public Area inflate(int by) {
		return new Area(min.offset(-by, -by, -by), max.offset(by, by, by));
	}

	/** The part of this box within {@code range} blocks of {@code pos}. */
	public Area near(BlockPos pos, int range) {
		return clip(new Area(pos, pos).inflate(range));
	}

	/** The part inside both boxes. Holds no blocks when they do not touch. */
	public Area clip(Area other) {
		return new Area(BlockPos.max(min, other.min), BlockPos.min(max, other.max));
	}

	public int size(Direction.Axis axis) {
		return max.get(axis) - min.get(axis) + 1;
	}

	public boolean contains(BlockPos p) {
		return p.getX() >= min.getX() && p.getX() <= max.getX()
				&& p.getY() >= min.getY() && p.getY() <= max.getY()
				&& p.getZ() >= min.getZ() && p.getZ() <= max.getZ();
	}

	public long blocks() {
		return (max.getX() - min.getX() + 1L) * (max.getY() - min.getY() + 1L) * (max.getZ() - min.getZ() + 1L);
	}

	@Override
	public String toString() {
		return String.format(Locale.ROOT, "%d x %d x %d (%,d %s)", max.getX() - min.getX() + 1, max.getY() - min.getY() + 1,
				max.getZ() - min.getZ() + 1, blocks(), blocks() == 1 ? "block" : "blocks");
	}
}
