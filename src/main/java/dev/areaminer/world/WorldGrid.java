package dev.areaminer.world;

import dev.areaminer.config.Config;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Reads the client's copy of the world. Never changes it. */
public final class WorldGrid implements Grid {
	private static final Set<Block> HARMFUL = Set.of(Blocks.CACTUS, Blocks.SWEET_BERRY_BUSH, Blocks.WITHER_ROSE, Blocks.MAGMA_BLOCK,
			Blocks.CAMPFIRE, Blocks.SOUL_CAMPFIRE, Blocks.POWDER_SNOW, Blocks.COBWEB, Blocks.POINTED_DRIPSTONE,
			Blocks.NETHER_PORTAL, Blocks.END_PORTAL, Blocks.END_GATEWAY);
	/** A block that takes longer than this to break counts as "not for this tool". */
	private static final float MAX_BREAK_TICKS = 200;

	private final ClientLevel level;
	private final ItemStack tool;
	private final Predicate<BlockPos> skip;
	private final Set<Block> targets = new HashSet<>();
	private final Map<Block, Boolean> minable = new HashMap<>();

	/** @param skip positions that must not be mined (own support blocks, failed targets) */
	public WorldGrid(ClientLevel level, ItemStack tool, Predicate<BlockPos> skip) {
		this.level = level;
		this.tool = tool;
		this.skip = skip;
		for (String id : Config.TARGETS.get()) {
			targets.add(BuiltInRegistries.BLOCK.getValue(Identifier.parse(id)));
		}
	}

	@Override
	public Cell at(BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		if (state.isAir()) {
			return state.is(Blocks.VOID_AIR) ? Cell.OBSTACLE : Cell.OPEN;
		}
		if (state.getFluidState().is(FluidTags.LAVA)) {
			return Cell.LAVA;
		}
		if (!state.getFluidState().isEmpty()) {
			return Cell.WATER;
		}
		if (HARMFUL.contains(state.getBlock()) || state.is(BlockTags.FIRE)) {
			return Cell.HAZARD;
		}
		if (state.isCollisionShapeFullBlock(level, pos) && targets.contains(state.getBlock())
				&& minable.computeIfAbsent(state.getBlock(), b -> canMine(state, pos)) && !skip.test(pos)) {
			return Cell.MINE;
		}
		if (state.getCollisionShape(level, pos).isEmpty()) {
			return Cell.CLUTTER;
		}
		return state.isFaceSturdy(level, pos, Direction.UP) ? Cell.SOLID : Cell.OBSTACLE;
	}

	private boolean canMine(BlockState state, BlockPos pos) {
		float hardness = state.getDestroySpeed(level, pos);
		if (hardness < 0 || state.requiresCorrectToolForDrops() && !tool.isCorrectToolForDrops(state)) {
			return false;
		}
		return hardness * 30 / tool.getDestroySpeed(state) <= MAX_BREAK_TICKS;
	}
}
