package dev.areaminer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.areaminer.config.Config.Plane;
import dev.areaminer.config.Config.Priority;
import dev.areaminer.config.Config.ToolMode;
import dev.areaminer.mining.TargetSelector;
import dev.areaminer.nav.PathSearch;
import dev.areaminer.nav.PathSearch.Rules;
import dev.areaminer.nav.PathSearch.State;
import dev.areaminer.nav.PathSearch.Step;
import dev.areaminer.world.Area;
import dev.areaminer.world.Cell;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

class PathSearchTest {
	private static final BlockPos START = BlockPos.ZERO;
	private static final Area AREA = Area.between(new BlockPos(-12, -3, -12), new BlockPos(12, 3, 12));

	/** A straight 1x2 corridor along +x in rock we do not mine, with one target at the far end. */
	private static TestGrid corridor() {
		return new TestGrid(Cell.SOLID).fill(0, 0, 0, 10, 1, 0, Cell.OPEN).set(11, 1, 0, Cell.MINE);
	}

	private static PathSearch search(TestGrid grid, int maxDrop, boolean canPlace, Predicate<BlockPos> blocked) {
		return search(grid, AREA, START, maxDrop, canPlace, blocked);
	}

	private static PathSearch search(TestGrid grid, Area area, BlockPos start, int maxDrop, boolean canPlace, Predicate<BlockPos> blocked) {
		TargetSelector selector = new TargetSelector(grid, area, 4.4, ToolMode.SINGLE, java.util.EnumSet.of(Plane.FACE), Priority.NEAREST);
		return new PathSearch(selector, area, start, new Rules(maxDrop, 1, canPlace, 1.62, blocked));
	}

	private static State run(PathSearch search) {
		return search.advance(Long.MAX_VALUE);
	}

	private static State run(TestGrid grid) {
		return run(search(grid, 1, false, p -> false));
	}

	@Test
	void walksUntilTheTargetIsInReach() {
		PathSearch search = search(corridor(), 1, false, p -> false);
		assertEquals(State.FOUND, run(search));
		assertEquals(new BlockPos(11, 1, 0), search.target().pos());
		List<Step> path = search.path();
		assertEquals(new BlockPos(1, 0, 0), path.getFirst().pos());
		int end = path.getLast().pos().getX();
		assertTrue(end >= 6 && end <= 8, "stops within reach, was " + end);
	}

	@Test
	void sealedOffTargetIsReportedNotChased() {
		TestGrid grid = corridor().fill(4, 0, 0, 4, 1, 0, Cell.SOLID);
		PathSearch search = search(grid, 1, false, p -> false);
		assertEquals(State.NONE, run(search));
		assertEquals(1, search.remaining());
	}

	@Test
	void nothingToMineEndsAtOnce() {
		assertEquals(State.NONE, run(new TestGrid(Cell.OPEN).fill(-12, -1, -12, 12, -1, 12, Cell.SOLID)));
	}

	@Test
	void respectsTheDropLimit() {
		TestGrid ledge = corridor().fill(4, -2, 0, 10, 1, 0, Cell.OPEN).set(11, -1, 0, Cell.MINE).set(11, 1, 0, Cell.SOLID);
		assertEquals(State.NONE, run(search(ledge, 1, false, p -> false)));
		assertEquals(State.FOUND, run(search(ledge, 2, false, p -> false)));
	}

	@Test
	void staysAwayFromLavaAndWater() {
		assertEquals(State.NONE, run(corridor().set(4, -1, 0, Cell.LAVA)), "lava floor");
		assertEquals(State.NONE, run(corridor().set(4, 0, 1, Cell.LAVA)), "lava beside the path");
		assertEquals(State.NONE, run(corridor().set(4, -1, 0, Cell.HAZARD)), "magma floor");
		assertEquals(State.NONE, run(corridor().set(4, 0, 0, Cell.WATER)), "water");
	}

	@Test
	void takesTheLongWayAroundLava() {
		TestGrid grid = new TestGrid(Cell.SOLID).fill(0, 0, 0, 10, 1, 8, Cell.OPEN).set(5, 0, 0, Cell.LAVA).set(11, 1, 0, Cell.MINE);
		PathSearch search = search(grid, 1, false, p -> false);
		assertEquals(State.FOUND, run(search));
		assertTrue(search.path().stream().noneMatch(s -> PathSearch.dangerous(grid, s.pos(), 1)));
	}

	@Test
	void bridgesGapsOnlyWithSupportBlocks() {
		TestGrid gap = corridor().fill(4, -4, 0, 5, -1, 0, Cell.OPEN);
		assertEquals(State.NONE, run(search(gap, 1, false, p -> false)));
		PathSearch search = search(gap, 1, true, p -> false);
		assertEquals(State.FOUND, run(search));
		assertEquals(List.of(new BlockPos(4, -1, 0), new BlockPos(5, -1, 0)),
				search.path().stream().map(Step::place).filter(p -> p != null).toList());
	}

	@Test
	void climbsOneBlockFreelyAndTwoWithAStep() {
		TestGrid one = corridor().fill(4, 0, 0, 10, 0, 0, Cell.SOLID).fill(3, 1, 0, 10, 2, 0, Cell.OPEN).set(11, 1, 0, Cell.SOLID).set(11, 2, 0, Cell.MINE);
		assertEquals(State.FOUND, run(one));
		TestGrid two = corridor().fill(4, 0, 0, 10, 1, 0, Cell.SOLID).fill(1, 2, 0, 10, 3, 0, Cell.OPEN).set(11, 1, 0, Cell.SOLID).set(11, 3, 0, Cell.MINE);
		assertEquals(State.NONE, run(search(two, 1, false, p -> false)));
		PathSearch search = search(two, 1, true, p -> false);
		assertEquals(State.FOUND, run(search));
		assertEquals(1, search.path().stream().filter(s -> s.place() != null).count());
	}

	@Test
	void doesNotRetryFailedPositions() {
		assertEquals(State.NONE, run(search(corridor(), 1, false, Set.of(new BlockPos(3, 0, 0))::contains)));
	}

	@Test
	void neverLeavesTheArea() {
		TestGrid open = new TestGrid(Cell.OPEN).fill(-40, -1, -40, 40, -1, 40, Cell.SOLID).set(30, 1, 0, Cell.MINE);
		assertEquals(State.NONE, run(open));
	}

	@Test
	void minesFromOutsideButStaysCloseToTheArea() {
		Area wall = Area.between(new BlockPos(11, 0, 0), new BlockPos(11, 2, 0));
		PathSearch near = search(corridor(), wall, new BlockPos(6, 0, 0), 1, false, p -> false);
		assertEquals(State.FOUND, run(near));
		assertTrue(near.path().stream().allMatch(s -> !wall.contains(s.pos()) && wall.inflate(PathSearch.MARGIN).contains(s.pos())));
		assertEquals(State.NONE, run(search(corridor(), wall, new BlockPos(2, 0, 0), 1, false, p -> false)), "too far away to walk there");
	}

	@Test
	void workIsSplitIntoShortSlices() {
		PathSearch search = search(corridor(), 1, false, p -> false);
		int slices = 0;
		State state = State.RUNNING;
		while (state == State.RUNNING && slices < 1_000_000) {
			state = search.advance(0);
			slices++;
		}
		assertEquals(State.FOUND, state);
		assertFalse(slices < 10, "a zero budget must hand back control after each piece");
	}
}
