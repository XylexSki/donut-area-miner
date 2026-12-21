package dev.areaminer.action;

import dev.areaminer.config.Config;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Random;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.util.Util;
import net.minecraft.world.inventory.ClickType;

/** Moves one stack from the backpack to the hotbar through the normal inventory screen. */
public final class InventoryMover {
	private record Click(int slot, int button, ClickType type) {
	}

	private final Random random = new Random();
	private final Deque<Click> clicks = new ArrayDeque<>();
	private InventoryScreen screen;
	private int from;
	private long nextAt;
	private boolean returnLeftover;

	public boolean busy() {
		return screen != null;
	}

	/** @param from backpack slot 9-35, @param hotbar slot 0-8 */
	public void start(Minecraft mc, int from, int hotbar) {
		InventoryScreen opened = new InventoryScreen(mc.player);
		mc.setScreen(opened);
		if (mc.screen != opened) {
			return; // creative mode swaps in its own screen
		}
		this.screen = opened;
		this.from = from;
		clicks.clear();
		returnLeftover = Config.CLICK_SWAPS.get();
		if (returnLeftover) {
			clicks.add(new Click(from, 0, ClickType.PICKUP));
			clicks.add(new Click(36 + hotbar, 0, ClickType.PICKUP));
		} else {
			clicks.add(new Click(from, hotbar, ClickType.SWAP));
		}
		nextAt = Util.getMillis() + (long) Config.OPEN_WAIT.get().sample(random);
	}

	/** @return true while working */
	public boolean tick(Minecraft mc) {
		if (screen == null) {
			return false;
		}
		if (mc.screen != screen) {
			screen = null; // the player or server closed it
			return false;
		}
		if (Util.getMillis() < nextAt) {
			return true;
		}
		if (clicks.isEmpty() && returnLeftover) {
			returnLeftover = false;
			if (!mc.player.containerMenu.getCarried().isEmpty()) {
				clicks.add(new Click(from, 0, ClickType.PICKUP));
			}
		}
		Click click = clicks.poll();
		if (click == null) {
			screen = null;
			mc.player.closeContainer();
			return false;
		}
		mc.gameMode.handleInventoryMouseClick(mc.player.containerMenu.containerId, click.slot, click.button, click.type, mc.player);
		nextAt = Util.getMillis() + (long) Config.INV_SPEED.get().sample(random);
		return true;
	}

	public void cancel(Minecraft mc) {
		if (screen != null && mc.screen == screen) {
			mc.player.closeContainer();
		}
		screen = null;
	}
}
