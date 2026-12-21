package dev.areaminer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.areaminer.config.Config.Plane;
import dev.areaminer.config.Config.Priority;
import dev.areaminer.config.Config.ToolMode;
import dev.areaminer.mining.Target;
import dev.areaminer.mining.TargetSelector;
import dev.areaminer.nav.LaneRoute;
import dev.areaminer.nav.LaneRoute.Kind;
import dev.areaminer.nav.LaneRoute.Move;
import dev.areaminer.nav.PathSearch;
import dev.areaminer.nav.PathSearch.Rules;
import dev.areaminer.world.Area;
import dev.areaminer.world.Cell;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

/** Plays the route in a simplified world: walking follows real paths, a hit clears what the tool would, and players fall. */
class LaneRouteTest {
	private TestGrid grid;
	private Area area;
	private BlockPos feet;
	private ToolMode tool = ToolMode.AREA_3X3;
	private boolean hasBlocks = true;
	private final List<BlockPos> walked = new ArrayList<>();
	private final List<String> log = new ArrayList<>();
	private int hits;

	/** Rock from x 1 to {@code width}, z 1 to {@code length} and y 0 up, on endless ground. */
	private void rock(int width, int length, int height, Cell outside) {
		grid = new TestGrid(outside).fill(-9, -9, -9, width + 9, -1, length + 9, Cell.SOLID).fill(-9, height, -9, width + 9, height + 9, length + 9, Cell.OPEN)
				.fill(1, 0, 1, width, height - 1, length, Cell.MINE);
		area = Area.between(new BlockPos(1, 0, 1), new BlockPos(width, height - 1, length));
	}

	private long left() {
		return BlockPos.betweenClosedStream(area.min(), area.max()).filter(p -> grid.at(p) == Cell.MINE).count();
	}

	/** @return how many layers were finished by the lanes alone */
	private int play(BlockPos start, Direction facing) {
		feet = start;
		LaneRoute route = new LaneRoute(area, feet, facing);
		int clean = 0;
		for (int i = 0; i < 5000; i++) {
			TargetSelector selector = new TargetSelector(grid, route.layer(), 4.4, tool, Plane.FACE, Priority.NEAREST);
			Vec3 eye = Vec3.atBottomCenterOf(feet).add(0, 1.62, 0);
			Move move = route.next(selector, eye, feet, hasBlocks && tool == ToolMode.AREA_3X3);
			if (move == null) {
				Area layer = route.layer();
				clean += BlockPos.betweenClosedStream(layer.min(), layer.max()).noneMatch(p -> grid.at(p) == Cell.MINE) ? 1 : 0;
				takeLeftovers(selector);
				if (!route.nextLayer()) {
					takeLeftovers(new TargetSelector(grid, area, 4.4, tool, Plane.FACE, Priority.NEAREST));
					return clean;
				}
				continue;
			}
			if (System.getenv("TRACE") != null) {
				System.out.println(feet.toShortString() + " " + move.kind() + " " + move.pos().toShortString() + " " + move.status());
			}
			if (log.isEmpty() || !log.getLast().equals(move.status())) {
				log.add(move.status());
			}
			switch (move.kind()) {
				case PLACE -> grid.set(move.pos().getX(), move.pos().getY(), move.pos().getZ(), Cell.SOLID);
				case MINE -> hit(selector, eye, move.target());
				case WALK -> {
					PathSearch search = new PathSearch(selector, area, feet, new Rules(1, 1, hasBlocks, 1.62, p -> false), move.pos());
					if (move.pos().equals(feet) || search.advance(Long.MAX_VALUE) != PathSearch.State.FOUND) {
						route.failed(feet);
					} else {
						// One step at a time, because the route may find something to hit on the way.
						step(search.path().getFirst());
						walked.add(feet);
					}
				}
				case WAIT -> {
				}
			}
		}
		throw new AssertionError("never finished, at " + feet + " " + log.getLast());
	}

	/** What the miner does once the lanes are done: the nearest block it can get to, until there is none. */
	private void takeLeftovers(TargetSelector selector) {
		while (true) {
			PathSearch search = new PathSearch(selector, selector.area(), feet, new Rules(1, 1, hasBlocks, 1.62, p -> false));
			if (search.advance(Long.MAX_VALUE) != PathSearch.State.FOUND) {
				return;
			}
			search.path().forEach(this::step);
			hit(selector, Vec3.atBottomCenterOf(feet).add(0, 1.62, 0), search.target());
		}
	}

	/** Takes one step of a path, on a new block where the path asks for one. */
	private void step(PathSearch.Step step) {
		if (step.place() != null) {
			grid.set(step.place().getX(), step.place().getY(), step.place().getZ(), Cell.SOLID);
		}
		feet = step.pos();
	}

	private void hit(TargetSelector selector, Vec3 eye, Target target) {
		hits++;
		for (BlockPos pos : selector.breaks(eye, target)) {
			if (pos.getY() >= 0) {
				grid.set(pos.getX(), pos.getY(), pos.getZ(), Cell.OPEN);
			}
		}
		while (!grid.at(feet.below()).floor()) {
			feet = feet.below();
		}
	}

	private static BlockPos at(int column, int row) {
		return new BlockPos(column, 0, row);
	}

	/** The reference drawing: 8 wide, 7 long, in at the first column and lanes two apart. */
	@Test
	void followsTheDrawnRoute() {
		rock(8, 7, 3, Cell.OPEN);
		assertEquals(1, play(at(1, -1), Direction.SOUTH));
		List<BlockPos> drawn = new ArrayList<>();
		for (int row = 0; row <= 6; row++) {
			drawn.add(at(1, row));
		}
		drawn.addAll(List.of(at(2, 6), at(3, 6), at(3, 5), at(3, 4), at(3, 3), at(3, 2), at(4, 2), at(5, 2), at(5, 3), at(5, 4), at(5, 5), at(5, 6), at(6, 6), at(7, 6),
				at(7, 5), at(7, 4), at(7, 3), at(7, 2)));
		// It ends a little early, once the last row is within reach.
		assertTrue(walked.size() >= drawn.size() - 3, "stopped at " + walked.getLast());
		assertEquals(drawn.subList(0, walked.size()), walked);
		assertEquals(0, left());
	}

	@Test
	void entersTheNextLayerInFourSteps() {
		rock(8, 7, 6, Cell.OPEN);
		assertEquals(2, play(new BlockPos(1, 6, 1), Direction.SOUTH));
		List<String> steps = List.of("Placing a block", "Breaking the placed block", "Walking to the next layer", "Breaking another block");
		int first = log.indexOf(steps.getFirst());
		assertEquals(steps, log.subList(first, first + 4));
		int second = log.lastIndexOf(steps.getFirst());
		assertTrue(second > first, "once per layer: " + log);
		assertEquals(steps, log.subList(second, second + 4));
		assertEquals(0, left());
		assertEquals(0, feet.getY());
	}

	@Test
	void everySizeIsClearedByTheLanesAlone() {
		for (ToolMode mode : ToolMode.values()) {
			for (int width = 1; width <= 9; width++) {
				for (int length = 2; length <= 9; length++) {
					for (int height = 2; height <= 7; height++) {
						tool = mode;
						rock(width, length, height, Cell.OPEN);
						int layers = Math.ceilDiv(height, 3);
						assertEquals(layers, play(new BlockPos(1, height, 1), Direction.SOUTH), width + " x " + height + " x " + length + " " + mode + " left " + left());
					}
				}
			}
		}
	}

	@Test
	void worksInEveryDirectionAndInsideRock() {
		for (Direction facing : Direction.Plane.HORIZONTAL) {
			for (BlockPos corner : List.of(new BlockPos(1, 6, 1), new BlockPos(8, 6, 1), new BlockPos(1, 6, 7), new BlockPos(8, 6, 7))) {
				rock(8, 7, 6, Cell.SOLID);
				assertEquals(2, play(corner, facing), facing + " from " + corner + " left " + left());
			}
		}
	}

	@Test
	void digsDownWithoutBlocksToPlace() {
		hasBlocks = false;
		rock(5, 6, 6, Cell.OPEN);
		assertEquals(2, play(new BlockPos(1, 6, 1), Direction.SOUTH));
		assertFalse(log.contains("Placing a block"));
	}

	/** The upper layers cannot be entered from down there, so they are taken from below. */
	@Test
	void aTallAreaCanBeStartedFromTheGround() {
		rock(8, 7, 6, Cell.OPEN);
		play(at(1, -1), Direction.SOUTH);
		assertEquals(0, left());
	}

	@Test
	void obstaclesInALaneAreWalkedAround() {
		for (ToolMode mode : ToolMode.values()) {
			tool = mode;
			rock(8, 9, 3, Cell.OPEN);
			grid.fill(3, 0, 5, 3, 2, 5, Cell.OBSTACLE).fill(5, 0, 3, 5, 2, 3, Cell.OBSTACLE);
			play(at(1, -1), Direction.SOUTH);
			assertEquals(0, left(), mode.toString());
		}
	}

	/** Half of them stand free, half are surrounded by rock. */
	@Test
	void cavesDoNotStopTheLanes() {
		Random random = new Random(5);
		int clean = 0;
		for (int n = 0; n < 300; n++) {
			int width = 5 + random.nextInt(9);
			int length = 5 + random.nextInt(9);
			rock(width, length, 6, n % 2 == 0 ? Cell.OPEN : Cell.SOLID);
			for (int cave = 0; cave < 3; cave++) {
				int x = 1 + random.nextInt(width);
				int y = random.nextInt(6);
				int z = 1 + random.nextInt(length);
				grid.fill(x, y, z, Math.min(width, x + random.nextInt(3)), Math.min(5, y + random.nextInt(3)), Math.min(length, z + random.nextInt(4)), Cell.OPEN);
			}
			BlockPos start = new BlockPos(1 + random.nextInt(width), 6, 1 + random.nextInt(length));
			while (!grid.at(start.below()).floor()) {
				start = start.below();
			}
			clean += play(start, Direction.from2DDataValue(random.nextInt(4)));
			assertEquals(0, left(), "platform " + n);
		}
		assertTrue(clean > 540, "layers finished by the lanes alone, of 600: " + clean);
	}

	/** Dug by hand before the start: a pit in the first corner, deeper than the player may drop. */
	@Test
	void aPitAtTheEdgeIsNotTheOnlyWayDown() {
		hasBlocks = false;
		rock(9, 9, 6, Cell.SOLID);
		grid.fill(1, 3, 1, 3, 5, 2, Cell.OPEN);
		assertEquals(2, play(new BlockPos(5, 6, 5), Direction.SOUTH));
		assertEquals(0, left());
	}

	@Test
	void givesUpOnALayerThatCannotBeEntered() {
		rock(8, 7, 3, Cell.SOLID);
		grid.fill(-9, 3, -9, 17, 12, 16, Cell.SOLID).fill(4, 0, 4, 4, 1, 4, Cell.OPEN);
		assertEquals(0, play(at(4, 4), Direction.SOUTH));
	}
}
