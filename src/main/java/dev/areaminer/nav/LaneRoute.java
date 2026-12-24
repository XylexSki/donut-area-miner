package dev.areaminer.nav;

import dev.areaminer.config.Config.ToolMode;
import dev.areaminer.mining.Target;
import dev.areaminer.mining.TargetSelector;
import dev.areaminer.world.Area;
import dev.areaminer.world.Cell;
import dev.areaminer.world.Grid;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Direction.Axis;
import net.minecraft.world.phys.Vec3;

/**
 * Mines an area in lanes: up one lane, across, down the next. A layer is up to three blocks high, the height of the 3x3.
 * Where the middle of a 3x3 is missing, a block is placed there and broken, so every hit stays on the lane.
 * The next layer starts where the last one ended: place a block at the edge and break it, which takes the block below along.
 * Then break the one under that and walk down. With an upright 3x3 this opens exactly the first row of the layer.
 * Columns count from the first lane's side and rows from the near edge, both starting at 1.
 */
public final class LaneRoute {
	/** DROP is a walk that ends with a step down into the opening, up to {@link #TOOL} deep. That does not hurt. */
	public enum Kind { MINE, WALK, DROP, PLACE, WAIT }

	/**
	 * @param pos where to go, for MINE while mining
	 * @param target the block to hit, only for MINE
	 * @param look the rock to face while walking there, or null
	 */
	public record Move(Kind kind, BlockPos pos, Target target, Vec3 look, String status) {
	}

	/** Stand on {@code feet}, look along {@code facing} and clear {@code slice}. */
	private record Stop(BlockPos feet, Direction facing, Area slice) {
	}

	/** Side of the block pattern that one hit clears. */
	public static final int TOOL = 3;
	private static final int MAX_TRIES = 30;
	private static final int MAX_PLACES = 2;
	/** Tries that placing a block in the middle counts for, so a server that refuses it is asked four times. */
	private static final int PLACE_TRIES = 10;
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
	/** True past the last stop of this layer. */
	private boolean over;
	/** The stop the last move was for. */
	private Stop aim;
	/** Stops where nothing could be hit. */
	private final Set<Stop> dead = new HashSet<>();
	/** Stops there was no way to. */
	private final Set<Stop> blocked = new HashSet<>();
	/** Empty middles that got a block, and how often each was tried. */
	private final Map<BlockPos, Integer> filled = new HashMap<>();
	/** True when stops were passed over that may be in reach later. */
	private boolean skipped;
	/** True when something was hit since the route last started over. */
	private boolean changed;
	/** True when no lane can be entered from above. */
	private boolean closed;
	/** True while the player still has to get down to the floor of this layer. */
	private boolean descending;
	/** True when this layer is entered from above, so that its lanes start inside. */
	private boolean above;
	private boolean broken;
	/** Rows between the edge and the row where this layer is opened. */
	private int entry;
	private int tries;
	private int places;
	/** True once {@link #entry} has been checked for this layer. */
	private boolean chosen;
	/** Rows left behind the opening. They come first, facing back. */
	private int back;

	/** Starts at the corner nearest to {@code feet}, with lanes running the way the player looks. The area must be 2 or more high. */
	public LaneRoute(Area area, BlockPos feet, Direction facing) {
		this.area = area;
		Axis along = facing.getAxis();
		Axis across = along == Axis.X ? Axis.Z : Axis.X;
		if (area.size(along) < TOOL && area.size(across) >= TOOL) {
			// Crossing over needs three rows, so rather have one long lane than many that are too short.
			Axis swap = along;
			along = across;
			across = swap;
		}
		forward = inward(along, feet);
		side = inward(across, feet);
		corner = new BlockPos(edge(Axis.X), area.min().getY(), edge(Axis.Z));
		length = area.size(along);
		width = area.size(across);
		// The middle of the next lane must still be there, so they are two or three apart. Four wide leaves one column for later.
		lanes = Math.max(1, Math.min(Math.ceilDiv(width, TOOL), (width - 1) / 2));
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
	 * @param selector set to {@link #rest}. Its grid may already leave out blocks that are about to go
	 * @param world the blocks that are really there. Only this decides that a part is done
	 * @return the next thing to do, or null when no lane can go on. Then hit any block and ask again. When there is none, the layer is done
	 */
	public Move next(TargetSelector selector, Grid world, Vec3 eye, BlockPos feet, boolean canPlace) {
		descending &= feet.getY() > (closed ? top() : floor(layer));
		if (!descending) {
			Stop stop = seek(world, selector.grid(), feet);
			if (stop == null && skipped && changed) {
				rewind();
				stop = seek(world, selector.grid(), feet);
			}
			if (stop != null) {
				return ahead(() -> mine(selector, eye, feet, canPlace));
			}
			if (!skipped || feet.getY() <= top()) {
				return null;
			}
			rewind();
			descending = above = true;
		}
		return closed || seek(world, null, feet) == null ? null : descend(selector, eye, feet, canPlace);
	}

	/** Runs something that moves along the route, then goes back to where it was. */
	private <T> T ahead(Supplier<T> look) {
		int oldLane = lane;
		int oldStep = step;
		int oldBack = back;
		try {
			return look.get();
		} finally {
			lane = oldLane;
			step = oldStep;
			back = oldBack;
			over = false;
		}
	}

	/** Call after every hit. What was in the way of a lane may be gone now. */
	public void changed() {
		changed = true;
	}

	/** Back to the first lane, for the stops that were passed over. */
	private void rewind() {
		lane = 0;
		step = 0;
		back = 0;
		over = false;
		skipped = false;
		changed = false;
		blocked.clear();
	}

	private Move mine(TargetSelector selector, Vec3 eye, BlockPos feet, boolean canPlace) {
		Stop stop = seek(selector.grid(), selector.grid(), feet);
		if (stop == null) {
			return waiting(feet, "Mining");
		}
		if (done(selector.grid(), stop, feet) || !open(selector.grid(), stop, feet)) {
			return waiting(feet, "Looking for blocks"); // goes on next tick
		}
		aim = stop;
		if (cleared(selector.grid(), stop.slice)) {
			return walk(stop.feet, "Walking the lane");
		}
		Move onward = new Move(Kind.WALK, stop.feet, null, Vec3.atCenterOf(stop.feet.relative(stop.facing).above()), "Walking the lane");
		if (near(stop, feet)) {
			Target target = null;
			if (selector.mode() == ToolMode.AREA_3X3) {
				// Straight ahead clears the whole slice in one hit. Anything else would spoil the next lane.
				BlockPos middle = stop.feet.relative(stop.facing).above();
				if (stop.slice.contains(middle) && (filled.containsKey(middle) || canPlace)) {
					Move fill = fill(selector, eye, feet, stop, middle, onward);
					if (fill != null) {
						return fill;
					}
				}
				target = selector.select(eye, feet, stop.facing, new Area(middle, middle).clip(stop.slice));
			}
			if (target == null) {
				target = selector.select(eye, feet, stop.facing, stop.slice);
			}
			if (target != null) {
				return new Move(Kind.MINE, stop.feet, target, null, "Mining");
			}
		}
		return onward;
	}

	/**
	 * Hitting any other block of the slice would take blocks of the next lane along, which then has no middle either. So put one there and break it.
	 * A hit above or below the middle stays in the lane too, so that comes first when it is enough.
	 * @return null when that is not needed or not possible
	 */
	private Move fill(TargetSelector selector, Vec3 eye, BlockPos feet, Stop stop, BlockPos middle, Move onward) {
		Grid grid = selector.grid();
		boolean placed = filled.containsKey(middle) && grid.at(middle).floor();
		if (!placed && grid.at(middle) != Cell.OPEN || filled.getOrDefault(middle, 0) > MAX_TRIES) {
			return null;
		}
		if (placed) {
			Target target = allowed(selector, eye, feet, middle, stop.facing);
			filled.merge(middle, 1, Integer::sum);
			return target == null ? null : new Move(Kind.MINE, stop.feet, target, null, "Breaking the placed block");
		}
		Target target = new Target(middle, stop.facing.getOpposite(), Vec3.atCenterOf(middle).relative(stop.facing, -0.5));
		for (int up : new int[] {1, -1}) {
			BlockPos pos = middle.above(up);
			Target direct = stop.slice.contains(pos) && grid.at(pos) == Cell.MINE ? allowed(selector, eye, feet, pos, stop.facing) : null;
			if (direct != null && finishes(selector, direct.point().subtract(eye), direct, stop.slice)) {
				return new Move(Kind.MINE, stop.feet, direct, null, "Mining");
			}
		}
		int distance = distance(stop, feet);
		if (distance < 0 || !selector.safe(target.point().subtract(eye), feet, target)) {
			return null;
		}
		if (holds(selector, eye, middle)) {
			filled.merge(middle, PLACE_TRIES, Integer::sum);
			return new Move(Kind.PLACE, middle, null, null, "Placing a block");
		}
		return distance > 0 && standable(grid, stop.feet) ? onward : null;
	}

	/** True when this one hit takes all that is left of the slice, whichever kind of tool it is. */
	private static boolean finishes(TargetSelector selector, Vec3 look, Target target, Area slice) {
		Set<BlockPos> breaks = selector.breaks(look, target);
		return breaks.size() == TOOL * TOOL && BlockPos.betweenClosedStream(slice.min(), slice.max()).allMatch(pos -> selector.grid().at(pos) != Cell.MINE || breaks.contains(pos));
	}

	/** True when the player sees a block next to {@code pos} to place another one against. */
	private static boolean holds(TargetSelector selector, Vec3 eye, BlockPos pos) {
		for (Direction side : Direction.values()) {
			BlockPos next = pos.relative(side);
			Direction face = side.getOpposite();
			if (selector.grid().at(next).floor() && TargetSelector.aimPoints(next, face).stream().anyMatch(point -> eye.distanceTo(point) <= selector.reach()
					&& eye.subtract(point).dot(Vec3.atLowerCornerOf(face.getUnitVec3i())) > 0.1 && selector.grid().sees(eye, point, face, next))) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Goes on to the next stop with something to mine, or to a corner that has not been reached yet.
	 * @param walkable where the player can go, to pass over stops that are still inside the rock. Null to keep those
	 */
	private Stop seek(Grid grid, Grid walkable, BlockPos feet) {
		Stop stop = stop();
		for (int i = 0; i < STOPS_PER_TICK && stop != null; i++) {
			if (!done(grid, stop, feet)) {
				if (walkable == null || open(walkable, stop, feet)) {
					break;
				}
				skipped = true;
			}
			advance();
			stop = stop();
		}
		return stop;
	}

	private boolean done(Grid grid, Stop stop, BlockPos feet) {
		return dead.contains(stop) || cleared(grid, stop.slice) && !corner(stop, feet);
	}

	private boolean open(Grid grid, Stop stop, BlockPos feet) {
		return !blocked.contains(stop) && (near(stop, feet) || roomy(grid, stop.feet));
	}

	/** On the lane, up to two blocks early. One past the stop happens when a layer is entered from above. */
	private static boolean near(Stop stop, BlockPos feet) {
		int distance = distance(stop, feet);
		return distance >= -1 && distance < TOOL;
	}

	private static boolean roomy(Grid grid, BlockPos feet) {
		return grid.at(feet).passable() && grid.at(feet.above()).passable();
	}

	/** Hits reach ahead, so walk up to a turn that is already clear instead of cutting the corner. */
	private boolean corner(Stop stop, BlockPos feet) {
		int left = distance(stop, feet);
		return turning() && left > 0 && left <= TOOL;
	}

	/**
	 * Call when the last move cannot be done, or when it leads to where the player already stands.
	 * @param reachable the spots there is a way to
	 */
	public void failed(BlockPos feet, Grid grid, Predicate<BlockPos> reachable) {
		if (descending) {
			// A cave below or a deep pit. Dig in further along the lane, then at the next lanes.
			openAt(entry + TOOL);
			if (entry >= length) {
				openAt(0);
				closed = lane + 1 == lanes;
				lane = closed ? 0 : lane + 1;
				skipped = true;
			}
			step = 0;
		} else if (feet.getY() > top()) {
			// The first layer may be open from the side, so entering from above is the second choice there.
			rewind();
			descending = above = true;
		} else if (feet.equals(aim.feet)) {
			dead.add(aim);
		} else {
			blocked.add(aim);
			ahead(() -> {
				for (Stop stop = stop(); stop != null; advance(), stop = stop()) {
					if (roomy(grid, stop.feet) && !reachable.test(stop.feet)) {
						blocked.add(stop);
					}
				}
				return null;
			});
		}
	}

	/** @return false when this was the last layer */
	public boolean nextLayer() {
		layer++;
		rewind();
		dead.clear();
		filled.clear();
		closed = false;
		descending = above = true;
		openAt(0);
		return layer < layers;
	}

	private void openAt(int row) {
		entry = row;
		tries = 0;
		places = 0;
		broken = false;
		chosen = false;
		back = 0;
	}

	/** The layer being mined. */
	public Area layer() {
		return new Area(area.min().atY(floor(layer)), area.max().atY(top()));
	}

	/** This layer and whatever is left above it. Nothing below is touched before its turn. */
	public Area rest() {
		return new Area(area.min().atY(floor(layer)), area.max());
	}

	/** Where to look for what the lanes left behind: this layer and the floor of the one above. Going through all of {@link #rest} every time takes too long in a tall area. */
	public Area scope() {
		return new Area(rest().min(), area.max().atY(Math.min(area.max().getY(), top() + 1)));
	}

	/** What has to go before the next layer. Blocks on the floor can wait, they are easy to hit from below. */
	public Area now() {
		return layer < layers - 1 ? new Area(scope().min().above(), scope().max()) : scope();
	}

	public String progress() {
		return "Layer " + (layer + 1) + " of " + layers + ", lane " + Math.min(lane + 1, lanes) + " of " + lanes;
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

	/** From the layer above: open one row down to the floor of this layer, breaking nothing that does not belong to it, and walk in. */
	private Move descend(TargetSelector selector, Vec3 eye, BlockPos feet, boolean canPlace) {
		Grid grid = selector.grid();
		double height = eye.y - feet.getY();
		// Hitting the top of a layer takes the block under it too, which is one too few for three. The placed block shifts the 3x3 up by one.
		boolean trick = canPlace && top() - floor(layer) + 1 == TOOL;
		if (!chosen) {
			chosen = true;
			while (entry < length && !fits(selector, height, trick)) {
				entry++;
			}
			back = entry;
		}
		if (entry >= length) {
			return walk(feet, "Walking to the edge");
		}
		BlockPos gate = gate();
		if (feet.getY() <= top()) {
			// A tool that cuts flat takes the ground around the opening along.
			BlockPos opening = gate.atY(feet.getY());
			if (feet.equals(opening)) {
				return dig(selector, eye, feet);
			}
			if (standable(grid, opening)) {
				return walk(opening, "Walking to the next layer");
			}
		}
		BlockPos stand = gate.relative(in());
		if (!grid.at(gate).passable()) {
			BlockPos away = gate.relative(in(), 2);
			if (!feet.equals(away)) {
				return walk(away, gate, "Walking to the edge");
			}
			broken = true;
			return hit(allowed(selector, eye, feet, gate, in().getOpposite()), feet, "Breaking the placed block");
		}
		BlockPos ground = ground(grid, gate);
		if (ground.getY() == top()) {
			if (trick && !broken && places < MAX_PLACES) {
				BlockPos away = gate.relative(in(), 2);
				if (!feet.equals(away)) {
					return walk(away, gate, "Walking to the edge");
				}
				places++;
				return new Move(Kind.PLACE, gate, null, null, "Placing a block");
			}
			return feet.equals(stand) ? hit(allowed(selector, eye, feet, ground, Direction.DOWN), feet, "Opening the next layer") : walk(stand, gate, "Walking to the edge");
		}
		boolean there = feet.equals(stand);
		Target next = ground.getY() < floor(layer) ? null : allowed(selector, there ? eye : Vec3.atBottomCenterOf(stand).add(0, height, 0), stand, ground, Direction.DOWN);
		if (next != null) {
			return there ? hit(next, feet, "Breaking another block") : walk(stand, ground.above(), "Walking to the next layer");
		}
		return drop(ground.above());
	}

	/** Part of the way down, because the tool cuts flat or there was no block to place. */
	private Move dig(TargetSelector selector, Vec3 eye, BlockPos feet) {
		if (selector.grid().at(feet.below()).passable() && tries++ < MAX_TRIES) {
			return waiting(feet, "Walking to the next layer"); // about to fall
		}
		Target target = selector.select(eye, feet, Direction.DOWN, row(feet.below()));
		if (target == null) {
			// The block below cannot be hit without breaking into the next layer. Go on in front.
			BlockPos ahead = feet.relative(in()).atY(floor(layer));
			if (selector.grid().at(ahead).passable() && selector.grid().at(ahead.above()).passable()) {
				return drop(ahead);
			}
			target = selector.select(eye, feet, in(), row(ahead.above()));
		}
		return hit(target, feet, "Breaking another block");
	}

	/** True when this layer can be opened at the current entry without breaking anything else. */
	private boolean fits(TargetSelector selector, double height, boolean trick) {
		BlockPos gate = gate();
		BlockPos stand = gate.relative(in());
		if (!standable(selector.grid(), stand) || trick && !standable(selector.grid(), stand.relative(in()))) {
			return false;
		}
		if (!selector.grid().at(gate.atY(floor(layer) - 1)).floor()) {
			return false; // a cave below
		}
		BlockPos ground = ground(selector.grid(), gate);
		if (trick && ground.getY() == top()) {
			Direction out = in().getOpposite();
			if (!selector.safe(Vec3.atLowerCornerOf(out.getUnitVec3i()), gate.relative(in(), 2), new Target(gate, in(), Vec3.atCenterOf(gate)))) {
				return false;
			}
			ground = ground(selector.grid(), ground);
		}
		if (ground.getY() < floor(layer)) {
			return true;
		}
		Target target = new Target(ground, Direction.UP, Vec3.atCenterOf(ground).add(0, 0.5, 0));
		return selector.safe(target.point().subtract(Vec3.atBottomCenterOf(stand).add(0, height, 0)), stand, target);
	}

	private static boolean standable(Grid grid, BlockPos feet) {
		return roomy(grid, feet) && grid.at(feet.below()).floor();
	}

	/** The first block below {@code pos} that is in the way, or the one under this layer. */
	private BlockPos ground(Grid grid, BlockPos pos) {
		BlockPos ground = pos.below();
		while (ground.getY() >= floor(layer) && grid.at(ground).passable()) {
			ground = ground.below();
		}
		return ground;
	}

	private static Target allowed(TargetSelector selector, Vec3 eye, BlockPos feet, BlockPos pos, Direction facing) {
		Target target = selector.look(eye, pos, facing);
		return target != null && selector.safe(target.point().subtract(eye), feet, target) ? target : null;
	}

	private Direction in() {
		return up(lane) ? forward : forward.getOpposite();
	}

	/** Without a target, or after too many hits, this leads nowhere and so counts as failed. */
	private Move hit(Target target, BlockPos feet, String status) {
		return target == null || tries++ > MAX_TRIES ? walk(feet, status) : new Move(Kind.MINE, feet, target, null, status);
	}

	/** @param next what comes after the walk, to look there already */
	private static Move walk(BlockPos pos, BlockPos next, String status) {
		return new Move(Kind.WALK, pos, null, Vec3.atBottomCenterOf(next), status);
	}

	private static Move drop(BlockPos pos) {
		return new Move(Kind.DROP, pos, null, null, "Walking to the next layer");
	}

	private static Move waiting(BlockPos feet, String status) {
		return new Move(Kind.WAIT, feet, null, null, status);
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
		return back == 0 && lane + 1 < lanes && (step == run || step == run + 1 + Math.abs(column(lane + 1) - column(lane)));
	}

	private void advance() {
		if (back > 0) {
			back--;
			return;
		}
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
		if (back > 0) {
			return stop(column(lane), up(lane) ? back + 1 : length - back, in().getOpposite());
		}
		int run = Math.abs(to(lane) - from(lane));
		if (step <= run) {
			return stop(column(lane), from(lane) + (up(lane) ? step : -step), in());
		}
		int across = step - run - 1;
		if (lane + 1 == lanes || across > Math.abs(column(lane + 1) - column(lane))) {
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

	/** Lanes run along the middle of three blocks. They are spread evenly, so the first and the last one end at the edge. */
	private int column(int lane) {
		int index = (layer & 1) == 0 ? lane : lanes - 1 - lane;
		return width < TOOL ? 1 : 2 + index * (width - TOOL) / Math.max(1, lanes - 1);
	}

	/** The row to come from: the edge for the first lane, or outside the area when walking in from there, else the row used to cross over. */
	private int from(int lane) {
		int edge = above ? 1 : 0;
		return lane == 0 ? up(lane) ? edge : length + 1 - edge : turn(!up(lane));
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
