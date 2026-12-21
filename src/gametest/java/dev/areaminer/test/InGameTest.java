package dev.areaminer.test;

import com.mojang.blaze3d.platform.InputConstants;
import dev.areaminer.AutoAreaMiner;
import dev.areaminer.Automation;
import dev.areaminer.config.Config;
import dev.areaminer.gui.ClickGui;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;

/** Plays the mod in a real client. Run with ./gradlew runClientGameTest */
public final class InGameTest implements FabricClientGameTest {
	private static final int Y = 100;
	private final Automation miner = AutoAreaMiner.AUTOMATION;
	private ClientGameTestContext context;
	private TestSingleplayerContext world;

	@Override
	public void runTest(ClientGameTestContext context) {
		this.context = context;
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			this.world = world;
			world.getClientWorld().waitForChunksRender();
			command("gamerule fall_damage true");
			command("gamemode survival @a");
			command("effect give @a minecraft:night_vision infinite 0 true");
			scenario("menu", this::menu);
			scenario("minesWholeAreaWith3x3Tool", () -> minesWholeArea(true));
			scenario("minesWholeAreaBlockByBlock", () -> minesWholeArea(false));
			scenario("worksAtTheSlowestCameraSpeed", this::worksAtTheSlowestCameraSpeed);
			scenario("playerInputPausesMining", this::playerInputPausesMining);
			scenario("leavesHiddenLavaClosed", this::leavesHiddenLavaClosed);
			scenario("sealsOpenLava", this::sealsOpenLava);
			scenario("bridgesToTheOtherSide", this::bridgesToTheOtherSide);
			scenario("swapsWornTool", () -> swapsWornTool(false));
			scenario("swapsWornToolWithClicks", () -> swapsWornTool(true));
			scenario("fullInventoryPauses", this::fullInventoryPauses);
			scenario("shopAsksFirst", this::shopAsksFirst);
			scenario("shopBuysCheapestOffer", this::shopBuysCheapestOffer);
			scenario("homeCheckpointAndReturn", this::homeCheckpointAndReturn);
		}
	}

	/** Set SCENARIO=name1,name2 to run only some of them. */
	private void scenario(String name, Runnable body) {
		String only = System.getenv("SCENARIO");
		if (only != null && !List.of(only.split(",")).contains(name)) {
			return;
		}
		context.runOnClient(mc -> {
			miner.stop(mc, "Next test", false);
			mc.setScreen(null);
			Config.reset();
			Config.DEBUG.set(true);
			Config.INPUT_WAIT.set(0.2);
			Config.AIM_SPEED.setText("20, 40");
		});
		FakeServer.area3x3 = true;
		FakeServer.COMMANDS.clear();
		command("clear @a");
		command("effect give @a minecraft:instant_health 1 10 true");
		command("kill @e[type=item]");
		// A floating stone-floored box in clean air
		command("fill -14 " + (Y - 6) + " -14 14 " + (Y + 6) + " 14 air");
		command("fill -14 " + (Y - 1) + " -14 14 " + (Y - 1) + " 14 bedrock");
		command("tp @a 0.5 " + Y + " 0.5 0 0");
		context.waitTicks(10);
		System.out.println("SCENARIO " + name);
		body.run();
		System.out.println("PASSED " + name);
	}

	private void command(String command) {
		world.getServer().runCommand(command);
	}

	private void give(String... items) {
		for (int i = 0; i < items.length; i++) {
			command("item replace entity @a hotbar." + i + " with " + items[i]);
		}
		context.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
		context.waitTicks(5);
	}

	private void start() {
		context.runOnClient(miner::start);
		check(miner.running(), "should have started");
	}

	private void waitForStop(int seconds) {
		try {
			context.waitFor(mc -> !miner.running(), seconds * 20);
		} catch (AssertionError e) {
			context.takeScreenshot("timeout");
			throw new AssertionError("still running: " + miner.status(), e);
		}
	}

	private int count(net.minecraft.world.level.block.Block block, int r, int yFrom, int yTo) {
		return world.getServer().computeOnServer(server -> {
			int found = 0;
			for (BlockPos p : BlockPos.betweenClosed(-r, yFrom, -r, r, yTo, r)) {
				found += server.overworld().getBlockState(p).is(block) ? 1 : 0;
			}
			return found;
		});
	}

	private int carried(net.minecraft.world.item.Item item) {
		return context.computeOnClient(mc -> mc.player.getInventory().countItem(item));
	}

	private static void check(boolean ok, String message) {
		if (!ok) {
			throw new AssertionError(message);
		}
	}

	private void menu() {
		context.getInput().pressKey(AutoAreaMiner.GUI_KEY);
		context.waitForScreen(ClickGui.class);
		context.waitTicks(5);
		context.takeScreenshot("menu");
		// Mouse: flip a switch
		boolean before = Config.SHOW_AREA.get();
		click("Show area", 0.9, 0.5);
		check(Config.SHOW_AREA.get() != before, "switch must react to a click");
		// Type a range, including a bad one first
		click("Aim speed", 0.9, 0.2);
		context.getInput().typeChars("quick");
		context.getInput().pressKey(InputConstants.KEY_RETURN);
		context.waitTicks(2);
		context.takeScreenshot("menu-error");
		context.runOnClient(mc -> ((net.minecraft.client.gui.components.EditBox) mc.screen.getFocused()).setValue("3, 300"));
		context.getInput().pressKey(InputConstants.KEY_RETURN);
		context.waitTick();
		check(Config.AIM_SPEED.text().equals("3 - 90"), "typed range was " + Config.AIM_SPEED.text());
		// Drag a slider to its end
		click("Area radius", 0.99, 0.72);
		check(Config.RADIUS.asInt() >= 22, "slider was " + Config.RADIUS.text());
		context.getInput().pressKey(InputConstants.KEY_ESCAPE);
		context.waitForScreen(null);
		check(java.nio.file.Files.exists(AutoAreaMiner.configFile()), "closing the menu saves");
	}

	/** Scrolls until the row is on screen, then clicks it. */
	private void click(String label, double fx, double fy) {
		context.getInput().setCursorPos(2, 100);
		for (int i = 0; i < 200; i++) {
			int off = context.computeOnClient(mc -> mc.screen.children().stream()
					.filter(c -> c instanceof AbstractWidget w && w.getMessage().getString().startsWith(label)).map(c -> (AbstractWidget) c)
					.findFirst().map(w -> w.getY() < 0 ? -1 : w.getBottom() > mc.screen.height ? 1 : 0).orElse(0));
			if (off == 0) {
				break;
			}
			context.getInput().scroll(-off);
			context.waitTick();
		}
		double[] at = context.computeOnClient(mc -> {
			for (GuiEventListener child : mc.screen.children()) {
				if (child instanceof AbstractWidget w && w.getMessage().getString().startsWith(label)) {
					double scale = mc.getWindow().getGuiScale();
					return new double[] {(w.getX() + w.getWidth() * fx) * scale, (w.getY() + w.getHeight() * fy) * scale};
				}
			}
			throw new AssertionError("no widget " + label);
		});
		context.getInput().setCursorPos(at[0], at[1]);
		context.waitTick();
		context.getInput().pressMouse(0);
		context.waitTicks(2);
	}

	private void minesWholeArea(boolean tool3x3) {
		FakeServer.area3x3 = tool3x3;
		command("fill -5 " + Y + " -5 5 " + (Y + 2) + " 5 deepslate");
		command("fill 0 " + Y + " 0 0 " + (Y + 1) + " 0 air");
		give("netherite_pickaxe[enchantments={efficiency:5}]");
		context.runOnClient(mc -> {
			Config.TOOL_MODE.set(tool3x3 ? Config.ToolMode.AREA_3X3 : Config.ToolMode.SINGLE);
			Config.RADIUS.set(tool3x3 ? 4.0 : 2.0);
		});
		start();
		context.waitTicks(100);
		context.takeScreenshot("mining-" + (tool3x3 ? "3x3" : "single"));
		waitForStop(150);
		int left = count(Blocks.DEEPSLATE, tool3x3 ? 4 : 2, Y, Y + 2);
		check(left == 0, left + " blocks left, " + miner.status());
		check(count(Blocks.BEDROCK, 5, Y - 1, Y - 1) == 121, "floor must stay");
		check(miner.status().equals("Area finished"), miner.status());
	}

	private void worksAtTheSlowestCameraSpeed() {
		command("fill -1 " + Y + " -3 1 " + (Y + 2) + " -3 deepslate"); // right behind the player
		give("netherite_pickaxe[enchantments={efficiency:5}]");
		context.runOnClient(mc -> {
			Config.AIM_SPEED.setText("1");
			Config.HUMANIZE.set(true);
			Config.HUMANIZE_AMOUNT.set(100.0);
		});
		start();
		waitForStop(40);
		check(count(Blocks.DEEPSLATE, 5, Y, Y + 2) == 0, miner.status());
	}

	private void playerInputPausesMining() {
		command("fill -5 " + Y + " 2 5 " + (Y + 2) + " 5 deepslate");
		give("netherite_pickaxe");
		start();
		context.waitFor(mc -> miner.status().equals("Mining"));
		context.getInput().holdKey(o -> o.keyDown);
		context.waitTicks(3);
		check(miner.status().equals("Paused: You have control"), miner.status());
		check(context.computeOnClient(mc -> !mc.options.keyAttack.isDown() && mc.options.keyDown.isDown()), "player keys win");
		context.getInput().releaseKey(o -> o.keyDown);
		context.waitFor(mc -> !miner.status().startsWith("Paused"));
		context.runOnClient(mc -> mc.player.turn(200, 0));
		context.waitTicks(2);
		check(miner.status().equals("Paused: You have control"), "moving the mouse pauses, was " + miner.status());
		context.waitFor(mc -> !miner.status().startsWith("Paused"));
		context.getInput().pressKey(AutoAreaMiner.TOGGLE_KEY);
		context.waitTicks(2);
		check(!miner.running(), "toggle key stops");
		check(context.computeOnClient(mc -> !mc.options.keyAttack.isDown() && !mc.options.keyUp.isDown()), "keys released");
	}

	private void leavesHiddenLavaClosed() {
		FakeServer.area3x3 = false;
		command("fill -1 " + Y + " 2 1 " + (Y + 2) + " 5 deepslate");
		command("setblock 0 " + (Y + 1) + " 4 lava");
		give("netherite_pickaxe[enchantments={efficiency:5}]", "deepslate 32");
		context.runOnClient(mc -> Config.TOOL_MODE.set(Config.ToolMode.SINGLE));
		start();
		waitForStop(60);
		unhurt();
		check(count(Blocks.LAVA, 14, Y - 1, Y + 3) == 1, "lava must not spread");
		check(count(Blocks.DEEPSLATE, 5, Y, Y + 2) == 5, "only the blocks holding it stay, " + miner.status());
		check(miner.status().equals("Finished, 5 blocks not safely reachable"), miner.status());
	}

	private void sealsOpenLava() {
		FakeServer.area3x3 = false;
		command("fill -14 " + (Y - 2) + " -14 14 " + (Y - 2) + " 14 bedrock");
		command("fill -2 " + (Y - 1) + " -2 2 " + (Y - 1) + " 2 deepslate");
		command("setblock 0 " + (Y - 1) + " 2 lava");
		give("netherite_pickaxe[enchantments={efficiency:5}]", "deepslate 32");
		context.runOnClient(mc -> {
			Config.TOOL_MODE.set(Config.ToolMode.SINGLE);
			Config.RADIUS.set(2.0);
			Config.DOWN.set(1.0);
		});
		start();
		context.waitTicks(200);
		context.takeScreenshot("lava");
		waitForStop(60);
		unhurt();
		check(count(Blocks.LAVA, 14, Y - 2, Y + 1) == 0, "lava must be sealed");
		check(count(Blocks.DEEPSLATE, 2, Y - 1, Y - 1) == 1, "only the support block stays, had " + count(Blocks.DEEPSLATE, 2, Y - 1, Y - 1) + ", " + miner.status());
	}

	private void unhurt() {
		check(context.computeOnClient(mc -> mc.player.isAlive() && mc.player.getHealth() == mc.player.getMaxHealth()), "must not be hurt");
	}

	private void bridgesToTheOtherSide() {
		command("fill -14 " + (Y - 1) + " 2 14 " + (Y - 1) + " 4 air");
		command("fill -1 " + Y + " 9 1 " + (Y + 1) + " 9 deepslate");
		give("netherite_pickaxe[enchantments={efficiency:5}]", "deepslate 32");
		context.runOnClient(mc -> Config.RADIUS.set(9.0));
		start();
		waitForStop(60);
		check(count(Blocks.DEEPSLATE, 9, Y, Y + 1) == 0, "far wall must be mined, " + miner.status());
		int bridge = count(Blocks.DEEPSLATE, 9, Y - 1, Y - 1);
		check(bridge == 3, "bridge must stay, had " + bridge);
		context.takeScreenshot("bridge");
	}

	private void swapsWornTool(boolean clicks) {
		command("fill -3 " + Y + " 3 3 " + (Y + 2) + " 4 deepslate");
		give("netherite_pickaxe[damage=2025]");
		command("item replace entity @a inventory.5 with netherite_pickaxe[enchantments={efficiency:5}]");
		context.runOnClient(mc -> Config.CLICK_SWAPS.set(clicks));
		context.waitTicks(5);
		start();
		waitForStop(60);
		check(count(Blocks.DEEPSLATE, 5, Y, Y + 2) == 0, "mined with the new tool, " + miner.status());
		check(context.computeOnClient(mc -> mc.player.getInventory().getItem(0).getDamageValue() < 2025
				&& mc.player.getInventory().getItem(14).getDamageValue() == 2025), "old tool must be in the backpack, unused");
	}

	private void fullInventoryPauses() {
		command("fill -3 " + Y + " 3 3 " + (Y + 2) + " 4 deepslate");
		give("netherite_pickaxe");
		for (int i = 1; i < 9; i++) {
			command("item replace entity @a hotbar." + i + " with dirt 64");
		}
		for (int i = 0; i < 27; i++) {
			command("item replace entity @a inventory." + i + " with dirt 64");
		}
		context.waitTicks(5);
		start();
		context.waitTicks(20);
		check(miner.status().equals("Paused: Inventory full"), miner.status());
		command("item replace entity @a inventory.0 with air");
		context.waitFor(mc -> miner.status().equals("Mining"));
	}

	private void shopSetup(boolean confirm) {
		FakeServer.sold = 0;
		give("netherite_pickaxe");
		context.runOnClient(mc -> {
			Config.SHOP.set(true);
			Config.SHOP_MODE.set(Config.ShopMode.FIND);
			Config.CONFIRM.set(confirm);
			Config.WANTED.setText("deepslate=64");
		});
		start();
		context.waitForScreen(ContainerScreen.class);
	}

	private void shopAsksFirst() {
		shopSetup(true);
		context.waitTicks(40);
		context.takeScreenshot("shop-confirm");
		check(FakeServer.sold == 0, "nothing may be bought without a click");
		click("Skip", 0.5, 0.5);
		context.waitForScreen(null);
		context.waitTicks(20);
		check(FakeServer.sold == 0 && FakeServer.COMMANDS.equals(List.of("ah deepslate")), "one command, no purchase: " + FakeServer.COMMANDS);
	}

	private void shopBuysCheapestOffer() {
		shopSetup(true);
		context.waitTicks(40);
		click("Buy 64x Deepslate for $1,280", 0.5, 0.5);
		context.waitFor(mc -> mc.player.getInventory().countItem(net.minecraft.world.item.Items.DEEPSLATE) == 64);
		context.waitTicks(40);
		check(FakeServer.sold == 1, "bought exactly once, was " + FakeServer.sold);
		check(FakeServer.COMMANDS.size() == 1, "one command, was " + FakeServer.COMMANDS);
	}

	private void homeCheckpointAndReturn() {
		command("fill -3 " + Y + " 3 3 " + (Y + 2) + " 5 deepslate");
		give("netherite_pickaxe");
		context.runOnClient(mc -> Config.USE_HOME.set(true));
		start();
		context.waitTicks(80);
		check(FakeServer.COMMANDS.equals(List.of("delhome 3", "sethome")), "checkpoint was " + FakeServer.COMMANDS);
		command("tp @a 12.5 " + Y + " 0.5");
		context.waitFor(mc -> FakeServer.COMMANDS.contains("home 3"));
		command("tp @a 0.5 " + Y + " 0.5");
		context.waitFor(mc -> miner.status().equals("Mining"));
		check(FakeServer.COMMANDS.size() == 3, "returns once: " + FakeServer.COMMANDS);
	}
}
