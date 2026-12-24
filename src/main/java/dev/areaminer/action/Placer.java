package dev.areaminer.action;

import dev.areaminer.camera.CameraController;
import dev.areaminer.config.Config;
import dev.areaminer.config.Config.Support;
import dev.areaminer.mining.TargetSelector;
import dev.areaminer.world.Grid;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.stream.Stream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Places one support block by looking at a neighbouring face and pressing use. */
public final class Placer {
	public enum Result { WORKING, DONE, FAILED }

	private static final int TIMEOUT_TICKS = 60;
	private static final int MAX_CLICKS = 3;

	private final Random random = new Random();
	private final CameraController camera;
	private final InventoryMover mover;
	/** Our own supports. The miner must leave them alone. */
	private final Set<BlockPos> placed = new HashSet<>();
	private BlockPos current;
	private int ticks;
	private int clicks;
	private int cooldown;
	/** How long the crosshair has been on the face to click. */
	private int rested;

	public Placer(CameraController camera, InventoryMover mover) {
		this.camera = camera;
		this.mover = mover;
	}

	public boolean isOwn(BlockPos pos) {
		return placed.contains(pos);
	}

	/** Counts the block there as one of our supports, for when the player places it. */
	public void own(BlockPos pos) {
		placed.add(pos.immutable());
	}

	public void reset() {
		placed.clear();
		current = null;
		cooldown = 0;
	}

	public void tickCooldown() {
		if (cooldown > 0) {
			cooldown--;
		}
	}

	/** @param lean sneak out over the edge when no face is visible yet (bridging) */
	public Result tick(Minecraft mc, Grid grid, BlockPos pos, int toolSlot, boolean lean) {
		LocalPlayer player = mc.player;
		if (!pos.equals(current)) {
			current = pos.immutable();
			ticks = 0;
			clicks = 0;
			rested = 0;
		}
		if (grid.at(pos).floor()) {
			current = null;
			return Result.DONE;
		}
		if (ticks > TIMEOUT_TICKS || clicks > MAX_CLICKS) {
			current = null;
			return Result.FAILED;
		}
		if (!hold(mc, toolSlot)) {
			current = null;
			return Result.FAILED;
		}
		if (mover.busy()) {
			return Result.WORKING;
		}
		if (lean) {
			// Not when sealing: a lower eye could hide the face again.
			Keys.hold(mc.options.keyShift);
		}
		BlockHitResult face = findFace(player, pos);
		if (face == null) {
			if (!lean) {
				current = null;
				return Result.FAILED;
			}
			Vec3 out = Vec3.atCenterOf(pos).subtract(player.position());
			float yaw = (float) Math.toDegrees(Math.atan2(out.z, out.x)) - 90;
			camera.aim(player, yaw, 45);
			if (Math.abs(Mth.wrapDegrees(yaw - player.getYRot())) < 15) {
				Keys.hold(mc.options.keyUp);
				ticks++;
			}
			return Result.WORKING;
		}
		if (camera.aimAt(player, face.getLocation())) {
			ticks++; // time spent turning does not count
		}
		boolean onFace = player.pick(player.blockInteractionRange(), 1, false) instanceof BlockHitResult hit
				&& hit.getType() == HitResult.Type.BLOCK
				&& hit.getBlockPos().equals(face.getBlockPos()) && hit.getDirection() == face.getDirection();
		rested = onFace ? rested + 1 : 0;
		if (cooldown == 0 && (!lean || player.isShiftKeyDown()) && rested > Config.CLICK_DELAY.asInt()) {
			Keys.hold(mc.options.keyUse);
			clicks++;
			placed.add(pos.immutable());
			cooldown = Math.max(1, (int) Math.round(Config.PLACE_DELAY.get().sample(random)));
		}
		return Result.WORKING;
	}

	/** Finds the visible face next to {@code pos} that a block can be placed against with the least turning. */
	public BlockHitResult findFace(LocalPlayer player, BlockPos pos) {
		Vec3 eye = player.getEyePosition();
		Vec3 look = player.getViewVector(1);
		double reach = player.blockInteractionRange() - 0.1;
		BlockHitResult best = null;
		double closest = -2;
		for (Direction side : Direction.values()) {
			BlockPos neighbour = pos.relative(side);
			Direction face = side.getOpposite();
			BlockState state = player.level().getBlockState(neighbour);
			if (!state.isFaceSturdy(player.level(), neighbour, face) || state.getMenuProvider(player.level(), neighbour) != null) {
				continue;
			}
			for (Vec3 point : TargetSelector.aimPoints(neighbour, face)) {
				if (eye.subtract(point).dot(Vec3.atLowerCornerOf(face.getUnitVec3i())) < 0.1 || eye.distanceTo(point) > reach) {
					continue;
				}
				Vec3 end = point.add(point.subtract(eye).normalize().scale(0.05));
				BlockHitResult hit = player.level().clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
				if (hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(neighbour) && hit.getDirection() == face) {
					double inView = point.subtract(eye).normalize().dot(look);
					if (inView > closest) {
						best = hit;
						closest = inView;
					}
					break;
				}
			}
		}
		return best;
	}

	public static boolean hasSupport(Inventory inventory) {
		return findSupport(inventory) >= 0;
	}

	/** Selects a support block, fetching it from the backpack if needed. False when there is none. */
	private boolean hold(Minecraft mc, int toolSlot) {
		Inventory inventory = mc.player.getInventory();
		int slot = findSupport(inventory);
		if (slot < 0) {
			return false;
		}
		if (Inventory.isHotbarSlot(slot)) {
			inventory.setSelectedSlot(slot);
			return true;
		}
		int spare = toolSlot == 8 ? 7 : 8;
		for (int i = 0; i < 9; i++) {
			if (i != toolSlot && !Eater.isFood(inventory.getItem(i))) {
				spare = i;
			}
		}
		for (int i = 0; i < 9; i++) {
			if (inventory.getItem(i).isEmpty()) {
				spare = i;
			}
		}
		mover.start(mc, slot, spare);
		return mover.busy();
	}

	private static int findSupport(Inventory inventory) {
		for (Item item : supportItems()) {
			for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) {
				ItemStack stack = inventory.getItem(i);
				if (stack.is(item)) {
					return i;
				}
			}
		}
		return -1;
	}

	private static List<Item> supportItems() {
		Support choice = Config.SUPPORT.get();
		return Stream.of(Support.values())
				.filter(s -> s != Support.AUTO && (choice == Support.AUTO || choice == s))
				.map(s -> BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(s.id)))
				.toList();
	}
}
