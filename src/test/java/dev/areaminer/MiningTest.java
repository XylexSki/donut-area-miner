package dev.areaminer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.areaminer.config.Config.Plane;
import dev.areaminer.config.Config.Priority;
import dev.areaminer.config.Config.ToolMode;
import dev.areaminer.mining.MiningPattern;
import dev.areaminer.mining.Target;
import dev.areaminer.mining.TargetSelector;
import dev.areaminer.world.Area;
import dev.areaminer.world.Cell;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class MiningTest {
	private static final BlockPos FEET = new BlockPos(0, 0, 0);
	private static final Vec3 EYE = new Vec3(0.5, 1.62, 0.5);
	private static final Area AREA = Area.between(FEET.offset(-5, 0, -5), FEET.offset(5, 2, 5));

	/** Solid target rock with a 1x3 tunnel ending at z=2; the wall starts at z=3. */
	private static TestGrid tunnel() {
		return new TestGrid(Cell.MINE).fill(-1, 0, -3, 1, 2, 2, Cell.OPEN);
	}

	private static TargetSelector selector(TestGrid grid, ToolMode mode) {
		return new TargetSelector(grid, AREA, 4.4, mode, EnumSet.of(Plane.FACE), Priority.NEAREST);
	}

	@Test
	void planeIsAtRightAnglesToTheFacingDirection() {
		for (Direction facing : Direction.values()) {
			List<BlockPos> plane = MiningPattern.plane(FEET, facing.getAxis());
			assertEquals(9, new HashSet<>(plane).size());
			assertTrue(plane.stream().allMatch(p -> p.get(facing.getAxis()) == 0), facing + " must stay in one layer");
			assertTrue(plane.contains(FEET));
		}
		assertTrue(MiningPattern.plane(FEET, Direction.Axis.Z).contains(new BlockPos(1, 1, 0)));
		assertTrue(MiningPattern.plane(FEET, Direction.Axis.X).contains(new BlockPos(0, 1, 1)));
		assertTrue(MiningPattern.plane(FEET, Direction.Axis.Y).contains(new BlockPos(1, 0, 1)));
	}

	@Test
	void forwardPatternStartsAtTheFirstWallAndSparesTheFloor() {
		List<BlockPos> front = MiningPattern.forward(tunnel(), FEET, Direction.SOUTH, 5);
		assertTrue(front.stream().allMatch(p -> p.getZ() == 3));
		assertEquals(0, front.stream().mapToInt(BlockPos::getY).min().orElseThrow());
		assertEquals(2, front.stream().mapToInt(BlockPos::getY).max().orElseThrow());
	}

	@Test
	void forwardPatternIsEmptyWithNothingAhead() {
		assertTrue(MiningPattern.forward(new TestGrid(Cell.OPEN), FEET, Direction.SOUTH, 5).isEmpty());
	}

	@Test
	void areaToolHitsTheCentreBlock() {
		Target target = selector(tunnel(), ToolMode.AREA_3X3).select(EYE, FEET, Direction.SOUTH, AREA);
		assertEquals(new BlockPos(0, 1, 3), target.pos());
		assertEquals(Direction.NORTH, target.face());
	}

	@Test
	void singleToolWorksThroughAllNineBlocks() {
		TestGrid grid = tunnel();
		for (int i = 0; i < 9; i++) {
			Target target = selector(grid, ToolMode.SINGLE).select(EYE, FEET, Direction.SOUTH, AREA);
			assertEquals(3, target.pos().getZ(), "step " + i);
			assertTrue(Math.abs(target.pos().getX()) <= 1);
			grid.set(target.pos().getX(), target.pos().getY(), target.pos().getZ(), Cell.OPEN);
		}
		assertTrue(MiningPattern.forward(grid, FEET, Direction.SOUTH, 3).isEmpty());
	}

	@Test
	void hiddenAndFarBlocksAreNotChosen() {
		TargetSelector selector = selector(tunnel(), ToolMode.SINGLE);
		assertNull(selector.look(EYE, new BlockPos(0, 1, 4), Direction.SOUTH), "behind another block");
		TestGrid far = new TestGrid(Cell.OPEN).set(0, 1, 5, Cell.MINE);
		assertNull(selector(far, ToolMode.SINGLE).select(EYE, FEET, Direction.SOUTH, AREA), "out of reach");
	}

	/** From the exact middle of a block, the line to a diagonal block runs along a corner and may hit the wrong one. */
	@Test
	void doesNotAimAlongACorner() {
		BlockPos diagonal = new BlockPos(-1, 1, 1);
		TestGrid grid = new TestGrid(Cell.OPEN).set(-1, 1, 1, Cell.MINE);
		assertNotNull(selector(grid, ToolMode.SINGLE).look(EYE, diagonal, Direction.SOUTH));
		grid.set(-1, 1, 0, Cell.SOLID).set(0, 1, 1, Cell.SOLID);
		assertNull(selector(grid, ToolMode.SINGLE).look(EYE, diagonal, Direction.SOUTH));
	}

	@Test
	void blocksOutsideTheAreaAreIgnored() {
		TestGrid grid = new TestGrid(Cell.OPEN).set(0, 3, 2, Cell.MINE);
		assertNull(selector(grid, ToolMode.SINGLE).select(EYE, FEET, Direction.SOUTH, AREA));
	}

	@Test
	void fluidBehindAnyOfTheNineBlocksRejectsTheHit() {
		TestGrid grid = tunnel().set(1, 2, 4, Cell.LAVA);
		TargetSelector area = selector(grid, ToolMode.AREA_3X3);
		Target centre = area.look(EYE, new BlockPos(0, 1, 3), Direction.SOUTH);
		assertFalse(area.safe(centre.point().subtract(EYE), FEET, centre), "the 3x3 would open the lava at its corner");
		assertTrue(selector(grid, ToolMode.SINGLE).safe(centre.point().subtract(EYE), FEET, centre), "one block alone does not touch it");
		grid.set(1, 2, 4, Cell.WATER);
		assertFalse(area.safe(centre.point().subtract(EYE), FEET, centre));
	}

	@Test
	void neverRemovesTheLastFloorUnderThePlayer() {
		Area deep = Area.between(FEET.offset(-5, -3, -5), FEET.offset(5, 2, 5));
		TestGrid grid = new TestGrid(Cell.OPEN).set(0, -1, 0, Cell.MINE);
		TargetSelector selector = new TargetSelector(grid, deep, 4.4, ToolMode.SINGLE, EnumSet.of(Plane.FACE), Priority.NEAREST);
		assertNull(selector.select(EYE, FEET, Direction.DOWN, deep));
		grid.set(0, -2, 0, Cell.SOLID);
		assertNotNull(selector.select(EYE, FEET, Direction.DOWN, deep));
		grid.set(0, -2, 0, Cell.LAVA);
		assertNull(selector.select(EYE, FEET, Direction.DOWN, deep));
	}

	/** Seen in the reference pictures: an upright 3x3 even when the top of a block is hit while looking steeply down. */
	@Test
	void everyKindOfToolHasItsOwnPlane() {
		Vec3 steep = new Vec3(0.2, -3, 1);
		Vec3 flat = new Vec3(0.2, -0.5, 1);
		assertEquals(Direction.Axis.Z, MiningPattern.axis(Plane.FACING, steep, Direction.UP));
		assertEquals(Direction.Axis.Y, MiningPattern.axis(Plane.LOOK, steep, Direction.UP));
		assertEquals(Direction.Axis.Y, MiningPattern.axis(Plane.FACE, steep, Direction.UP));
		assertEquals(Direction.Axis.Z, MiningPattern.axis(Plane.LOOK, flat, Direction.UP));
		assertEquals(Direction.Axis.Y, MiningPattern.axis(Plane.FACE, flat, Direction.UP));
	}

	@Test
	void neverHitsWhereTheAreaMightNotHoldTheWholeHit() {
		Area narrow = Area.between(FEET.offset(-1, 0, 3), FEET.offset(1, 2, 6));
		TargetSelector selector = new TargetSelector(tunnel(), narrow, 4.4, ToolMode.AREA_3X3, EnumSet.of(Plane.FACE), Priority.NEAREST);
		assertEquals(new BlockPos(0, 1, 3), selector.select(EYE, FEET, Direction.SOUTH, narrow).pos());
		Area side = Area.between(FEET.offset(0, 0, 3), FEET.offset(2, 2, 6));
		selector = new TargetSelector(tunnel(), side, 4.4, ToolMode.AREA_3X3, EnumSet.of(Plane.FACE), Priority.NEAREST);
		assertEquals(new BlockPos(1, 1, 3), selector.select(EYE, FEET, Direction.SOUTH, side).pos(), "off to the side, so that the edge column stays");
		Area low = Area.between(FEET.offset(-1, 0, 3), FEET.offset(1, 1, 6));
		selector = new TargetSelector(tunnel(), low, 4.4, ToolMode.AREA_3X3, EnumSet.of(Plane.FACE), Priority.NEAREST);
		assertNull(selector.select(EYE, FEET, Direction.SOUTH, low), "two high under a ceiling has no room for a 3x3");
	}

	@Test
	void findsOutTheKindOfToolFromWhatBreaks() {
		Target top = new Target(new BlockPos(0, 0, 4), Direction.UP, new Vec3(0.5, 1, 4.5));
		Vec3 steep = new Vec3(0.2, -3, 1);
		for (Plane kind : List.of(Plane.FACING, Plane.FACE)) {
			TestGrid grid = tunnel();
			Set<Plane> planes = EnumSet.of(Plane.FACING, Plane.FACE, Plane.LOOK);
			TargetSelector selector = new TargetSelector(grid, AREA, 4.4, ToolMode.AREA_3X3, planes, Priority.NEAREST);
			TargetSelector.Hit hit = selector.hit(steep, top);
			assertEquals(15, hit.breaks().size(), "both planes may go");
			grid.set(0, 0, 4, Cell.OPEN);
			assertFalse(TargetSelector.learn(grid, planes, hit), "the block that was hit says nothing");
			MiningPattern.plane(top.pos(), MiningPattern.axis(kind, steep, Direction.UP)).forEach(p -> grid.set(p.getX(), p.getY(), p.getZ(), Cell.OPEN));
			assertTrue(TargetSelector.learn(grid, planes, hit));
			assertEquals(kind == Plane.FACING ? Set.of(Plane.FACING) : Set.of(Plane.FACE, Plane.LOOK), planes);
		}
	}
}
