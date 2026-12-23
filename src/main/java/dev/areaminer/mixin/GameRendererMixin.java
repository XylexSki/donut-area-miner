package dev.areaminer.mixin;

import dev.areaminer.AutoAreaMiner;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Fabric's render events all come after the camera of the frame is set, so a turn made there shows one frame late and stutters. */
@Mixin(GameRenderer.class)
abstract class GameRendererMixin {
	@Inject(method = "updateCamera", at = @At("HEAD"))
	private void turn(DeltaTracker delta, CallbackInfo info) {
		AutoAreaMiner.AUTOMATION.frame(Minecraft.getInstance(), delta.getGameTimeDeltaPartialTick(true));
	}
}
