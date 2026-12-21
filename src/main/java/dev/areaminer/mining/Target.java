package dev.areaminer.mining;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

/** The block to hit, the face to hit it on, and the exact point to look at. */
public record Target(BlockPos pos, Direction face, Vec3 point) {
}
