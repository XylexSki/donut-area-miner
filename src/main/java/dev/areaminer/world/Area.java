package dev.areaminer.world;

import java.util.Locale;
import net.minecraft.core.BlockPos;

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
		return new Area(BlockPos.max(min, pos.offset(-range, -range, -range)), BlockPos.min(max, pos.offset(range, range, range)));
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
