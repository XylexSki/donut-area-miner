package dev.areaminer.nav;

import dev.areaminer.config.Config.ToolMode;
import dev.areaminer.mining.Target;
import dev.areaminer.mining.TargetSelector;
import dev.areaminer.world.Area;
import dev.areaminer.world.Cell;
import dev.areaminer.world.Grid;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Direction.Axis;
import net.minecraft.world.phys.Vec3;

/**
 * Mines an area in lanes: up one lane, across, down the next. A layer is up to three blocks high, the height of the 3x3.
 * The next layer starts where the last one ended: place a block at the edge, break it, walk down, break another.
 * Columns count from the first lane's side and rows from the near edge, both starting at 1.
 */
public final class LaneRoute {
	public enum Kind { MINE, WALK, PLACE, WAIT }

	/**
	 * @param target the block to hit, only for MINE
	 * @param look the rock to face while walking there, or null
	 */
	public record Move(Kind kind, BlockPos pos, Target target, Vec3 look, String status) {
	}

	/** Stand on {@code feet}, look along {@code facing} and clear {@code slice}. */
	private record Stop(BlockPos feet, Direction facing, Area slice) {
	}

	private static final int SPACING = 2;
	/** Side of the block pattern that one hit clears. */
	private static final int TOOL = 3;
	private static final int MAX_MISSES = 8;
	private static final int MAX_TRIES = 30;
	private static final int PATIENCE = 20;
	private static final int MAX_PLACES = 2;
	private static final int STOPS_PER_TICK = 2000;

	private final Area area;
	private final Direction forward;
	private final Direction side;
	private final BlockPos corner;
	private final int length;
	private final int width;
	private final int lanes;
	private final int layers;
	private int layer;
	private int lane;
	private int step;
	/** True once the lanes of this layer are finished or given up. */
	private boolean over;
	/** True while the player still has to get down to the floor of this layer. */
	private boolean descending;
	private boolean broken;
	/** Rows between the edge and the spot where this layer is opened. */
	private int entry;
	private int misses;
	private int tries;
	private int places;
	/** Ticks left to see whether breaking the placed block opened the edge. */
	private int patience = PATIENCE;

	/** Starts at the corner nearest to {@code feet}, with lanes running the way the player looks. The area must be 2 or more high. */
	public LaneRoute(Area area, BlockPos feet, Direction facing) {
		this.area = area;
		Axis across = facing.getAxis() == Axis.X ? Axis.Z : Axis.X;
		forward = inward(facing.getAxis(), feet);
		side = inward(across, feet);
		corner = new BlockPos(edge(Axis.X), area.min().getY(), edge(Axis.Z));
		length = area.size(facing.getAxis());
		width = area.size(across);
		lanes = Math.max(1, width / SPACING);
		layers = Math.ceilDiv(area.size(Axis.Y), TOOL);
	}

	private Direction inward(Axis axis, BlockPos feet) {
		boolean nearMin = 2 * feet.get(axis) <= area.min().get(axis) + area.max().get(axis);
		return Direction.fromAxisAndDirection(axis, nearMin ? Direction.AxisDirection.POSITIVE : Direction.AxisDirection.NEGATIVE);
	}

	private int edge(Axis axis) {
		Direction inward = axis == forward.getAxis() ? forward : side;
		return (inward.getAxisDirection() == Direction.AxisDirection.POSITIVE ? area.min() : area.max()).get(axis);
	}

	/**
	 * @param selector set to {@link #layer}
	 * @return the next thing to do, or null when the lanes of this layer are done and leftovers can be taken in any order
	 */
	public Move next(TargetSelector selector, Vec3 eye, BlockPos feet, boolean canPlace) {
		Stop stop = stop();
		for (int i = 0; stop != null && cleared(selector.grid(), stop.slice); i++) {
			if (i == STOPS_PER_TICK) {
				return new Move(Kind.WAIT, feet, null, null, "Looking for blocks");
			}
			// Hits reach ahead, so walk up to a turn that is already clear instead of cutting the corner.
			int left = distance(stop, feet);
			if (turning() && left > 0 && left <= TOOL) {
				return walk(stop.feet, "Walking the lane");
			}
			advance();
			stop = stop();
		}
		if (stop == null) {
			return null;
		}
		descending &= feet.getY() > floor(layer);
		if (descending) {
			return descend(selector, eye, feet, canPlace);
		}
		// On the lane, up to two blocks early. One past the stop happens when a layer is entered from above.
		int distance = distance(stop, feet);
		if (distance >= -1 && distance < TOOL) {
			Target target = null;
			if (selector.mode() == ToolMode.AREA_3X3) {
				// Middle row first: a 3x3 around a lower block would take the floor with it.
				Area middle = new Area(stop.slice.min().atY(feet.getY() + 1), stop.slice.max().atY(feet.getY() + 1));
				target = selector.select(eye, feet, stop.facing, middle);
			}
			if (target == null) {
				target = selector.select(eye, feet, stop.facing, stop.slice);
			}
			if (target != null) {
				misses = 0;
				return new Move(Kind.MINE, target.pos(), target, null, "Mining");
			}
		}
		return new Move(Kind.WALK, stop.feet, null, Vec3.atCenterOf(stop.feet.relative(stop.facing).above()), "Walking the lane");
	}

	/** Call when the last move cannot be done, or when it leads to where the player already stands. */
	public void failed(BlockPos feet) {
		if (feet.getY() > floor(layer)) {
			if (descending) {
				// A cave below or a deep pit. Dig in further along the lane, then at the next lanes.
				openAt(entry + TOOL);
				if (entry >= length) {
					openAt(0);
					over = ++lane == lanes;
				}
				step = Math.max(0, entry - (lane == 0 ? 0 : 2));
			}
			// The first layer may be open from the side, so entering from above is the second choice there.
			descending = true;
		} else if (++misses > MAX_MISSES) {
			over = true;
		} else {
			advance();
		}
	}

	/** @return false when this was the last layer */
	public boolean nextLayer() {
		layer++;
		lane = 0;
		step = 0;
		misses = 0;
		over = false;
		descending = true;
		openAt(0);
		return layer < layers;
	}

	private void openAt(int row) {
		entry = row;
		tries = 0;
		places = 0;
		patience = PATIENCE;
		broken = false;
	}

	/** The layer being mined. */
	public Area layer() {
		return new Area(area.min().atY(floor(layer)), area.max().atY(top()));
	}

	/** Where the rest of this layer's route turns, for drawing. */
	public List<BlockPos> corners() {
		List<BlockPos> out = new ArrayList<>();
		for (int i = lane; i < lanes && !over; i++) {
			out.add(cell(column(i), from(i), floor(layer)));
			out.add(cell(column(i), to(i), floor(layer)));
		}
		return out;
	}

	/** From the layer above: open the edge with a placed block, walk down and dig until the floor of this layer is reached. */
	private Move descend(TargetSelector selector, Vec3 eye, BlockPos feet, boolean canPlace) {
		Direction in = up(lane) ? forward : forward.getOpposite();
		BlockPos gate = gate();
		BlockPos hole = gate.below();
		if (feet.atY(gate.getY()).equals(gate) && feet.getY() <= top()) {
			if (selector.grid().at(feet.below()).passable() && tries++ < MAX_TRIES) {
				// With lag the ground is gone a moment before the player falls.
				return new Move(Kind.WAIT, feet, null, null, "Walking to the next layer");
			}
			return hit(selector.select(eye, feet, Direction.DOWN, row(feet.below())), feet, "Breaking another block");
		}
		if (selector.grid().at(hole).passable()) {
			while (hole.getY() > floor(layer) && !selector.grid().at(hole.below()).floor()) {
				hole = hole.below();
			}
			return walk(hole, "Walking to the next layer");
		}
		boolean blocked = !selector.grid().at(gate).passable();
		boolean place = canPlace && !broken && places < MAX_PLACES && entry < length - 1;
		// Some tools go by the look direction: far enough away to hit the placed block level, close enough to dig straight down.
		BlockPos stand = gate.relative(in, Math.min(blocked || place ? 3 : 1, length - 1 - entry));
		if (broken && !blocked && patience-- > 0) {
			return new Move(Kind.WAIT, feet, null, null, "Breaking the placed block");
		}
		if (!feet.equals(stand)) {
			return walk(stand, "Walking to the edge");
		}
		if (blocked) {
			broken = true;
			Target placed = selector.look(eye, gate, in.getOpposite());
			return hit(placed != null && selector.safe(eye, feet, placed) ? placed : null, feet, "Breaking the placed block");
		}
		if (place) {
			places++;
			return new Move(Kind.PLACE, gate, null, null, "Placing a block");
		}
		// No block to place, or the tool broke only that one.
		return hit(selector.select(eye, feet, Direction.DOWN, row(hole)), feet, "Opening the next layer");
	}

	/** Without a target, or after too many hits, this leads nowhere and so counts as failed. */
	private Move hit(Target target, BlockPos feet, String status) {
		return target == null || tries++ > MAX_TRIES ? walk(feet, status) : new Move(Kind.MINE, target.pos(), target, null, status);
	}

	private static Move walk(BlockPos pos, String status) {
		return new Move(Kind.WALK, pos, null, null, status);
	}

	/** The spot on top of this layer where it is opened: the start of the first lane if possible. */
	private BlockPos gate() {
		return cell(column(lane), up(lane) ? 1 + entry : length - entry, top() + 1);
	}

	/** Blocks still to walk straight ahead, or a large number when the player is not on that line. */
	private static int distance(Stop stop, BlockPos feet) {
		int along = stop.feet.subtract(feet).get(stop.facing.getAxis()) * stop.facing.getAxisDirection().getStep();
		return stop.feet.equals(feet.relative(stop.facing, along)) ? along : Integer.MAX_VALUE;
	}

	// shortcut: chunks that are not loaded count as cleared and are left for the nearest-block pass, wait for them if lanes get longer than the view distance.
	private static boolean cleared(Grid grid, Area slice) {
		for (BlockPos pos : BlockPos.betweenClosed(slice.min(), slice.max())) {
			if (grid.at(pos) == Cell.MINE) {
				return false;
			}
		}
		return true;
	}

	/** True at the last stop before the route changes direction. */
	private boolean turning() {
		int run = Math.abs(to(lane) - from(lane));
		return step == run && lane + 1 < lanes || step == run + 1 + SPACING;
	}

	private void advance() {
		step++;
		if (stop() == null) {
			step = 0;
			over = ++lane == lanes;
		}
	}

	/** One lane is a run along it, then the way across to the next one. Null past the end. */
	private Stop stop() {
		if (over) {
			return null;
		}
		int run = Math.abs(to(lane) - from(lane));
		if (step <= run) {
			int row = from(lane) + (up(lane) ? step : -step);
			return stop(column(lane), row, up(lane) ? forward : forward.getOpposite());
		}
		int across = step - run - 1;
		if (lane + 1 == lanes || across > SPACING) {
			return null;
		}
		int direction = Integer.signum(column(lane + 1) - column(lane));
		return stop(column(lane) + direction * across, to(lane), direction > 0 ? side : side.getOpposite());
	}

	private Stop stop(int column, int row, Direction facing) {
		BlockPos feet = cell(column, row, floor(layer));
		BlockPos ahead = feet.relative(facing);
		Direction left = facing.getCounterClockWise();
		Area slice = Area.between(ahead.relative(left), ahead.relative(left, -1).above(TOOL - 1));
		return new Stop(feet, facing, slice.clip(layer()));
	}

	/** Three blocks across the lane. */
	private Area row(BlockPos middle) {
		return Area.between(middle.relative(side), middle.relative(side, -1)).clip(area);
	}

	/** Layers and lanes alternate, so each lane starts where the one before it ended. */
	private boolean up(int lane) {
		return ((layer * lanes + lane) & 1) == 0;
	}

	/** An odd width leaves one block on both sides of the first lane, an even one starts at the edge. */
	private int column(int lane) {
		int index = (layer & 1) == 0 ? lane : lanes - 1 - lane;
		return (width > 1 ? 1 + width % 2 : 1) + index * SPACING;
	}

	/** The row to come from: outside the area for the first lane, else the row used to cross over. */
	private int from(int lane) {
		return lane == 0 ? up(lane) ? 0 : length + 1 : turn(!up(lane));
	}

	private int to(int lane) {
		return turn(up(lane));
	}

	/** Lanes turn one block before the edge, because the 3x3 reaches the last row from there. */
	private int turn(boolean far) {
		return length <= TOOL ? (length + 1) / 2 : far ? length - 1 : 2;
	}

	/** Heights are spread evenly, because a layer of one block cannot be mined without breaking the floor. */
	private int floor(int layer) {
		return area.min().getY() + area.size(Axis.Y) * (layers - 1 - layer) / layers;
	}

	private int top() {
		return layer == 0 ? area.max().getY() : floor(layer - 1) - 1;
	}

	private BlockPos cell(int column, int row, int y) {
		return corner.atY(y).relative(side, column - 1).relative(forward, row - 1);
	}
}
