package dev.areaminer.gui;

import dev.areaminer.AutoAreaMiner;
import dev.areaminer.Automation;
import dev.areaminer.action.Eater;
import dev.areaminer.action.SelectionWand;
import dev.areaminer.config.Config;
import dev.areaminer.nav.PathSearch.Step;
import dev.areaminer.world.Area;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Status text and world outlines. */
public final class Overlay {
	private static final int ROUTE_COLOR = 0xFFFF3B3B;

	private Overlay() {
	}

	public static void hud(GuiGraphics graphics, DeltaTracker delta) {
		Automation miner = AutoAreaMiner.AUTOMATION;
		Minecraft mc = Minecraft.getInstance();
		if (!miner.running() || mc.player == null || mc.getDebugOverlay().showDebugScreen()) {
			return;
		}
		List<String> lines = new ArrayList<>();
		lines.add((miner.guiding() ? "Mining guide: " : "Auto Area Miner: ") + miner.status());
		if (miner.guiding() && miner.route() != null) {
			lines.add(miner.route().progress());
		}
		if (!miner.shopNote().isEmpty() && !miner.shopNote().equals(miner.status())) {
			lines.add("Shop: " + miner.shopNote());
		}
		if (Config.DEBUG.get()) {
			lines.add("Hits " + miner.mined() + ", path " + miner.walker().remaining().size()
					+ ", target " + (miner.target() == null ? "none" : miner.target().pos().toShortString()));
			lines.add("Hunger " + mc.player.getFoodData().getFoodLevel() + " of 20, " + (miner.guiding() || Config.EAT_AT.asInt() == 0 ? "auto-eat is off" : "eats at " + Config.EAT_AT.asInt()
					+ ", " + Config.FOOD.get() + (Eater.slot(mc.player.getInventory()) < 0 ? " not" : "") + " in the hotbar"));
		}
		int width = lines.stream().mapToInt(mc.font::width).max().orElse(0);
		graphics.fill(4, 4, 20 + width, 8 + lines.size() * 11, 0xB0101211);
		graphics.fill(8, 9, 13, 14, miner.status().startsWith("Paused") ? 0xFFF2C14E : 0xFF6FD98A);
		for (int i = 0; i < lines.size(); i++) {
			graphics.drawString(mc.font, lines.get(i), 16, 8 + i * 11, i == 0 ? 0xFFF2F2F2 : 0xFF9A9A9A, false);
		}
	}

	/** Must run inside a client tick, where the game collects outlines. */
	public static void world(Minecraft mc) {
		Automation miner = AutoAreaMiner.AUTOMATION;
		if (!miner.guiding() && !Config.SHOW_AREA.get() || !miner.running() && !(mc.screen instanceof ClickGui) && !SelectionWand.holding(mc.player)) {
			return;
		}
		int color = Config.ACCENT.get().color;
		Area area = miner.running() ? miner.area() : AutoAreaMiner.SELECTION.outline(mc.level.dimension());
		if (area != null) {
			Gizmos.cuboid(AABB.encapsulatingFullBlocks(area.min(), area.max()), GizmoStyle.stroke(color, 2)).setAlwaysOnTop();
		}
		if (miner.mark() != null) {
			Gizmos.cuboid(new AABB(miner.mark()).inflate(0.01), GizmoStyle.strokeAndFill(color, 2, color & 0x40FFFFFF));
		}
		if (miner.running() && miner.route() != null) {
			List<BlockPos> corners = miner.route().corners();
			for (int i = 1; i < corners.size(); i++) {
				Gizmos.line(Vec3.atBottomCenterOf(corners.get(i - 1)).add(0, 0.1, 0), Vec3.atBottomCenterOf(corners.get(i)).add(0, 0.1, 0), ROUTE_COLOR, 3).setAlwaysOnTop();
			}
		}
		Vec3 last = mc.player.position().add(0, 0.1, 0);
		for (Step step : miner.walker().remaining()) {
			Vec3 next = Vec3.atBottomCenterOf(step.pos()).add(0, 0.1, 0);
			Gizmos.line(last, next, color, 2);
			last = next;
		}
		if (miner.guiding() && miner.walker().active()) {
			Gizmos.cuboid(AABB.ofSize(last, 0.9, 0.1, 0.9), GizmoStyle.strokeAndFill(color, 2, color & 0x40FFFFFF)).setAlwaysOnTop();
		}
	}
}
