package dev.areaminer.mixin;

import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(MultiPlayerGameMode.class)
public interface MultiPlayerGameModeAccessor {
	/** Ticks the game still waits after a block broke. Until then a held button does nothing. */
	@Accessor
	int getDestroyDelay();
}
