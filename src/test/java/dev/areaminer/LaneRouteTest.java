package dev.areaminer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.areaminer.config.Config.Plane;
import dev.areaminer.config.Config.Priority;
import dev.areaminer.config.Config.ToolMode;
import dev.areaminer.mining.MiningPattern;
import dev.areaminer.mining.Target;
import dev.areaminer.mining.TargetSelector;
import dev.areaminer.nav.LaneRoute;
import dev.areaminer.nav.LaneRoute.Kind;
import dev.areaminer.nav.LaneRoute.Move;
import dev.areaminer.nav.Patch;
import dev.areaminer.nav.PathSearch;
import dev.areaminer.nav.PathSearch.Rules;
import dev.areaminer.world.Area;
import dev.areaminer.world.Cell;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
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
	/** What the tool really does. The route has to find out. */
	private Plane kind = Plane.FACING;
	private Set<Plane> planes;
	private boolean hasBlocks = true;
	private final List<BlockPos> walked = new ArrayList<>();
	private final List<String> log = new ArrayList<>();
	private int hits;
	/** Blocks broken outside the area, and blocks of a deeper layer broken before its turn. */
	private int outside;
	private int early;
	private int patches;
	/** Lane hits beside the column in the middle of the lane, which take blocks of the next lane along. */
	private int offMiddle;
	/** Blocks the lanes did not clear by themselves. */
	private int leftovers;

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
		planes = EnumSet.of(Plane.FACE, Plane.LOOK, Plane.FACING);
		walked.clear();
		log.clear();
		hits = outside = early = patches = leftovers = offMiddle = 0;
		LaneRoute route = new LaneRoute(area, feet, facing);
		int clean = 0;
		boolean alone = true;
		for (int i = 0; i < 5000; i++) {
			TargetSelector selector = new TargetSelector(grid, route.rest(), 4.4, tool, planes, Priority.NEAREST);
			Vec3 eye = Vec3.atBottomCenterOf(feet).add(0, 1.62, 0);
			Move move = route.next(selector, grid, eye, feet, hasBlocks && tool == ToolMode.AREA_3X3);
			if (move == null) {
				long before = left();
				if (takeLeftover(selector, route.scope(), route.now())) {
					leftovers += before - left();
					alone = false;
					route.changed();
					continue;
				}
				clean += alone ? 1 : 0;
				alone = true;
				if (!route.nextLayer()) {
					while (takeLeftover(new TargetSelector(grid, area, 4.4, tool, planes, Priority.NEAREST), area, area)) {
						continue;
					}
					return clean;
				}
				continue;
			}
			if (log.isEmpty() || !log.getLast().equals(move.status())) {
				log.add(move.status());
			}
			switch (move.kind()) {
				case PLACE -> grid.set(move.pos().getX(), move.pos().getY(), move.pos().getZ(), Cell.SOLID);
				case MINE -> {
					BlockPos off = move.target().pos().subtract(move.pos());
					offMiddle += !move.status().equals("Mining") || off.getX() == 0 || off.getZ() == 0 ? 0 : 1;
					hit(selector, eye, move.target());
					route.changed();
				}
				case WALK, DROP -> {
					int drop = move.kind() == Kind.DROP ? LaneRoute.TOOL : 1;
					PathSearch search = new PathSearch(selector, area, feet, new Rules(drop, 1, hasBlocks, 1.62, p -> false), move.pos(), false);
					if (move.pos().equals(feet) || search.advance(Long.MAX_VALUE) != PathSearch.State.FOUND) {
						route.failed(feet, grid, search::reached);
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

	/** What the miner does while no lane can go on: the nearest block it can get to, or else one with the help of a placed block. */
	private boolean takeLeftover(TargetSelector selector, Area scope, Area now) {
		PathSearch search = new PathSearch(selector, scope, feet, new Rules(1, 1, hasBlocks, 1.62, p -> false));
		if (search.advance(Long.MAX_VALUE) != PathSearch.State.FOUND) {
			return hasBlocks && tool == ToolMode.AREA_3X3 && patch(selector, now);
		}
		search.path().forEach(this::step);
		hit(selector, Vec3.atBottomCenterOf(feet).add(0, 1.62, 0), search.target());
		return true;
	}

	/** Clears blocks that cannot be hit directly with the help of a placed one. */
	private boolean patch(TargetSelector selector, Area now) {
		PathSearch search = new PathSearch(selector, now, feet, new Rules(LaneRoute.TOOL, 1, true, 1.62, p -> false), null, true);
		if (search.advance(Long.MAX_VALUE) != PathSearch.State.FOUND) {
			return false;
		}
		search.path().forEach(this::step);
		BlockPos pos = search.target().pos();
		grid.set(pos.getX(), pos.getY(), pos.getZ(), Cell.SOLID);
		Vec3 eye = Vec3.atBottomCenterOf(feet).add(0, 1.62, 0);
		hit(selector, eye, new Patch(feet, search.target()).next(selector, eye, feet).target());
		patches++;
		return true;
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
		Vec3 look = target.point().subtract(eye);
		TargetSelector.Hit hit = selector.hit(look, target);
		List<BlockPos> broken = tool == ToolMode.SINGLE ? List.of(target.pos()) : MiningPattern.plane(target.pos(), MiningPattern.axis(kind, look, target.face()));
		for (BlockPos pos : broken) {
			if (grid.at(pos) != Cell.OPEN) {
				outside += area.contains(pos) || pos.equals(target.pos()) ? 0 : 1;
				early += area.contains(pos) && pos.getY() < selector.area().min().getY() ? 1 : 0;
				grid.set(pos.getX(), pos.getY(), pos.getZ(), Cell.OPEN);
			}
		}
		TargetSelector.learn(grid, planes, hit);
		assertTrue(tool == ToolMode.SINGLE || planes.contains(kind), "ruled out the real tool " + kind);
		while (!grid.at(feet.below()).floor()) {
			feet = feet.below();
		}
	}

	private static BlockPos at(int column, int row) {
		return new BlockPos(column, 0, row);
	}

	/** The snake of the reference drawing on its 8 x 7 platform, with every lane in the middle of the three columns it clears. */
	@Test
	void followsTheSnake() {
		rock(8, 7, 3, Cell.SOLID);
		grid.fill(-9, 0, -9, 17, 12, 0, Cell.OPEN);
		assertEquals(1, play(at(2, -1), Direction.SOUTH));
		List<BlockPos> snake = new ArrayList<>();
		for (int row = 0; row <= 6; row++) {
			snake.add(at(2, row));
		}
		snake.addAll(List.of(at(3, 6), at(4, 6), at(4, 5), at(4, 4), at(4, 3), at(4, 2), at(5, 2), at(6, 2), at(7, 2), at(7, 3), at(7, 4), at(7, 5), at(7, 6)));
		// It ends a little early, once the last row is within reach.
		assertTrue(walked.size() >= snake.size() - 3, "stopped at " + walked.getLast());
		assertEquals(snake.subList(0, walked.size()), walked);
		assertEquals(0, left());
		assertEquals(0, outside);
	}

	@Test
	void everyHitClearsNineBlocks() {
		rock(9, 9, 3, Cell.OPEN);
		assertEquals(1, play(at(2, -1), Direction.SOUTH));
		assertEquals(9 * 9 * 3 / 9, hits);
	}

	/** The reference pictures: place a block at the edge, break it, go there, break the one below. Two hits open three blocks down and nothing else. */
	@Test
	void opensTheNextLayerInFourSteps() {
		rock(8, 7, 6, Cell.OPEN);
		assertEquals(2, play(new BlockPos(1, 6, 1), Direction.SOUTH));
		List<String> steps = List.of("Placing a block", "Breaking the placed block", "Walking to the next layer", "Breaking another block", "Walking to the next layer", "Mining");
		int first = log.indexOf(steps.getFirst());
		assertEquals(steps, log.subList(first, first + steps.size()));
		int second = log.lastIndexOf(steps.getFirst());
		assertTrue(second > first, "once per layer: " + log);
		assertEquals(steps, log.subList(second, second + steps.size()));
		assertEquals(2, log.stream().filter(steps.getFirst()::equals).count());
		assertEquals(0, left());
		assertEquals(0, early);
		assertEquals(0, feet.getY());
	}

	/** In open air and inside solid rock, with every kind of tool. */
	@Test
	void everySizeIsClearedByTheLanesAloneAndNothingElseBreaks() {
		for (Plane plane : List.of(Plane.FACING, Plane.FACE, Plane.LOOK)) {
			for (Cell around : List.of(Cell.OPEN, Cell.SOLID)) {
				for (int width = 3; width <= 10; width++) { // four wide keeps a strip for later
					for (int length = 3; length <= 9; length++) {
						for (int height = 2; height <= 7; height++) {
							kind = plane;
							rock(width, length, height, around);
							int clean = play(new BlockPos(1, height, 1), Direction.SOUTH);
							String size = width + " x " + height + " x " + length + " " + plane + " " + around + " left " + left() + " early " + early + " " + log;
							assertEquals(0, outside, size);
							assertEquals(0, left(), size);
							if (plane == Plane.FACING && width != 4) {
								assertEquals(Math.ceilDiv(height, 3), clean, size);
								assertEquals(0, early, size);
							}
						}
					}
				}
			}
		}
	}

	/** Too narrow for a 3x3: fine with air around, otherwise the blocks stay. */
	@Test
	void narrowAreasNeverCostBlocksOutside() {
		for (Plane plane : List.of(Plane.FACING, Plane.FACE, Plane.LOOK)) {
			for (Cell around : List.of(Cell.OPEN, Cell.SOLID)) {
				for (int width = 1; width <= 4; width++) {
					for (int length = 1; length <= 4; length++) {
						for (int height = 2; height <= 4; height++) {
							kind = plane;
							rock(width, length, height, around);
							play(new BlockPos(1, height, 1), Direction.SOUTH);
							assertEquals(0, outside, width + " x " + height + " x " + length + " " + plane + " " + around);
						}
					}
				}
			}
		}
	}

	@Test
	void singleBlocksAreAllCleared() {
		tool = ToolMode.SINGLE;
		for (int width = 1; width <= 9; width++) {
			for (int length = 2; length <= 9; length++) {
				for (int height = 2; height <= 7; height++) {
					rock(width, length, height, Cell.SOLID);
					play(new BlockPos(1, height, 1), Direction.SOUTH);
					assertEquals(0, left(), width + " x " + height + " x " + length);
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

	/** Started in a closed hole, where the lanes are out of reach at first. In the very corner nothing could be hit without breaking the rock outside. */
	@Test
	void startsInsideTheRock() {
		for (Plane plane : List.of(Plane.FACING, Plane.FACE, Plane.LOOK)) {
			for (int width = 6; width <= 9; width += 3) {
				for (int x = 2; x < width; x++) {
					for (int z = 2; z <= 8; z++) {
						kind = plane;
						rock(width, 9, 3, Cell.SOLID);
						grid.fill(x, 0, z, x, 1, z, Cell.OPEN);
						play(new BlockPos(x, 0, z), Direction.SOUTH);
						assertEquals(0, outside, plane + " from " + x + ", " + z);
						assertEquals(0, left(), plane + " from " + x + ", " + z);
					}
				}
			}
		}
	}

	/** Block by block the middles of some 3x3 are gone. A placed block makes up for each, and the snake stays the same. */
	@Test
	void fillsMissingMiddles() {
		for (Plane plane : List.of(Plane.FACING, Plane.FACE, Plane.LOOK)) {
			kind = plane;
			rock(9, 12, 3, Cell.SOLID);
			grid.fill(-9, 0, -9, 18, 12, 0, Cell.OPEN);
			play(at(2, -1), Direction.SOUTH);
			List<BlockPos> snake = List.copyOf(walked);
			int full = hits;
			assertFalse(log.contains("Placing a block"));

			rock(9, 12, 3, Cell.SOLID);
			grid.fill(-9, 0, -9, 18, 12, 0, Cell.OPEN).set(2, 1, 4, Cell.OPEN).set(2, 1, 5, Cell.OPEN).set(5, 1, 7, Cell.OPEN).set(8, 1, 8, Cell.OPEN);
			assertEquals(1, play(at(2, -1), Direction.SOUTH));
			assertEquals(4, log.stream().filter("Placing a block"::equals).count(), log.toString());
			assertEquals(snake, walked);
			assertEquals(full, hits);
			assertEquals(0, left());
			assertEquals(0, outside);
		}
	}

	/** Only the top row of a slice is left. One hit on its middle takes it, so no block is placed. */
	@Test
	void placesNothingWhenOneHitIsEnough() {
		rock(3, 9, 3, Cell.OPEN);
		grid.fill(1, 0, 4, 3, 1, 4, Cell.OPEN);
		assertEquals(1, play(at(2, -1), Direction.SOUTH));
		assertFalse(log.contains("Placing a block"), log.toString());
		assertEquals(9, hits);
		assertEquals(0, left());
		assertEquals(0, outside);
	}

	/** Half of them stand free, half are surrounded by rock. */
	@Test
	void cavesDoNotStopTheLanes() {
		Random random = new Random(5);
		long total = 0;
		long byHand = 0;
		long never = 0;
		int off = 0;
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
			total += left();
			play(start, Direction.from2DDataValue(random.nextInt(4)));
			assertEquals(0, outside, "platform " + n);
			byHand += leftovers;
			never += left();
			off += offMiddle;
		}
		assertTrue(byHand < total / 100, "the lanes left " + byHand + " of " + total);
		assertTrue(off < 30, off + " hits beside the lanes");
		assertTrue(never < 40, "never mined: " + never + " of " + total);
	}

	/** Ores and bedrock are not mined, so they stand in the middle of lanes. A lane goes on behind them. */
	@Test
	void oresDoNotStopTheLanes() {
		Random random = new Random(7);
		long total = 0;
		long byHand = 0;
		for (int n = 0; n < 200; n++) {
			int width = 5 + random.nextInt(8);
			int length = 5 + random.nextInt(8);
			rock(width, length, 3, Cell.SOLID);
			for (int ore = 0; ore < width * length / 12; ore++) {
				int x = 1 + random.nextInt(width);
				int z = 1 + random.nextInt(length);
				grid.fill(x, 0, z, x, random.nextInt(2), z, Cell.SOLID);
			}
			total += left();
			play(new BlockPos(1, 3, 1), Direction.SOUTH);
			assertEquals(0, outside, "area " + n);
			byHand += leftovers;
		}
		assertTrue(byHand < total / 20, "the lanes left " + byHand + " of " + total);
	}

	/** Two blocks up from the floor in the first lane. The route goes round it and still takes the lanes in order. */
	@Test
	void goesOnBehindAnOre() {
		rock(9, 11, 3, Cell.SOLID);
		grid.fill(2, 0, 5, 2, 1, 5, Cell.SOLID);
		play(new BlockPos(2, 3, 1), Direction.SOUTH);
		assertEquals(0, left());
		assertEquals(0, outside);
		assertTrue(leftovers <= 9, "the lanes left " + leftovers);
	}

	/** Dug by hand before the start: a pit in the first corner, deeper than the player may drop. */
	@Test
	void aPitAtTheEdgeIsNotTheOnlyWayDown() {
		rock(9, 9, 6, Cell.SOLID);
		grid.fill(1, 3, 1, 3, 5, 2, Cell.OPEN);
		play(new BlockPos(5, 6, 5), Direction.SOUTH);
		assertEquals(0, left());
		assertEquals(0, outside);
	}

	/** An upright 3x3 then needs one row more to get down, and its lowest blocks cannot be hit without breaking the ground. */
	@Test
	void digsDownWithoutBlocksToPlace() {
		hasBlocks = false;
		for (Plane plane : List.of(Plane.FACING, Plane.FACE, Plane.LOOK)) {
			kind = plane;
			rock(5, 6, 6, Cell.SOLID);
			play(new BlockPos(1, 6, 1), Direction.SOUTH);
			assertFalse(log.contains("Placing a block"));
			assertEquals(0, outside);
			assertTrue(left() <= (plane == Plane.FACING ? 3 : 0), plane + " left " + left());
		}
	}

	@Test
	void givesUpOnALayerThatCannotBeEntered() {
		rock(8, 7, 3, Cell.SOLID);
		grid.fill(-9, 3, -9, 17, 12, 16, Cell.SOLID).fill(4, 0, 4, 4, 1, 4, Cell.OPEN);
		assertEquals(0, play(at(4, 4), Direction.SOUTH));
	}
}
