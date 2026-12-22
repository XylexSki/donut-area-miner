package dev.areaminer.nav;

import dev.areaminer.mining.Target;
import dev.areaminer.mining.TargetSelector;
import dev.areaminer.nav.LaneRoute.Kind;
import dev.areaminer.nav.LaneRoute.Move;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/** For blocks no hit clears without breaking something outside: place a block where the middle of the 3x3 has to be, then break it. */
public record Patch(BlockPos spot, Target block) {
	/** @return the next thing to do, or null when the block cannot be hit */
	public Move next(TargetSelector selector, Vec3 eye, BlockPos feet) {
		if (!feet.equals(spot)) {
			return new Move(Kind.WALK, spot, null, null, "Walking to a leftover");
		}
		if (selector.grid().at(block.pos()).passable()) {
			return new Move(Kind.PLACE, block.pos(), null, null, "Placing a block");
		}
		Target target = selector.look(eye, block.pos(), block.face().getOpposite());
		return target == null || !selector.safe(target.point().subtract(eye), feet, target) ? null : new Move(Kind.MINE, feet, target, null, "Breaking the placed block");
	}
}
