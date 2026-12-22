package dev.areaminer.nav;

import dev.areaminer.mining.Target;
import dev.areaminer.mining.TargetSelector;
import dev.areaminer.world.Area;
import dev.areaminer.world.Cell;
import dev.areaminer.world.Grid;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

/**
 * Finds the cheapest walk to a spot from which a block can be mined. Works in small time slices
 * so a large cave never freezes the game.
 */
public final class PathSearch {
	public enum State { RUNNING, FOUND, NONE }

	/** @param place support block needed before stepping here, or null */
	public record Step(BlockPos pos, BlockPos place) {
	}

	/** @param blocked positions that recently failed */
	public record Rules(int maxDrop, int hazardDistance, boolean canPlace, double eyeHeight, Predicate<BlockPos> blocked) {
	}

	private record Node(BlockPos pos, BlockPos place, Node parent, double cost) {
	}

	/** How far outside the area the player may stand, so blocks at its edge can be mined from outside. */
	public static final int MARGIN = 5;
	private static final double PLACE_COST = 6;

	private final Grid grid;
	private final Area within;
	private final Area walkable;
	private final TargetSelector selector;
	private final Rules rules;
	private final Iterator<BlockPos> scan;
	private final List<BlockPos> exposed = new ArrayList<>();
	private final PriorityQueue<Node> queue = new PriorityQueue<>((a, b) -> Double.compare(a.cost, b.cost));
	private final Map<BlockPos, Double> best = new HashMap<>();
	private final BlockPos destination;
	private final boolean patching;
	private int remaining;
	private Node goal;
	private Target target;

	/** @param within the part of the selector's area to search for blocks */
	public PathSearch(TargetSelector selector, Area within, BlockPos start, Rules rules) {
		this(selector, within, start, rules, null, false);
	}

	/**
	 * @param destination the exact spot to walk to, or null for any spot from which a block can be mined
	 * @param patching look for an empty place for a {@link Patch} instead of a block
	 */
	public PathSearch(TargetSelector selector, Area within, BlockPos start, Rules rules, BlockPos destination, boolean patching) {
		this.grid = selector.grid();
		this.within = within;
		this.walkable = within.inflate(MARGIN);
		this.selector = selector;
		this.rules = rules;
		this.destination = destination;
		this.patching = patching;
		this.scan = destination != null ? Collections.emptyIterator() : BlockPos.betweenClosed(within.min(), within.max()).iterator();
		add(new Node(start.immutable(), null, null, 0));
	}

	/** Runs for at most {@code nanos}, then hands control back. */
	public State advance(long nanos) {
		long begin = System.nanoTime();
		while (scan.hasNext()) {
			BlockPos pos = scan.next();
			if (grid.at(pos) == Cell.MINE) {
				remaining++;
				if (touchesOpen(pos)) {
					exposed.add(pos.immutable());
				}
			}
			if (System.nanoTime() - begin > nanos) {
				return State.RUNNING;
			}
		}
		while (goal == null && (destination != null || !exposed.isEmpty()) && !queue.isEmpty()) {
			Node node = queue.poll();
			if (node.cost > best.get(node.pos)) {
				continue;
			}
			target = destination == null ? targetFrom(node.pos) : null;
			if (target != null || node.pos.equals(destination)) {
				goal = node;
			} else {
				expand(node);
			}
			if (goal == null && System.nanoTime() - begin > nanos) {
				return State.RUNNING;
			}
		}
		return goal == null ? State.NONE : State.FOUND;
	}

	/** Steps after the start position; empty when the player is already in the right spot. */
	public List<Step> path() {
		LinkedList<Step> out = new LinkedList<>();
		for (Node n = goal; n != null && n.parent != null; n = n.parent) {
			out.addFirst(new Step(n.pos, n.place));
		}
		return out;
	}

	/** After NONE this knows every spot there is a way to. */
	public boolean reached(BlockPos pos) {
		return best.containsKey(pos);
	}

	public Area within() {
		return within;
	}

	public Target target() {
		return target;
	}

	/** Mineable blocks. After NONE these are the ones that could not be reached safely. */
	public int remaining() {
		return remaining;
	}

	private boolean touchesOpen(BlockPos pos) {
		for (Direction side : Direction.values()) {
			if (!grid.at(pos.relative(side)).floor()) {
				return true;
			}
		}
		return false;
	}

	private Target targetFrom(BlockPos feet) {
		Vec3 eye = Vec3.atBottomCenterOf(feet).add(0, rules.eyeHeight, 0);
		double near = selector.reach() + 1;
		for (BlockPos pos : exposed) {
			if (pos.distToCenterSqr(eye) < near * near) {
				return patching ? selector.patch(eye, feet, within, rules.blocked) : selector.select(eye, feet, Direction.NORTH, within);
			}
		}
		return null;
	}

	private void expand(Node node) {
		BlockPos p = node.pos;
		boolean headroom = grid.at(p.above(2)).passable();
		for (Direction dir : Direction.Plane.HORIZONTAL) {
			BlockPos n = p.relative(dir);
			if (fits(n)) {
				if (grid.at(n.below()).floor()) {
					add(new Node(n, null, node, node.cost + 1));
				} else {
					drop(node, n);
					if (rules.canPlace && (grid.at(n.below()).passable() || grid.at(n.below()).fluid())) {
						add(new Node(n, n.below(), node, node.cost + 1 + PLACE_COST));
					}
				}
			}
			BlockPos up = n.above();
			if (headroom && fits(up)) {
				if (grid.at(n).floor()) {
					add(new Node(up, null, node, node.cost + 2));
				} else if (rules.canPlace && grid.at(n).passable() && grid.at(n.below()).floor()) {
					add(new Node(up, n, node, node.cost + 2 + PLACE_COST));
				}
			}
		}
	}

	private void drop(Node from, BlockPos edge) {
		for (int k = 1; k <= rules.maxDrop; k++) {
			BlockPos landing = edge.below(k);
			if (!grid.at(landing).passable()) {
				return;
			}
			if (grid.at(landing.below()).floor()) {
				add(new Node(landing, null, from, from.cost + 1 + k));
				return;
			}
		}
	}

	private boolean fits(BlockPos feet) {
		return grid.at(feet).passable() && grid.at(feet.above()).passable();
	}

	private void add(Node node) {
		if (node.parent != null && (!walkable.contains(node.pos) || rules.blocked.test(node.pos) || dangerous(grid, node.pos, rules.hazardDistance))) {
			return;
		}
		Double known = best.get(node.pos);
		if (known == null || node.cost < known) {
			best.put(node.pos, node.cost);
			queue.add(node);
		}
	}

	/** Lava or a harmful block within {@code distance} sideways, from floor level to head level. */
	public static boolean dangerous(Grid grid, BlockPos feet, int distance) {
		for (BlockPos pos : BlockPos.betweenClosed(feet.offset(-distance, -1, -distance), feet.offset(distance, 1, distance))) {
			Cell cell = grid.at(pos);
			if (cell == Cell.LAVA || cell == Cell.HAZARD) {
				return true;
			}
		}
		return false;
	}
}
