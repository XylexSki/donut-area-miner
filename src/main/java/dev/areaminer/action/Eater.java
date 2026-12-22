package dev.areaminer.action;

import dev.areaminer.config.Config;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/** Eats the chosen food from the hotbar when hunger is low, by holding the use key like a player would. */
public final class Eater {
	/** Eating takes 32 ticks. After this long something is in the way of it. */
	private static final int TIMEOUT_TICKS = 100;

	private int food;
	private int ticks;

	/** @return what to show while hungry, or null when there is no need to eat */
	public String tick(Minecraft mc, int toolSlot) {
		LocalPlayer player = mc.player;
		Inventory inventory = player.getInventory();
		int now = player.getFoodData().getFoodLevel();
		if (!hungry(now, Config.EAT_AT.asInt())) {
			if (ticks > 0) {
				ticks = 0;
				inventory.setSelectedSlot(toolSlot);
			}
			return null;
		}
		int slot = slot(inventory);
		if (slot < 0) {
			ticks = 0;
			return "Paused: Hungry, no " + Config.FOOD.get() + " in the hotbar";
		}
		if (now != food) {
			food = now;
			ticks = 0;
		}
		inventory.setSelectedSlot(slot);
		// Sneaking keeps the player at an edge, and keeps a chest in front of them from opening.
		Keys.hold(mc.options.keyShift);
		if (player.isShiftKeyDown()) {
			Keys.hold(mc.options.keyUse);
		}
		return ticks++ < TIMEOUT_TICKS ? "Eating" : "Paused: Hungry, but eating does not work here";
	}

	/** @param eatAt 0 means never */
	public static boolean hungry(int food, int eatAt) {
		return eatAt > 0 && food <= eatAt;
	}

	/** The hotbar slot with the chosen food, or -1. */
	public static int slot(Inventory inventory) {
		for (int i = 0; i < Inventory.getSelectionSize(); i++) {
			if (isFood(inventory.getItem(i))) {
				return i;
			}
		}
		return -1;
	}

	public static boolean isFood(ItemStack stack) {
		return stack.is(BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(Config.FOOD.get().id)));
	}
}
