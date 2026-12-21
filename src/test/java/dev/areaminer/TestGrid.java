package dev.areaminer;

import dev.areaminer.world.Cell;
import dev.areaminer.world.Grid;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;

/** A world made of one filler block with boxes cut into it. */
final class TestGrid implements Grid {
	private final Map<BlockPos, Cell> cells = new HashMap<>();
	private final Cell filler;

	TestGrid(Cell filler) {
		this.filler = filler;
	}

	TestGrid fill(int x1, int y1, int z1, int x2, int y2, int z2, Cell cell) {
		BlockPos.betweenClosed(x1, y1, z1, x2, y2, z2).forEach(p -> cells.put(p.immutable(), cell));
		return this;
	}

	TestGrid set(int x, int y, int z, Cell cell) {
		return fill(x, y, z, x, y, z, cell);
	}

	@Override
	public Cell at(BlockPos pos) {
		return cells.getOrDefault(pos, filler);
	}
}
