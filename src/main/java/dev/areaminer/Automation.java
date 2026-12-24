package dev.areaminer;

import dev.areaminer.Safety.Action;
import dev.areaminer.Safety.Snapshot;
import dev.areaminer.Safety.Verdict;
import dev.areaminer.action.Eater;
import dev.areaminer.action.InventoryMover;
import dev.areaminer.action.Keys;
import dev.areaminer.action.Placer;
import dev.areaminer.action.SelectionWand;
import dev.areaminer.camera.CameraController;
import dev.areaminer.command.Home;
import dev.areaminer.command.Shop;
import dev.areaminer.command.Webhook;
import dev.areaminer.config.Config;
import dev.areaminer.config.Config.Plane;
import dev.areaminer.config.Setting;
import dev.areaminer.mining.MiningPattern;
import dev.areaminer.mining.Target;
import dev.areaminer.mining.TargetSelector;
import dev.areaminer.mixin.MultiPlayerGameModeAccessor;
import dev.areaminer.nav.LaneRoute;
import dev.areaminer.nav.Patch;
import dev.areaminer.nav.PathSearch;
import dev.areaminer.nav.Walker;
import dev.areaminer.world.Area;
import dev.areaminer.world.Cell;
import dev.areaminer.world.Grid;
import dev.areaminer.world.Selection;
import dev.areaminer.world.WorldGrid;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** The main loop. Runs once per client tick and does at most one thing at a time. */
public final class Automation {
	private static final long SEARCH_NANOS = 3_000_000;
	/** Blocks around the player to search first. Doubles until something is found, so large areas stay quick. */
	private static final int SEARCH_RANGE = 24;
	private static final int SKIP_TICKS = 200;
	private static final int MAX_REBREAKS = 5;
	private static final int MAX_BLOCKED = 6;
	private static final int MAX_AIM_TICKS = 20;
	private static final int MAX_RETRIES = 2;
	/** How long the other blocks of a 3x3 count as gone while the server has not removed them yet. */
	private static final int PENDING_TICKS = 10;

	private final CameraController camera = new CameraController();
	private final InventoryMover mover = new InventoryMover();
	private final Placer placer = new Placer(camera, mover);
	private final Eater eater = new Eater();
	private final Walker walker = new Walker(camera, placer);
	private final Home home = new Home();
	private final Shop shop = new Shop();

	private boolean running;
	/** Only shows what to do. The player does it. */
	private boolean guiding;
	/** Where the player stood when the guide last looked for a way. */
	private BlockPos from;
	/** Where the drawn way still needs a block to walk on. */
	private BlockPos gap;
	private String status = "";
	private ClientLevel level;
	private Area area;
	/** The lanes still to do, or null when the rest is taken in any order. */
	private LaneRoute route;
	private Item toolItem;
	private int toolSlot;
	private long lastInput;
	private int revision;
	private int ticks;
	private int screenCooldown;

	private Target target;
	private String targetStatus = "Mining";
	private int aimTicks;
	private int mineTicks;
	/** How long the crosshair has been on the target. */
	private int restTicks;
	/** Where to walk while mining the target. */
	private BlockPos pace;
	private TargetSelector.Hit hit;
	/** The view the server knows about. It is one tick behind when a block is hit. */
	private Vec3 sentLook = Vec3.ZERO;
	private int settle;
	private BlockPos seal;
	private PathSearch search;
	/** True while looking for a place for a {@link Patch}, because nothing can be hit directly any more. */
	private boolean patching;
	private Patch patch;
	private int searchRange;
	private int blockedPaths;
	private int retries;
	private int mined;
	/** Position to the tick when it may be tried again. */
	private final Map<BlockPos, Integer> skipped = new HashMap<>();
	private final Map<BlockPos, Integer> breakCounts = new HashMap<>();
	/** Blocks a hit is about to clear, to the tick when they count as real again. */
	private final Map<BlockPos, Integer> pending = new HashMap<>();
	/** The kinds of 3x3 tool this may still be. */
	private final Set<Plane> planes = EnumSet.noneOf(Plane.class);

	public boolean running() {
		return running;
	}

	public boolean guiding() {
		return running && guiding;
	}

	public String status() {
		if (!guiding() || status.startsWith("Paused")) {
			return status;
		}
		return target != null ? "Mine the marked block" : seal != null ? "Place a block at the mark"
				: gap != null ? "Walk along the line, place a block at the mark" : walker.active() ? "Walk to the end of the line" : "Looking for the next block";
	}

	public String shopNote() {
		return shop.note();
	}

	public int mined() {
		return mined;
	}

	public Target target() {
		return target;
	}

	/** The block to mine or the place for a block, or null. */
	public BlockPos mark() {
		return target != null ? target.pos() : seal != null ? seal : gap;
	}

	public LaneRoute route() {
		return lanes() ? route : null;
	}

	private boolean lanes() {
		return guiding || Config.PATTERN.get() == Config.Pattern.LANES && Config.MOVE.get();
	}

	public Walker walker() {
		return walker;
	}

	/** The area being mined since the last start. */
	public Area area() {
		return area;
	}

	public void toggle(Minecraft mc) {
		if (running) {
			stop(mc, "Stopped", false);
		} else {
			start(mc);
		}
	}

	public void start(Minecraft mc) {
		if (mc.player == null || running) {
			return;
		}
		ResourceKey<Level> world = mc.level.dimension();
		String problem = AutoAreaMiner.SELECTION.problem(world);
		if (problem != null) {
			tell(mc, problem);
			return;
		}
		BlockPos feet = Walker.feet(mc.player);
		Area selected = AutoAreaMiner.SELECTION.area(world);
		if (!selected.inflate(PathSearch.MARGIN).contains(feet)) {
			tell(mc, "Stand within " + PathSearch.MARGIN + " blocks of your selection");
			return;
		}
		ItemStack tool = mc.player.getMainHandItem();
		if (!tool.has(DataComponents.TOOL) || SelectionWand.holding(mc.player)) {
			tell(mc, "Hold your mining tool first");
			return;
		}
		guiding = Config.GUIDE.get();
		if (selected.size(Direction.Axis.Y) == 1 && feet.getY() > selected.max().getY() && lanes()) {
			// Blocks below the surface cannot be clicked, so a flat selection stands for a full layer.
			selected = new Area(selected.min().below(Config.FLAT_DEPTH.asInt() - 1), selected.max());
			if (selected.blocks() > Selection.MAX_BLOCKS) {
				tell(mc, Selection.tooLarge());
				return;
			}
		}
		running = true;
		level = mc.level;
		area = selected;
		route = area.size(Direction.Axis.Y) > 1 ? new LaneRoute(area, feet, mc.player.getDirection()) : null;
		toolItem = tool.getItem();
		toolSlot = mc.player.getInventory().getSelectedSlot();
		lastInput = Util.getMillis() - 60_000;
		ticks = 0;
		mined = 0;
		blockedPaths = 0;
		retries = 0;
		skipped.clear();
		breakCounts.clear();
		resetPlanes();
		placer.reset();
		home.reset();
		shop.reset();
		// Take the current view as the baseline, so starting does not count as player input.
		camera.beginTick(mc.player);
		camera.takePlayerMoved();
		forgetPlan();
		setStatus("Starting");
		tell(mc, guiding ? "Guide on, you do the mining" : "On");
	}

	/** @param alert true when the mod stopped by itself, which also goes to the webhook */
	public void stop(Minecraft mc, String reason, boolean alert) {
		if (!running) {
			return;
		}
		running = false;
		forgetPlan();
		camera.release();
		if (mc.player != null) {
			mover.cancel(mc);
			shop.cancel(mc);
		}
		Keys.apply(mc);
		setStatus(reason);
		tell(mc, "Off: " + reason);
		if (alert) {
			Webhook.send("stopped, " + reason + " (" + mined + " blocks hit)");
		}
	}

	public void frame(Minecraft mc, float partialTick) {
		if (running && !guiding && mc.player != null && mc.screen == null) {
			camera.frame(mc.player, partialTick);
		}
	}

	public void tick(Minecraft mc) {
		if (!running) {
			return;
		}
		if (mc.player == null || mc.level != level) {
			stop(mc, "World changed", true);
			return;
		}
		ticks++;
		if (Setting.revision != revision) {
			revision = Setting.revision;
			resetPlanes();
			forgetPlan();
		}
		if (guiding) {
			guide(mc, mc.player);
			return;
		}
		camera.beginTick(mc.player);
		try {
			run(mc, mc.player);
		} finally {
			Keys.apply(mc);
			camera.endTick(mc.player);
			sentLook = mc.player.getViewVector(1);
		}
	}

	private void run(Minecraft mc, LocalPlayer player) {
		long now = Util.getMillis();
		boolean ownMenu = mover.busy() || shop.busy();
		screenCooldown = mc.screen != null ? 2 : Math.max(0, screenCooldown - 1);
		placer.tickCooldown();
		boolean turned = camera.takePlayerMoved();
		if (mc.screen == null && (turned || Keys.playerInput(mc))) {
			lastInput = now;
		}

		int tool = findTool(player.getInventory());
		boolean toolReady = Inventory.isHotbarSlot(tool) || tool >= 0 && Config.SWAP_TOOL.get();
		Safety.Limits limits = new Safety.Limits(Config.MIN_HEALTH.get(), Config.INPUT_WAIT.get(), Config.FREE_SLOTS.asInt(), Config.ON_PROBLEM.get());
		Snapshot state = new Snapshot(player.isAlive(), player.getHealth(), player.isInLava(), mc.screen != null && !ownMenu,
				mc.screen != null || mc.mouseHandler.isMouseGrabbed(), now - lastInput, true, Integer.MAX_VALUE);
		if (halted(mc, Safety.check(state, limits))) {
			return;
		}
		if (mover.tick(mc)) {
			setStatus("Moving items");
			return;
		}
		if (shop.tick(mc)) {
			setStatus(shop.note());
			return;
		}
		if (mc.screen != null) {
			return; // a menu we just closed is still going away
		}

		BlockPos feet = Walker.feet(player);
		boolean inside = area.inflate(PathSearch.MARGIN + 1).contains(feet);
		if (home.tick(mc, inside)) {
			setStatus("Waiting for home command");
			return;
		}
		if (!inside) {
			forgetPlan();
			if (!Config.USE_HOME.get() || !home.goBack(mc)) {
				stop(mc, "Left the mining area", true);
			}
			return;
		}
		// Shopping comes before the tool check, because it may be what brings a new tool.
		if (shop.maybeStart(mc)) {
			forgetPlan();
			return;
		}
		state = new Snapshot(true, player.getHealth(), false, false, true, now - lastInput, toolReady, freeSlots(player.getInventory()));
		if (halted(mc, Safety.check(state, limits))) {
			return;
		}
		if (!Inventory.isHotbarSlot(tool)) {
			mover.start(mc, tool, toolSlot);
			return;
		}
		toolSlot = tool;
		// Not halfway along a path or while using a placed block. That only takes a moment.
		if (player.onGround() && !walker.active() && patch == null && seal == null) {
			String meal = eater.tick(mc, toolSlot);
			if (meal != null) {
				setStatus(meal);
				camera.release();
				forgetPlan();
				return;
			}
		}
		boolean down = mc.options.keyAttack.isDown();
		work(mc, player, feet);
		if (down && running && seal == null && !walker.active() && harmless(mc, player)) {
			Keys.hold(mc.options.keyAttack);
		}
	}

	/** True when the left button can stay down on the way to the next block, because the game breaks nothing in this tick. */
	private boolean harmless(Minecraft mc, LocalPlayer player) {
		return ((MultiPlayerGameModeAccessor) mc.gameMode).getDestroyDelay() > 0
				|| target != null && player.pick(player.blockInteractionRange(), 1, false).getType() == HitResult.Type.MISS;
	}

	/** Finds out what comes next. Nothing on this way presses a key, turns the camera, moves an item or sends a command. */
	private void guide(Minecraft mc, LocalPlayer player) {
		if (!player.isAlive()) {
			stop(mc, "You died", true);
			return;
		}
		gap = null;
		BlockPos feet = Walker.feet(player);
		int tool = findTool(player.getInventory());
		if (tool < 0 || !area.inflate(PathSearch.MARGIN + 1).contains(feet)) {
			setStatus("Paused: " + (tool < 0 ? "Tool missing or worn out" : "Go back to your selection"));
			forgetPlan();
			return;
		}
		toolSlot = tool;
		work(mc, player, feet);
	}

	private void work(Minecraft mc, LocalPlayer player, BlockPos feet) {
		Grid world = new WorldGrid(level, player.getInventory().getItem(toolSlot), this::leaveAlone);
		if (hit != null && TargetSelector.learn(world, planes, hit)) {
			AutoAreaMiner.debug("This tool can be {}", planes);
			hit = null;
			settle = 0;
		}
		if (target != null) {
			// The one own block we ever hit is the one placed to open the next layer.
			Cell cell = world.at(target.pos());
			if (guiding ? !cell.floor() : placer.isOwn(target.pos()) ? cell.passable() : cell != Cell.MINE) {
				finishBreak(mc, world, target.pos());
			}
		}
		pending.entrySet().removeIf(block -> block.getValue() <= ticks || world.at(block.getKey()).passable());
		Grid grid = pending.isEmpty() ? world : pos -> pending.containsKey(pos) ? Cell.OPEN : world.at(pos);
		double reach = player.blockInteractionRange() - 0.1;
		LaneRoute lanes = route();
		// One layer at a time, so that a hit does not break the floor of the layer being mined.
		Area scope = lanes == null ? area : lanes.scope();
		TargetSelector selector = new TargetSelector(grid, lanes == null ? area : lanes.rest(), reach, Config.TOOL_MODE.get(), planes, Config.PRIORITY.get());
		if (settle > 0) {
			settle--;
			return;
		}
		if (seal != null && !guiding) {
			sealFluid(mc, grid);
			return;
		}
		if (seal != null) {
			// Asking again would count as another try, so wait for the player.
			if (!world.at(seal).floor() && Placer.hasSupport(player.getInventory()) && player.getEyePosition().closerThan(Vec3.atCenterOf(seal), reach)) {
				return;
			}
			seal = null;
		}
		if (pending.containsKey(feet.below())) {
			return; // about to fall
		}
		LaneRoute.Move move = null;
		// Sneaking at an edge lowers the eyes. Plan for standing, or what is seen from there is lost again on getting up.
		// Players do not stand exactly in the middle. The path search expects that, so the guide does too.
		Vec3 eye = (guiding ? Vec3.atBottomCenterOf(feet) : player.position()).add(0, player.getEyeHeight(Pose.STANDING), 0);
		if (player.onGround()) {
			if (!guiding && Config.USE_HOME.get() && (lanes == null || feet.getY() == scope.min().getY()) && !PathSearch.dangerous(grid, feet, Math.max(1, Config.HAZARD.asInt()))) {
				home.checkpoint(mc, feet);
			}
			if (target != null) {
				target = selector.look(eye, target.pos(), target.face().getOpposite());
				if (target != null && !selector.safe(target.point().subtract(eye), feet, target)) {
					target = null;
				}
			}
			if (target == null) {
				boolean canPlace = Config.TOOL_MODE.get() == Config.ToolMode.AREA_3X3 && Placer.hasSupport(player.getInventory());
				move = patch != null ? patch.next(selector, eye, feet) : lanes == null ? null : lanes.next(selector, world, eye, feet, canPlace);
				target = move != null ? move.target() : selector.select(eye, feet, Direction.getApproximateNearest(camera.resting(player).view()), scope);
				if (guiding && move == null && target == null) {
					// The player may look anywhere. This is how the search looks at it.
					target = selector.select(eye, feet, Direction.NORTH, scope);
				}
				targetStatus = move != null ? move.status() : "Mining";
				pace = move != null ? move.pos() : feet;
				aimTicks = 0;
				mineTicks = 0;
				restTicks = 0;
			}
			if (target != null) {
				walker.cancel();
				search = null;
				if (guiding) {
					watch(mc, player, selector);
				} else {
					mine(mc, player, selector, feet);
				}
				return;
			}
			seal = Config.SEAL.get() && Placer.hasSupport(player.getInventory()) ? findSeal(player, grid, reach) : null;
			if (seal == null && move != null && move.kind() == LaneRoute.Kind.PLACE) {
				seal = move.pos();
			}
			if (seal != null || move != null && move.kind() == LaneRoute.Kind.WAIT) {
				return;
			}
		}
		if (!guiding && !Config.MOVE.get()) {
			stop(mc, "Nothing left in reach", true);
			return;
		}
		walk(mc, player, grid, selector, feet, lanes, move, scope);
	}

	/** Notes how the player hits the target, to learn what kind of tool it is. */
	private void watch(Minecraft mc, LocalPlayer player, TargetSelector selector) {
		hit = mc.hitResult instanceof BlockHitResult seen && seen.getType() == HitResult.Type.BLOCK && seen.getBlockPos().equals(target.pos())
				? selector.hit(player.getViewVector(1), new Target(target.pos(), seen.getDirection(), seen.getLocation())) : null;
	}

	/** Holds the attack key for as long as the crosshair is on a block that may be hit, and keeps walking along the lane meanwhile. */
	private void mine(Minecraft mc, LocalPlayer player, TargetSelector selector, BlockPos feet) {
		setStatus(targetStatus);
		if (player.getInventory().getSelectedSlot() != toolSlot) {
			player.getInventory().setSelectedSlot(toolSlot);
		}
		BlockHitResult seen = player.pick(player.blockInteractionRange(), 1, false) instanceof BlockHitResult block && block.getType() == HitResult.Type.BLOCK ? block : null;
		Vec3 look = player.getViewVector(1);
		boolean onTarget = seen != null && seen.getBlockPos().equals(target.pos()) && seen.getDirection() == target.face() && selector.safe(look, feet, target)
				&& planes.stream().allMatch(plane -> MiningPattern.axis(plane, look, target.face()) == MiningPattern.axis(plane, sentLook, target.face()));
		// Already on it: let the turn finish, but do not start a new one to centre on every block.
		boolean aimed = onTarget || camera.aimAt(player, target.point());
		restTicks = onTarget ? restTicks + 1 : 0;
		if (onTarget && screenCooldown == 0 && (mc.options.keyAttack.isDown() || restTicks > Config.CLICK_DELAY.asInt())) {
			Keys.hold(mc.options.keyAttack);
			mineTicks++;
			hit = selector.hit(look, target);
		} else if (!onTarget && aimed && (seen == null || !pending.containsKey(seen.getBlockPos()))) {
			aimTicks++; // looking straight at it, yet something is in the way
		}
		if (!pace.equals(feet)) {
			walker.follow(mc, selector.grid(), pace);
		}
		float progress = level.getBlockState(target.pos()).getDestroyProgress(player, level, target.pos());
		if (aimTicks > MAX_AIM_TICKS || mineTicks > 40 + 1.5 / Math.max(progress, 0.001)) {
			AutoAreaMiner.debug("Giving up on {} (aim {}, mine {})", target.pos(), aimTicks, mineTicks);
			skipped.put(target.pos(), ticks + SKIP_TICKS);
			target = null;
		}
	}

	private void finishBreak(Minecraft mc, Grid world, BlockPos pos) {
		target = null;
		mined++;
		blockedPaths = 0;
		patch = null;
		if (route != null) {
			route.changed();
		}
		int delay = Config.SETTLE.asInt() + pingTicks(mc);
		if (hit == null || !hit.target().pos().equals(pos)) {
			hit = null;
		} else if (hit.clues().isEmpty()) {
			// It is clear what goes, so go on at once as if it was gone already.
			hit.breaks().stream().filter(other -> world.at(other) == Cell.MINE).forEach(other -> pending.put(other, ticks + PENDING_TICKS + delay));
			hit = null;
		} else {
			settle = delay;
		}
		// Blocks that keep coming back mean a protected area or a generator.
		if (breakCounts.merge(pos, 1, Integer::sum) >= MAX_REBREAKS) {
			skipped.put(pos, Integer.MAX_VALUE);
		}
	}

	private void resetPlanes() {
		planes.clear();
		planes.addAll(Config.PLANE.get() == Plane.AUTO ? EnumSet.complementOf(EnumSet.of(Plane.AUTO)) : EnumSet.of(Config.PLANE.get()));
	}

	/** The other eight blocks vanish only after a round trip to the server. Capped at a second, because servers can report anything. */
	private static int pingTicks(Minecraft mc) {
		PlayerInfo info = mc.getConnection().getPlayerInfo(mc.player.getUUID());
		return info == null ? 0 : Mth.clamp(Mth.ceil(info.getLatency() / 50F), 0, 20);
	}

	private void sealFluid(Minecraft mc, Grid grid) {
		setStatus(grid.at(seal).fluid() ? "Sealing fluid" : "Placing a block");
		Placer.Result result = placer.tick(mc, grid, seal, toolSlot, false);
		if (result == Placer.Result.FAILED) {
			skipped.put(seal, ticks + SKIP_TICKS);
		}
		if (result != Placer.Result.WORKING) {
			seal = null;
		}
	}

	/** The nearest fluid in reach that keeps a target from being mined. */
	private BlockPos findSeal(LocalPlayer player, Grid grid, double reach) {
		int r = (int) Math.ceil(reach);
		BlockPos eye = BlockPos.containing(player.getEyePosition());
		BlockPos best = null;
		for (BlockPos pos : BlockPos.betweenClosed(eye.offset(-r, -r, -r), eye.offset(r, r, r))) {
			if (!grid.at(pos).fluid() || leaveAlone(pos) || best != null && pos.distSqr(eye) >= best.distSqr(eye)) {
				continue;
			}
			for (Direction side : Direction.values()) {
				BlockPos next = pos.relative(side);
				if (side != Direction.UP && area.contains(next) && grid.at(next) == Cell.MINE && placer.findFace(player, pos) != null) {
					best = pos.immutable();
					break;
				}
			}
		}
		return best;
	}

	/**
	 * @param move where the lanes want to go, or null to look for the nearest block
	 * @param scope where to look for that block
	 */
	private void walk(Minecraft mc, LocalPlayer player, Grid grid, TargetSelector selector, BlockPos feet, LaneRoute lanes, LaneRoute.Move move, Area scope) {
		// Leaning over an edge to place a block is not a step.
		if (guiding && !feet.equals(from) && (from == null || grid.at(feet.below()).floor())) {
			from = feet;
			search = null;
			walker.cancel();
		}
		if (walker.active()) {
			if (guiding) {
				// The line is drawn, walking it is up to the player.
				gap = walker.remaining().stream().map(PathSearch.Step::place).filter(pos -> pos != null && !grid.at(pos).floor()).findFirst().orElse(null);
				if (gap != null) {
					placer.own(gap);
				}
				return;
			}
			if (lanes == null) {
				setStatus("Walking");
			}
			switch (walker.tick(mc, grid, toolSlot)) {
				case BLOCKED -> {
					if (pending.isEmpty()) {
						skipped.put(walker.next(), ticks + SKIP_TICKS);
					}
					walker.cancel();
					if (++blockedPaths >= MAX_BLOCKED) {
						stop(mc, "Stuck, no safe way forward", true);
					}
				}
				case ARRIVED -> walker.cancel();
				case WALKING -> {
				}
			}
			return;
		}
		if (!player.onGround()) {
			return;
		}
		if (move != null && move.pos().equals(feet)) {
			if (!pending.isEmpty()) {
				return;
			}
			AutoAreaMiner.debug("Nothing to do at {} for: {}", feet, move.status());
			failed(lanes, feet, grid, null);
			return;
		}
		setStatus(move != null ? move.status() : "Looking for blocks");
		Area within = patching && lanes != null ? lanes.now() : scope;
		if (search == null) {
			boolean canPlace = Config.BRIDGE.get() && Placer.hasSupport(player.getInventory());
			// Otherwise the last blocks may be out of reach from a step the mod placed itself.
			int drop = patching || patch != null || move != null && move.kind() == LaneRoute.Kind.DROP ? LaneRoute.TOOL : 0;
			PathSearch.Rules rules = new PathSearch.Rules(Math.max(drop, Config.MAX_DROP.asInt()), Config.HAZARD.asInt(), canPlace, player.getEyeHeight(Pose.STANDING), this::leaveAlone);
			search = move != null ? new PathSearch(selector, area, feet, rules, move.pos(), false)
					: new PathSearch(selector, within.near(feet, searchRange), feet, rules, null, patching);
		}
		PathSearch.State state = search.advance(SEARCH_NANOS);
		int remaining = search.remaining();
		switch (state) {
			case RUNNING -> {
			}
			case FOUND -> {
				if (patching && move == null) {
					patching = false;
					patch = new Patch(search.path().isEmpty() ? feet : search.path().getLast().pos(), search.target());
				} else if (search.path().isEmpty() && search.target() != null) {
					// The search says it is visible from here but aiming disagrees, so leave it for now.
					skipped.put(search.target().pos(), ticks + SKIP_TICKS);
				} else {
					AutoAreaMiner.debug("Path of {} steps", search.path().size());
					walker.start(search.path(), move != null ? move.look() : search.target().point());
				}
				search = null;
				searchRange = SEARCH_RANGE;
			}
			case NONE -> {
				PathSearch done = search;
				boolean everywhere = done.within().equals(within);
				search = null;
				if (!pending.isEmpty()) {
					return; // some of it may come back
				}
				if (move != null) {
					AutoAreaMiner.debug("No way to {}", move.pos());
					failed(lanes, feet, grid, done::reached);
					return;
				}
				if (!everywhere) {
					searchRange *= 2;
					return;
				}
				// Give blocks that failed earlier another chance before calling it done.
				if (retries < MAX_RETRIES && skipped.values().removeIf(until -> until != Integer.MAX_VALUE)) {
					retries++;
					return;
				}
				if (!patching && remaining > 0 && Config.TOOL_MODE.get() == Config.ToolMode.AREA_3X3 && Placer.hasSupport(player.getInventory())) {
					forgetPlan();
					patching = true;
					return;
				}
				if (lanes != null) {
					AutoAreaMiner.debug("Layer {} done", scope);
					if (!lanes.nextLayer()) {
						route = null; // one last look at the whole area
					}
					retries = 0;
					forgetPlan();
					return;
				}
				int left = remaining + (int) skipped.entrySet().stream()
						.filter(e -> e.getValue() > ticks && area.contains(e.getKey()) && !placer.isOwn(e.getKey()) && !level.isEmptyBlock(e.getKey())).count();
				boolean loaded = ChunkPos.rangeClosed(new ChunkPos(area.min()), new ChunkPos(area.max()))
						.allMatch(chunk -> level.getChunkSource().hasChunk(chunk.x, chunk.z));
				stop(mc, !loaded ? "The rest of the selection is too far away to load" : left == 0 ? "Area finished"
						: "Finished, " + left + (left == 1 ? " block" : " blocks") + " left that cannot be mined safely or without breaking blocks outside the area", true);
			}
		}
	}

	/** @param reachable the spots there is a way to, or null when the player already stands where the move leads */
	private void failed(LaneRoute lanes, BlockPos feet, Grid grid, Predicate<BlockPos> reachable) {
		if (patch != null) {
			skipped.put(patch.block().pos(), Integer.MAX_VALUE);
			patch = null;
		} else {
			lanes.failed(feet, grid, reachable);
		}
	}

	private boolean leaveAlone(BlockPos pos) {
		return placer.isOwn(pos) || skipped.getOrDefault(pos, -1) > ticks;
	}

	private boolean halted(Minecraft mc, Verdict verdict) {
		if (verdict.action() == Action.RUN) {
			return false;
		}
		if (verdict.action() == Action.STOP) {
			stop(mc, verdict.reason(), true);
		} else {
			setStatus("Paused: " + verdict.reason());
			camera.release();
			forgetPlan();
		}
		return true;
	}

	private void forgetPlan() {
		target = null;
		seal = null;
		search = null;
		searchRange = SEARCH_RANGE;
		settle = 0;
		hit = null;
		pending.clear();
		patching = false;
		patch = null;
		walker.cancel();
	}

	/** The slot of a usable tool: the usual one first, then hotbar, then backpack. -1 when there is none. */
	private int findTool(Inventory inventory) {
		if (usable(inventory.getItem(toolSlot))) {
			return toolSlot;
		}
		if (guiding || Config.SWAP_TOOL.get()) {
			for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) {
				if (usable(inventory.getItem(i))) {
					return i;
				}
			}
		}
		return -1;
	}

	private boolean usable(ItemStack stack) {
		return stack.is(toolItem)
				&& (!stack.isDamageableItem() || stack.getMaxDamage() - stack.getDamageValue() > Config.MIN_DURABILITY.get());
	}

	private static int freeSlots(Inventory inventory) {
		int free = 0;
		for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) {
			free += inventory.getItem(i).isEmpty() ? 1 : 0;
		}
		return free;
	}

	private void setStatus(String next) {
		if (!next.equals(status)) {
			AutoAreaMiner.debug("{}", next);
			status = next;
		}
	}

	private static void tell(Minecraft mc, String message) {
		if (mc.player != null) {
			mc.player.displayClientMessage(Component.literal("Auto Area Miner: " + message), true);
		}
	}
}
