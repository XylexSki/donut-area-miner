package dev.areaminer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.areaminer.world.Area;
import dev.areaminer.world.Selection;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

class SelectionTest {
	private static final BlockPos A = new BlockPos(5, 102, -5);
	private static final BlockPos B = new BlockPos(-5, 100, 5);
	private final Selection selection = new Selection();

	@Test
	void anyTwoCornersMakeTheBoxBetweenThem() {
		assertEquals(List.of("Position 1 set to 5, 102, -5.", "Now right-click a block to set position 2."), selection.set(1, A, Level.OVERWORLD));
		assertNull(selection.area(Level.OVERWORLD));
		assertEquals(new Area(A, A), selection.outline(Level.OVERWORLD));
		assertEquals("Position 2 is not set yet", selection.problem(Level.OVERWORLD));

		assertEquals(List.of("Position 2 set to -5, 100, 5.", "Selection complete: 11 x 3 x 11 (363 blocks)."), selection.set(2, B, Level.OVERWORLD));
		assertEquals(new Area(new BlockPos(-5, 100, -5), new BlockPos(5, 102, 5)), selection.area(Level.OVERWORLD));
		assertNull(selection.problem(Level.OVERWORLD));
	}

	@Test
	void cornersCanBeSetInEitherOrderAndMovedLater() {
		assertEquals("Now left-click a block to set position 1.", selection.set(2, B, Level.OVERWORLD).getLast());
		assertEquals("Position 1 is not set yet", selection.problem(Level.OVERWORLD));
		selection.set(1, A, Level.OVERWORLD);
		assertEquals(List.of("Position 1 is already set there."), selection.set(1, A, Level.OVERWORLD));
		assertEquals(List.of("Position 1 set to " + B.toShortString() + ".", "Selection complete: 1 x 1 x 1 (1 block).",
				"It is 1 block high. Start on top of it to mine 3 blocks deep."), selection.set(1, B, Level.OVERWORLD));
		assertEquals(new Area(B, B), selection.area(Level.OVERWORLD));
	}

	@Test
	void bothCornersMustBeInOneWorld() {
		selection.set(1, A, Level.OVERWORLD);
		selection.set(2, B, Level.OVERWORLD);
		assertNull(selection.area(Level.NETHER));
		assertNull(selection.outline(Level.NETHER));
		assertEquals("Your selection is in another world", selection.problem(Level.NETHER));

		assertEquals(List.of("Your selection in the other world was cleared.", "Position 2 set to -5, 100, 5.", "Now left-click a block to set position 1."),
				selection.set(2, B, Level.NETHER));
		assertNull(selection.area(Level.NETHER), "the old corner must not count");
		assertNull(selection.area(Level.OVERWORLD));
	}

	@Test
	void hugeSelectionsAreAllowedButNotMined() {
		selection.set(1, new BlockPos(-3_000_000, -64, -3_000_000), Level.OVERWORLD);
		String complete = selection.set(2, new BlockPos(3_000_000, 319, 3_000_000), Level.OVERWORLD).getLast();
		assertTrue(complete.endsWith("Too large to mine, the limit is 4,000,000 blocks."), complete);
		assertEquals(6_000_001L * 384 * 6_000_001L, selection.area(Level.OVERWORLD).blocks(), "must not overflow");
		assertEquals("Too large to mine, the limit is 4,000,000 blocks", selection.problem(Level.OVERWORLD));
	}

	@Test
	void clearForgetsBothCorners() {
		selection.set(1, A, Level.OVERWORLD);
		selection.set(2, B, Level.OVERWORLD);
		selection.clear();
		assertNull(selection.outline(Level.OVERWORLD));
		assertEquals("Select an area with a wooden hoe first", selection.problem(Level.OVERWORLD));
		assertEquals(2, selection.set(1, A, Level.NETHER).size(), "nothing left to report as cleared");
	}

	@Test
	void nearKeepsOnlyThePartAroundThePlayer() {
		Area area = Area.between(A, B);
		assertEquals(new Area(new BlockPos(3, 100, -5), new BlockPos(5, 102, 5)), area.near(new BlockPos(13, 100, 0), 10));
		assertEquals(area, area.near(BlockPos.containing(0, 100, 0), 24));
		assertFalse(area.contains(new BlockPos(6, 100, 0)));
	}
}
