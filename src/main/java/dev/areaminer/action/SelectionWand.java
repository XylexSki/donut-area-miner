package dev.areaminer.action;

import dev.areaminer.AutoAreaMiner;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.event.client.player.ClientPreAttackCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/** With a wooden hoe in the main hand, left-click sets position 1 and right-click sets position 2. */
public final class SelectionWand {
	private static boolean useHeld;

	private SelectionWand() {
	}

	public static void register() {
		// Runs every tick while attack is held. True cancels it, so no block is hit and nothing is sent.
		ClientPreAttackCallback.EVENT.register((mc, player, clicks) -> {
			if (!holding(player) || !(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) {
				return false;
			}
			if (clicks != 0) {
				set(player, 1, hit.getBlockPos());
			}
			return true;
		});
		// Also fires on the server thread in singleplayer. FAIL cancels without telling the server.
		UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
			if (!level.isClientSide() || !holding(player)) {
				return InteractionResult.PASS;
			}
			if (!useHeld) {
				useHeld = true;
				set(player, 2, hit.getBlockPos());
			}
			return InteractionResult.FAIL;
		});
		// Vanilla repeats a held right-click every few ticks; one press must set one corner.
		ClientTickEvents.START_CLIENT_TICK.register(mc -> useHeld &= mc.options.keyUse.isDown());
		// Another server can use the same world name, so corners never carry over.
		ClientPlayConnectionEvents.JOIN.register((handler, sender, mc) -> AutoAreaMiner.SELECTION.clear());
	}

	public static boolean holding(Player player) {
		return !player.isSpectator() && player.getMainHandItem().is(Items.WOODEN_HOE);
	}

	private static void set(Player player, int position, BlockPos pos) {
		if (AutoAreaMiner.AUTOMATION.running()) {
			say(player, "Stop mining before you change the selection.");
			return;
		}
		AutoAreaMiner.SELECTION.set(position, pos, player.level().dimension()).forEach(line -> say(player, line));
	}

	private static void say(Player player, String line) {
		player.displayClientMessage(Component.literal("Auto Area Miner: " + line), false);
	}
}
