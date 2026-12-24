package dev.areaminer.test;

import com.mojang.blaze3d.platform.InputConstants;
import dev.areaminer.AutoAreaMiner;
import dev.areaminer.Automation;
import dev.areaminer.action.Placer;
import dev.areaminer.action.SelectionWand;
import dev.areaminer.config.Config;
import dev.areaminer.gui.ClickGui;
import dev.areaminer.world.Area;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** Plays the mod in a real client. Run with ./gradlew runClientGameTest */
public final class InGameTest implements FabricClientGameTest {
	private static final int Y = 100;
	private final Automation miner = AutoAreaMiner.AUTOMATION;
	private ClientGameTestContext context;
	private TestSingleplayerContext world;
	/** Breaks deepslate in three ticks. */
	private String pickaxe;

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
			scenario("woodenHoeSelects", this::woodenHoeSelects);
			scenario("startNeedsASelection", this::startNeedsASelection);
			scenario("minesWholeAreaWith3x3Tool", () -> minesWholeArea(true));
			scenario("minesWholeAreaBlockByBlock", () -> minesWholeArea(false));
			scenario("minesInLanesLayerByLayer", () -> minesInLanes(true, false));
			scenario("minesInLanesWithoutBlocks", () -> minesInLanes(false, false));
			scenario("flatSelectionGoesDown", () -> minesInLanes(true, true));
			// Ticks until the 3x3 arrives: a normal and a bad connection
			for (int lag : new int[] {3, 8}) {
				scenario("minesInLanesWithLag" + lag, () -> {
					FakeServer.lag = lag;
					minesInLanes(true, true);
				});
			}
			for (Config.Plane kind : new Config.Plane[] {Config.Plane.FACE, Config.Plane.LOOK}) {
				scenario("minesInLanesWith" + kind.name(), () -> {
					FakeServer.kind = kind;
					minesInLanes(true, false);
				});
			}
			// A held button may break nothing else on the way to the next block, not even with a tool that needs no time.
			scenario("minesInLanesWithAnInstantTool", () -> {
				pickaxe = "netherite_pickaxe[enchantments={efficiency:10}]";
				minesInLanes(true, false);
			});
			for (int delay : new int[] {0, 6}) {
				scenario("holdsTheButtonAfter" + delay, () -> holdsTheButton(delay));
			}
			scenario("minesInLanesPastBedrock", this::minesInLanesPastBedrock);
			for (Config.Plane kind : new Config.Plane[] {Config.Plane.FACING, Config.Plane.FACE, Config.Plane.LOOK}) {
				scenario("fillsMissingMiddlesWith" + kind.name(), () -> {
					FakeServer.kind = kind;
					fillsMissingMiddles();
				});
			}
			scenario("fillsMissingMiddlesWithLag", () -> {
				FakeServer.lag = 4;
				fillsMissingMiddles();
			});
			scenario("guideTouchesNothing", this::guideTouchesNothing);
			for (Config.Plane kind : new Config.Plane[] {Config.Plane.FACING, Config.Plane.FACE}) {
				scenario("guideLeadsAPlayerWith" + kind.name(), () -> {
					FakeServer.kind = kind;
					guideLeadsAPlayer();
				});
			}
			scenario("guideShowsWhereToBridge", this::guideShowsWhereToBridge);
			scenario("pit", () -> pit(0, -4, 3, -3, 3));
			scenario("pitWithLag", () -> pit(4, -5, 4, -4, 4));
			scenario("smallPit", () -> pit(0, -2, 1, -2, 1));
			for (Config.Plane kind : new Config.Plane[] {Config.Plane.FACING, Config.Plane.FACE}) {
				scenario("nearestFirstWith" + kind.name(), () -> {
					FakeServer.kind = kind;
					Config.PATTERN.set(Config.Pattern.NEAREST);
					pit(0, -4, 3, -3, 3);
				});
			}
			scenario("walksAroundAWallInOneCurve", this::walksAroundAWallInOneCurve);
			scenario("bigSelections", this::bigSelections);
			scenario("worksAtTheSlowestCameraSpeed", this::worksAtTheSlowestCameraSpeed);
			scenario("playerInputPausesMining", this::playerInputPausesMining);
			scenario("leavesHiddenLavaClosed", this::leavesHiddenLavaClosed);
			scenario("sealsOpenLava", this::sealsOpenLava);
			scenario("bridgesToTheOtherSide", this::bridgesToTheOtherSide);
			scenario("swapsWornTool", () -> swapsWornTool(false));
			scenario("swapsWornToolWithClicks", () -> swapsWornTool(true));
			scenario("fullInventoryPauses", this::fullInventoryPauses);
			scenario("eatsAndGoesOn", this::eatsAndGoesOn);
			scenario("pausesWithoutTheChosenFood", this::pausesWithoutTheChosenFood);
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
			AutoAreaMiner.SELECTION.clear();
		});
		pickaxe = "netherite_pickaxe[enchantments={efficiency:5}]";
		FakeServer.area3x3 = true;
		FakeServer.kind = Config.Plane.FACING;
		FakeServer.lag = 0;
		FakeServer.HITS.clear();
		FakeServer.BROKEN.clear();
		FakeServer.COMMANDS.clear();
		command("clear @a");
		command("effect give @a minecraft:instant_health 1 10 true");
		hunger(20);
		command("kill @e[type=item]");
		// A floating stone-floored box in clean air
		command("fill -14 " + (Y - 6) + " -14 14 " + (Y + 6) + " 14 air");
		command("fill -14 " + (Y - 1) + " -14 14 " + (Y - 1) + " 14 bedrock");
		command("tp @a 0.5 " + Y + " 0.5 0 0");
		context.waitTicks(10);
		select(-5, Y, -5, 5, Y + 2, 5);
		System.out.println("SCENARIO " + name);
		body.run();
		System.out.println("PASSED " + name);
	}

	private void select(int x1, int y1, int z1, int x2, int y2, int z2) {
		context.runOnClient(mc -> {
			AutoAreaMiner.SELECTION.set(1, new BlockPos(x1, y1, z1), mc.level.dimension());
			AutoAreaMiner.SELECTION.set(2, new BlockPos(x2, y2, z2), mc.level.dimension());
		});
	}

	private Area selected() {
		return context.computeOnClient(mc -> AutoAreaMiner.SELECTION.area(mc.level.dimension()));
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

	private void hunger(int food) {
		world.getServer().runOnServer(server -> server.getPlayerList().getPlayers().forEach(p -> {
			p.getFoodData().setFoodLevel(food);
			p.getFoodData().setSaturation(food == 20 ? 20 : 0);
		}));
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

	private int count(Block block, int r, int yFrom, int yTo) {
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
		click("Max drop", 0.99, 0.72);
		check(Config.MAX_DROP.asInt() == 3, "slider was " + Config.MAX_DROP.text());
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

	/** Uses real mouse clicks from start to end. */
	private void woodenHoeSelects() {
		BlockPos chest = new BlockPos(0, Y + 1, 3);
		BlockPos grass = new BlockPos(-3, Y + 1, 0);
		context.runOnClient(mc -> AutoAreaMiner.SELECTION.clear());
		command("setblock 0 " + (Y + 1) + " 3 chest");
		command("setblock -3 " + (Y + 1) + " 0 grass_block");
		give("wooden_hoe", "stick");
		context.getInput().holdMouseFor(0, 60); // long enough to break the chest
		check(selected() == null, "one corner is not a selection");
		check(context.computeOnClient(mc -> AutoAreaMiner.SELECTION.outline(mc.level.dimension())).equals(Area.between(chest, chest)), "left-click sets position 1");
		check(blockAt(chest) == Blocks.CHEST, "the hoe must not break blocks");
		context.runOnClient(miner::start);
		check(!miner.running(), "half a selection must not start");

		context.getInput().pressMouse(1);
		context.waitTicks(10);
		check(selected().equals(Area.between(chest, chest)), "right-click sets position 2, was " + selected());
		check(context.computeOnClient(mc -> mc.screen == null), "the hoe must not open chests");
		command("tp @a 0.5 " + Y + " 0.5 90 0");
		context.waitTicks(10);
		context.getInput().holdMouse(1);
		context.waitTicks(5);
		check(selected().equals(Area.between(chest, grass)), "position 2 moves, was " + selected());
		check(blockAt(grass) == Blocks.GRASS_BLOCK, "the hoe must not till the ground");
		command("tp @a 0.5 " + Y + " 0.5 0 0");
		context.waitTicks(15);
		check(selected().equals(Area.between(chest, grass)), "holding the button sets one corner only, was " + selected());
		context.getInput().releaseMouse(1);
		context.takeScreenshot("selection");
		context.getInput().setCursorPos(2, 100);

		// Anything but the main-hand hoe works as before
		command("tp @a 0.5 " + Y + " 0.5 0 0");
		command("item replace entity @a weapon.offhand with wooden_hoe");
		context.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(1));
		context.waitTicks(10);
		context.getInput().pressMouse(1);
		context.waitForScreen(ContainerScreen.class);
		context.setScreen(() -> null);
		context.waitTicks(5);
		context.getInput().holdMouseFor(0, 120);
		context.waitTicks(5);
		check(blockAt(chest) == Blocks.AIR, "other items still break blocks");
		check(selected().equals(Area.between(chest, grass)), "other items leave the selection alone");

		// The hoe itself still hits mobs
		command("summon pig 0.5 " + Y + " 2.5 {NoAI:1b}");
		context.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
		command("tp @a 0.5 " + Y + " 0.5 0 30");
		context.waitTicks(20);
		context.getInput().pressMouse(0);
		context.waitTicks(5);
		check(world.getServer().computeOnServer(server -> server.overworld().getEntities(EntityType.PIG, p -> p.getHealth() < p.getMaxHealth()).size()) == 1,
				"the hoe still hits mobs");
		command("kill @e[type=pig]");
	}

	private Block blockAt(BlockPos pos) {
		return world.getServer().computeOnServer(server -> server.overworld().getBlockState(pos).getBlock());
	}

	private void startNeedsASelection() {
		command("fill 9 " + Y + " 0 9 " + (Y + 2) + " 0 deepslate");
		give("netherite_pickaxe", "wooden_hoe");
		context.runOnClient(mc -> AutoAreaMiner.SELECTION.clear());
		refused("nothing is selected");
		select(9, Y, 0, 9, Y + 2, 0);
		refused("too far from the selection");
		command("tp @a 5.5 " + Y + " 0.5 -90 0");
		context.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(1));
		context.waitTicks(10);
		refused("the wooden hoe is not a mining tool");
		context.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
		start();
		context.waitFor(mc -> miner.status().equals("Mining"));
		// The hoe cannot change the area while mining
		Area before = selected();
		context.getInput().holdKey(o -> o.keyShift);
		context.waitFor(mc -> miner.status().startsWith("Paused"));
		context.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(1));
		context.getInput().pressMouse(0);
		context.waitTicks(2);
		check(miner.running() && SelectionWand.holding(context.computeOnClient(mc -> mc.player)), "the hoe was in hand");
		check(selected().equals(before), "no change while mining, was " + selected());
		context.getInput().releaseKey(o -> o.keyShift);
		waitForStop(60);
		check(count(Blocks.DEEPSLATE, 14, Y, Y + 2) == 0, "a wall is mined from outside, " + miner.status());

		command("execute in minecraft:the_nether run tp @a 0.5 " + Y + " 0.5");
		context.waitFor(mc -> mc.level != null && mc.level.dimension() == Level.NETHER && mc.screen == null, 1200);
		context.waitTicks(20);
		refused("the selection is in the overworld");
		check(selected() == null, "no selection in the nether");
		command("execute in minecraft:overworld run tp @a 0.5 " + Y + " 0.5");
		context.waitFor(mc -> mc.level != null && mc.level.dimension() == Level.OVERWORLD && mc.screen == null, 1200);
		context.waitTicks(20);
		check(before.equals(selected()), "still there after coming back");
	}

	private void refused(String why) {
		context.runOnClient(miner::start);
		check(!miner.running(), "must not start: " + why);
	}

	private void minesWholeArea(boolean tool3x3) {
		FakeServer.area3x3 = tool3x3;
		command("fill -5 " + Y + " -5 5 " + (Y + 2) + " 5 deepslate");
		command("fill 0 " + Y + " 0 0 " + (Y + 1) + " 0 air");
		give("netherite_pickaxe[enchantments={efficiency:5}]", "deepslate 32");
		context.runOnClient(mc -> {
			Config.TOOL_MODE.set(tool3x3 ? Config.ToolMode.AREA_3X3 : Config.ToolMode.SINGLE);
		});
		int r = tool3x3 ? 4 : 2;
		select(-r, Y, -r, r, Y + 2, r);
		start();
		context.waitTicks(100);
		context.takeScreenshot("mining-" + (tool3x3 ? "3x3" : "single"));
		waitForStop(150);
		int left = count(Blocks.DEEPSLATE, r, Y, Y + 2);
		check(left == 0, left + " blocks left, " + miner.status());
		check(count(Blocks.BEDROCK, 5, Y - 1, Y - 1) == 121, "floor must stay");
		stayedInside();
		check(miner.status().equals("Area finished"), miner.status());
	}

	/** Two layers in solid rock, started on top. Nothing around or below may break. */
	private void pit(int lag, int x1, int x2, int z1, int z2) {
		FakeServer.lag = lag;
		command("fill -8 " + (Y - 1) + " -8 8 " + (Y + 5) + " 8 deepslate");
		command("tp @a " + (x1 + 0.5) + " " + (Y + 6) + " " + (z1 + 0.5) + " 0 0");
		give("netherite_pickaxe[enchantments={efficiency:5}]", "cobblestone 32");
		Config.SUPPORT.set(Config.Support.COBBLESTONE);
		select(x1, Y, z1, x2, Y + 5, z2);
		context.waitTicks(10);
		int[] mining = new int[2];
		start();
		context.waitFor(mc -> {
			if (miner.status().equals("Mining")) {
				mining[0]++;
				mining[1] += mc.options.keyAttack.isDown() ? 1 : 0;
			}
			return !miner.running();
		}, 150 * 20);
		context.takeScreenshot("pit" + lag);
		context.waitTicks(20);
		System.out.println(hits() + ", left click held " + mining[1] + " of " + mining[0] + " mining ticks");
		stayedInside();
		unhurt();
		int blocks = (x2 - x1 + 1) * (z2 - z1 + 1) * 6;
		int left = count(Blocks.DEEPSLATE, 8, Y - 1, Y + 5) - 17 * 17 * 7 + blocks;
		reported(left);
		if (Config.PATTERN.get() == Config.Pattern.LANES) {
			check(left == 0, "exactly the area is gone, " + miner.status());
			check(count(Blocks.COBBLESTONE, 8, Y - 1, Y + 6) == 0, "the lanes leave no placed blocks behind");
		} else {
			check(left < 5, miner.status());
		}
	}

	private static String hits() {
		List<Integer> gaps = new ArrayList<>();
		for (int i = 1; i < FakeServer.HITS.size(); i++) {
			gaps.add(FakeServer.HITS.get(i) - FakeServer.HITS.get(i - 1));
		}
		return "Hits " + FakeServer.HITS.size() + ", ticks between them " + gaps;
	}

	private void reported(int left) {
		check(miner.status().startsWith(left == 0 ? "Area finished" : "Finished, " + left + " block"), left + " are left, " + miner.status());
	}

	/** Own blocks are the only ones that may break outside the area. */
	private void stayedInside() {
		Area area = context.computeOnClient(mc -> miner.area());
		List<BlockPos> outside = FakeServer.BROKEN.stream().filter(p -> !area.contains(p) && p.getY() <= Y + 5).toList();
		check(outside.isEmpty(), "broke blocks outside the area: " + outside);
	}

	/** Blocks that cannot be mined stand in the last layer, two of them right where it is entered. The rest is still done lane by lane. */
	private void minesInLanesPastBedrock() {
		command("fill -8 " + (Y - 1) + " -8 8 " + (Y + 5) + " 8 deepslate");
		command("fill 3 " + Y + " 4 3 " + (Y + 1) + " 4 bedrock");
		command("setblock -3 " + Y + " 0 bedrock");
		command("setblock 3 " + Y + " -1 bedrock");
		command("tp @a -3.5 " + (Y + 6) + " -4.5 0 0");
		give("netherite_pickaxe[enchantments={efficiency:5}]", "deepslate 32");
		select(-4, Y, -5, 4, Y + 5, 5);
		context.waitTicks(10);
		int[] last = new int[2];
		start();
		context.waitFor(mc -> {
			if (mc.player.getY() < Y + 1) {
				last[0]++;
				last[1] += miner.status().equals("Mining") || miner.status().equals("Walking the lane") ? 1 : 0;
			}
			return !miner.running();
		}, 90 * 20);
		System.out.println(hits() + ", last layer " + last[0] + " ticks, " + last[1] + " in lanes");
		stayedInside();
		unhurt();
		check(count(Blocks.BEDROCK, 5, Y, Y + 1) == 4, "bedrock stays");
		reported(count(Blocks.DEEPSLATE, 8, Y - 1, Y + 5) - 17 * 17 * 7 + 9 * 11 * 6);
		check(last[1] > 0.8 * last[0], "only " + last[1] + " of " + last[0] + " ticks in the lanes");
	}

	/**
	 * An 8 x 7 platform, two layers high, started on top of its first corner.
	 * @param flat select only the blocks the player stands on
	 */
	private void minesInLanes(boolean withBlocks, boolean flat) {
		command("fill -4 " + Y + " -3 3 " + (Y + 5) + " 3 deepslate");
		command("tp @a -3.5 " + (Y + 6) + " -2.5 0 0");
		give(pickaxe, withBlocks ? "deepslate 32" : "stick");
		select(-4, flat ? Y + 5 : Y, -3, 3, Y + 5, 3);
		context.waitTicks(10);
		List<String> steps = new ArrayList<>();
		List<BlockPos> top = new ArrayList<>();
		List<BlockPos> bottom = new ArrayList<>();
		List<Float> pitch = new ArrayList<>();
		start();
		Predicate<Minecraft> stopped = mc -> {
			if (steps.isEmpty() || !steps.getLast().equals(miner.status())) {
				steps.add(miner.status());
			}
			BlockPos feet = mc.player.blockPosition();
			// Columns and rows as in the drawing, both from 1
			BlockPos cell = new BlockPos(feet.getX() + 5, 0, feet.getZ() + 4);
			check(cell.getX() >= 1 && cell.getX() <= 8 && cell.getZ() >= 1 && cell.getZ() <= 7, "walked off the edge at " + feet.toShortString());
			List<BlockPos> walked = feet.getY() == Y + 3 ? top : bottom;
			if ((feet.getY() == Y + 3 || feet.getY() == Y) && (walked.isEmpty() || !walked.getLast().equals(cell))) {
				walked.add(cell);
			}
			if (walked.size() > 4 && miner.status().equals("Mining")) {
				pitch.add(mc.player.getXRot());
			}
			return !miner.running();
		};
		try {
			context.waitFor(mc -> stopped.test(mc) || top.size() == 9, 60 * 20);
			context.takeScreenshot("lanes" + (withBlocks ? flat ? "-flat" : "" : "-without-blocks"));
			context.waitFor(stopped, 90 * 20);
		} finally {
			System.out.println("Steps " + steps + "\nTop " + top + "\nBottom " + bottom + "\n" + hits());
		}
		stayedInside();
		unhurt();
		followsTheDrawing(top, false);
		if (!flat) {
			followsTheDrawing(bottom, true);
		}
		check(Collections.max(pitch) < 18, "the camera must stay level between blocks, looked down to " + Collections.max(pitch));
		List<String> change = withBlocks ? List.of("Placing a block", "Breaking the placed block", "Walking to the next layer", "Breaking another block")
				: List.of("Opening the next layer", "Walking to the next layer", "Breaking another block");
		int first = Collections.indexOfSubList(steps, change);
		int second = Collections.lastIndexOfSubList(steps, change);
		check(first >= 0 && (flat || second > first), "each layer starts with " + change);
		// Digging down, a tool that cuts flat takes the first middle block of the layer along. That one is filled in.
		int each = withBlocks && FakeServer.kind != Config.Plane.FACING ? 2 : 1;
		check(steps.stream().filter(change.getFirst()::equals).count() == (flat ? 1 : 2) * each, "nothing else is placed or opened");
		check(count(Blocks.DEEPSLATE, 5, Y + 3, Y + 6) == 0, "blocks left, " + miner.status());
		int left = count(Blocks.DEEPSLATE, 5, Y, Y + 2) - (flat ? 8 * 7 * 3 : 0);
		// Without a placed block, up to three can only be hit together with the ground under the area.
		check(left >= 0 && left <= (withBlocks ? 0 : 3), left + " left, " + miner.status());
		reported(left);
	}

	/** One lane straight ahead: the button goes down once, after the delay, and stays down until the end. */
	private void holdsTheButton(int delay) {
		Config.CLICK_DELAY.set((double) delay);
		command("fill -1 " + Y + " 0 1 " + (Y + 2) + " 5 deepslate");
		command("tp @a 0.5 " + Y + " -2.5 0 0");
		give(pickaxe);
		select(-1, Y, 0, 1, Y + 2, 5);
		context.waitTicks(10);
		int[] seen = new int[3]; // ticks before the first press, presses, held in the last tick
		start();
		context.waitFor(mc -> {
			int held = mc.options.keyAttack.isDown() ? 1 : 0;
			seen[0] += miner.status().equals("Mining") && seen[1] + held == 0 ? 1 : 0;
			seen[1] += held > seen[2] ? 1 : 0;
			seen[2] = held;
			return !miner.running();
		}, 30 * 20);
		System.out.println(hits() + ", pressed " + seen[1] + " times, first after " + seen[0] + " ticks");
		check(FakeServer.HITS.size() == 6 && count(Blocks.DEEPSLATE, 6, Y, Y + 2) == 0, "one hit for each slice, " + miner.status());
		check(seen[1] == 1, "pressed " + seen[1] + " times");
		check(seen[0] >= delay && seen[0] <= delay + 2, "pressed after " + seen[0] + " ticks");
	}

	/** Six wide and nine long, entered from its open side. The middle block of three slices is gone, once two in a row. */
	private void fillsMissingMiddles() {
		command("fill -3 " + Y + " -4 2 " + (Y + 2) + " 4 deepslate");
		List<BlockPos> holes = List.of(new BlockPos(-2, Y + 1, -2), new BlockPos(-2, Y + 1, 1), new BlockPos(-2, Y + 1, 2), new BlockPos(1, Y + 1, -1));
		for (BlockPos hole : holes) {
			command("setblock " + hole.getX() + " " + hole.getY() + " " + hole.getZ() + " air");
		}
		command("tp @a -1.5 " + Y + " -6.5 0 0");
		give("netherite_pickaxe[enchantments={efficiency:5}]", "deepslate 32");
		select(-3, Y, -4, 2, Y + 2, 4);
		context.waitTicks(10);
		List<BlockPos> placed = new ArrayList<>();
		start();
		context.waitFor(mc -> {
			for (BlockPos hole : holes) {
				if (mc.level.getBlockState(hole).is(Blocks.DEEPSLATE) && !placed.contains(hole)) {
					placed.add(hole);
				}
			}
			return !miner.running();
		}, 60 * 20);
		System.out.println(hits() + ", filled " + placed);
		stayedInside();
		unhurt();
		check(miner.status().equals("Area finished") && count(Blocks.DEEPSLATE, 5, Y, Y + 2) == 0, "all clear, " + miner.status());
		check(placed.equals(holes), "every hole is filled, in the order of the lanes: " + placed);
		// 6 x 9 x 3 blocks, nine at a time
		check(FakeServer.HITS.size() == 18, "each hit takes a full 3x3, took " + FakeServer.HITS.size());
	}

	/** Everything that would make the miner act is switched on, and still nothing may happen. */
	private void guideTouchesNothing() {
		command("fill -4 " + Y + " -3 3 " + (Y + 5) + " 3 deepslate");
		command("tp @a -3.5 " + (Y + 6) + " -2.5 0 20");
		give("netherite_pickaxe", "cooked_beef 8", "deepslate 2");
		hunger(4);
		select(-4, Y, -3, 3, Y + 5, 3);
		Config.USE_HOME.set(true);
		Config.SHOP.set(true);
		Config.WANTED.setText("deepslate=64");
		Config.GUIDE.set(true);
		context.waitTicks(10);
		Vec3 before = context.computeOnClient(mc -> mc.player.position());
		start();
		Config.GUIDE.set(false); // a switch in the menu must not take over the player
		for (int i = 0; i < 100; i++) {
			context.waitTick();
			context.runOnClient(mc -> {
				check(miner.guiding() && miner.route() != null, "shows what to do, " + miner.status());
				check(mc.player.position().equals(before) && mc.player.getYRot() == 0 && mc.player.getXRot() == 20, "moved the player");
				check(mc.screen == null && mc.player.getInventory().getSelectedSlot() == 0 && !mc.player.isUsingItem(), "touched the inventory");
				for (var key : List.of(mc.options.keyUp, mc.options.keyDown, mc.options.keyLeft, mc.options.keyRight, mc.options.keyJump, mc.options.keyShift,
						mc.options.keySprint, mc.options.keyAttack, mc.options.keyUse)) {
					check(!key.isDown(), "pressed " + key.getName());
				}
			});
		}
		context.takeScreenshot("guide");
		check(miner.mark() != null || miner.walker().active(), "shows what to do, " + miner.status());
		command("tp @a 12.5 " + Y + " 0.5");
		context.waitFor(mc -> miner.status().equals("Paused: Go back to your selection"));
		command("tp @a 0.5 " + (Y + 6) + " 0.5");
		context.waitFor(mc -> !miner.status().startsWith("Paused"));
		command("clear @a netherite_pickaxe");
		context.waitFor(mc -> miner.status().equals("Paused: Tool missing or worn out"));
		check(FakeServer.HITS.isEmpty() && FakeServer.COMMANDS.isEmpty() && miner.running(), "did something: " + FakeServer.HITS + FakeServer.COMMANDS);
	}

	private void guideShowsWhereToBridge() {
		command("fill -14 " + (Y - 1) + " 2 14 " + (Y - 1) + " 4 air");
		command("fill -1 " + Y + " 9 1 " + (Y + 1) + " 9 deepslate");
		give("netherite_pickaxe[enchantments={efficiency:5}]", "deepslate 32");
		Config.GUIDE.set(true);
		select(-9, Y, -9, 9, Y + 2, 9);
		context.waitTicks(10);
		List<String> told = doWhatItSays();
		unhurt();
		check(told.contains("Walk along the line, place a block at the mark"), "shows the gap");
		check(count(Blocks.DEEPSLATE, 9, Y, Y + 1) == 0, "the far wall is mined, " + miner.status());
		check(count(Blocks.DEEPSLATE, 9, Y - 1, Y - 1) == 3, "the bridge is three blocks long and stays");
	}

	private void guideLeadsAPlayer() {
		command("fill -8 " + (Y - 1) + " -8 8 " + (Y + 5) + " 8 deepslate");
		command("tp @a -3.5 " + (Y + 6) + " -2.5 0 0");
		give("netherite_pickaxe[enchantments={efficiency:5}]", "cobblestone 32");
		Config.SUPPORT.set(Config.Support.COBBLESTONE);
		Config.GUIDE.set(true);
		select(-4, Y, -3, 3, Y + 5, 3);
		context.waitTicks(10);
		List<String> told = doWhatItSays();
		stayedInside();
		unhurt();
		int left = count(Blocks.DEEPSLATE, 8, Y - 1, Y + 5) - 17 * 17 * 7 + 8 * 7 * 6;
		reported(left);
		check(left == 0, left + " left, " + miner.status());
		check(told.contains("Place a block at the mark"), "opens the next layer with a block");
	}

	/** The test is the player here: it does what the guide says, with a real mouse. */
	private List<String> doWhatItSays() {
		List<String> told = new ArrayList<>();
		start();
		for (int i = 0; i < 600 && miner.running(); i++) {
			String now = context.computeOnClient(mc -> miner.status());
			if (told.isEmpty() || !told.getLast().equals(now)) {
				told.add(now);
			}
			BlockPos mark = context.computeOnClient(mc -> miner.mark());
			if (now.startsWith("Walk along")) {
				command("setblock " + mark.getX() + " " + mark.getY() + " " + mark.getZ() + " deepslate");
				context.waitTicks(3);
				check(!mark.equals(context.computeOnClient(mc -> miner.mark())), "sees the block in the gap at " + mark);
			} else if (mark != null) {
				boolean mine = now.startsWith("Mine");
				context.runOnClient(mc -> {
					mc.player.getInventory().setSelectedSlot(mine ? 0 : 1);
					mc.player.lookAt(EntityAnchorArgument.Anchor.EYES, mine ? miner.target().point() : new Placer(null, null).findFace(mc.player, mark).getLocation());
				});
				context.waitTicks(2);
				if (mine) {
					context.getInput().holdMouse(0);
					for (int t = 0; t < 60 && mark.equals(context.computeOnClient(mc -> miner.mark())); t++) {
						context.waitTick();
					}
					context.getInput().releaseMouse(0);
				} else {
					context.getInput().pressMouse(1);
					context.waitTicks(5);
				}
				check(!mark.equals(context.computeOnClient(mc -> miner.mark())) || mine != miner.status().startsWith("Mine"), "goes on after " + now + " at " + mark);
			} else if (now.startsWith("Walk")) {
				BlockPos to = context.computeOnClient(mc -> miner.walker().remaining().getLast().pos());
				// Not in the middle, like anybody
				command("tp @a " + (to.getX() + 0.7) + " " + to.getY() + " " + (to.getZ() + 0.35));
				context.waitTicks(5);
			} else {
				context.waitTicks(2);
			}
			if (i == 20) {
				context.takeScreenshot("guide-mining");
			}
		}
		context.waitTicks(10);
		System.out.println("Told " + told.size() + " times: " + told);
		check(!miner.running(), "the guide never ended, " + miner.status());
		return told;
	}

	/** The snake of the drawing: up to row 6, across, down to row 2, across. Lanes are in the middle of what they clear. The next layer goes back the same way. */
	private static void followsTheDrawing(List<BlockPos> walked, boolean backwards) {
		List<BlockPos> drawn = new ArrayList<>();
		int[][] corners = {{2, 2}, {2, 6}, {4, 6}, {4, 2}, {7, 2}, {7, 6}};
		for (int i = 1; i < corners.length; i++) {
			BlockPos to = new BlockPos(corners[i][0], 0, corners[i][1]);
			for (BlockPos p = new BlockPos(corners[i - 1][0], 0, corners[i - 1][1]); !p.equals(to); p = p.offset(Integer.signum(to.getX() - p.getX()), 0, Integer.signum(to.getZ() - p.getZ()))) {
				drawn.add(p);
			}
		}
		drawn.add(new BlockPos(7, 0, 6));
		if (backwards) {
			Collections.reverse(drawn);
		}
		// Both ends reach the edge row, and the last blocks are within reach before the lane ends.
		List<BlockPos> lanes = walked.stream().filter(p -> p.getZ() != 1 && p.getZ() != 7).toList();
		int length = drawn.size() - 3;
		check(lanes.size() >= length && lanes.subList(0, length).equals(drawn.subList(0, length)), "left the drawn route: " + walked);
	}

	/** The shortest way is about 23 blocks. Along the block grid it would be more than 30. */
	private void walksAroundAWallInOneCurve() {
		command("fill -3 " + Y + " -14 -3 " + (Y + 2) + " 2 bedrock");
		command("setblock 9 " + (Y + 1) + " 8 deepslate");
		command("tp @a -8.5 " + Y + " -8.5 0 40");
		give("netherite_pickaxe[enchantments={efficiency:5}]");
		select(-9, Y, -9, 9, Y + 2, 9);
		double[] walked = new double[1];
		Vec3[] last = {context.computeOnClient(mc -> mc.player.position())};
		List<Float> pitch = new ArrayList<>();
		start();
		context.waitFor(mc -> {
			walked[0] += mc.player.position().distanceTo(last[0]);
			last[0] = mc.player.position();
			pitch.add(mc.player.getXRot());
			if (pitch.size() == 80) {
				System.out.println("Halfway at " + last[0] + " looking " + mc.player.getYRot() + ", " + mc.player.getXRot());
			}
			return !miner.running();
		}, 40 * 20);
		System.out.println("Walked " + walked[0] + " blocks in " + pitch.size() + " ticks");
		check(count(Blocks.DEEPSLATE, 14, Y, Y + 2) == 0, "the block is mined, " + miner.status());
		check(walked[0] < 27, "took a detour of " + walked[0] + " blocks");
		check(Collections.max(pitch.subList(30, pitch.size())) < 25, "looks ahead and not at the floor");
	}

	private void bigSelections() {
		command("fill 13 " + Y + " 0 13 " + (Y + 1) + " 0 deepslate");
		command("tp @a -12.5 " + Y + " 0.5 90 0");
		give("netherite_pickaxe[enchantments={efficiency:5}]");
		select(-14, Y, -14, 14, Y + 5, 14);
		start();
		waitForStop(60);
		check(count(Blocks.DEEPSLATE, 14, Y, Y + 5) == 0, "blocks beyond the first search range are found, " + miner.status());
		check(miner.status().equals("Area finished"), miner.status());

		select(-100, Y + 1, -100, 99, Y + 100, 99); // empty air, exactly the largest size, wider than the loaded world
		long begin = System.currentTimeMillis();
		start();
		waitForStop(120);
		System.out.println("Searched the largest selection in " + (System.currentTimeMillis() - begin) + " ms");
		check(miner.status().equals("The rest of the selection is too far away to load"), miner.status());
		context.runOnClient(mc -> AutoAreaMiner.SELECTION.set(2, new BlockPos(100, Y + 100, 99), mc.level.dimension()));
		refused("one row too large");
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
		check(miner.status().startsWith("Finished, 5 blocks left"), miner.status());
	}

	private void sealsOpenLava() {
		FakeServer.area3x3 = false;
		command("fill -14 " + (Y - 2) + " -14 14 " + (Y - 2) + " 14 bedrock");
		command("fill -2 " + (Y - 1) + " -2 2 " + (Y - 1) + " 2 deepslate");
		command("setblock 0 " + (Y - 1) + " 2 lava");
		give("netherite_pickaxe[enchantments={efficiency:5}]", "deepslate 32");
		context.runOnClient(mc -> Config.TOOL_MODE.set(Config.ToolMode.SINGLE));
		select(-2, Y - 1, -2, 2, Y + 2, 2);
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
		select(-9, Y, -9, 9, Y + 2, 9);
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

	/** The hotbar is full, so fetching blocks from the backpack has to leave the food where it is. */
	private void eatsAndGoesOn() {
		command("fill -4 " + Y + " -3 3 " + (Y + 5) + " 3 deepslate");
		command("tp @a -3.5 " + (Y + 6) + " -2.5 0 0");
		give("netherite_pickaxe[enchantments={efficiency:5}]", "golden_carrot 5", "dirt", "dirt", "dirt", "dirt", "dirt", "dirt", "cooked_beef 3");
		command("item replace entity @a inventory.5 with deepslate 32");
		select(-4, Y, -3, 3, Y + 5, 3);
		context.waitTicks(10);
		hunger(13);
		start();
		context.waitFor(mc -> miner.mined() > 4, 30 * 20);
		check(carried(Items.COOKED_BEEF) == 3, "not hungry enough yet");
		int hunger = context.computeOnClient(mc -> mc.player.getFoodData().getFoodLevel());
		check(hunger == 13, "hunger is " + hunger);
		hunger(4);
		context.waitFor(mc -> miner.status().equals("Eating"), 100);
		context.waitTicks(15);
		check(context.computeOnClient(mc -> mc.player.isUsingItem() && mc.player.getMainHandItem().is(Items.COOKED_BEEF) && !mc.options.keyAttack.isDown()), "must be eating, " + miner.status());
		context.takeScreenshot("eating");
		context.waitFor(mc -> miner.status().equals("Mining"), 200);
		context.waitTicks(2);
		check(carried(Items.COOKED_BEEF) == 1 && carried(Items.GOLDEN_CARROT) == 5, "4 needs two steaks to get above 12, left " + carried(Items.COOKED_BEEF));
		check(context.computeOnClient(mc -> mc.player.getInventory().getSelectedSlot()) == 0, "tool back in hand");
		waitForStop(60);
		reported(0);
		stayedInside();
		unhurt();
		check(context.computeOnClient(mc -> mc.player.getInventory().getItem(8).is(Items.COOKED_BEEF)), "food stays in the hotbar");
	}

	private void pausesWithoutTheChosenFood() {
		command("fill -3 " + Y + " 3 3 " + (Y + 2) + " 4 deepslate");
		command("setblock 0 " + (Y + 1) + " 2 chest");
		give("netherite_pickaxe[enchantments={efficiency:5}]", "cooked_beef 3");
		command("item replace entity @a inventory.5 with golden_carrot 2");
		Config.FOOD.set(Config.Food.GOLDEN_CARROT);
		hunger(10);
		context.waitTicks(5);
		start();
		context.waitTicks(60);
		check(miner.status().equals("Paused: Hungry, no Golden Carrots in the hotbar"), miner.status());
		context.takeScreenshot("no-food");
		check(FakeServer.HITS.isEmpty() && carried(Items.COOKED_BEEF) == 3, "nothing happens meanwhile");
		check(context.computeOnClient(mc -> !mc.options.keyAttack.isDown() && !mc.options.keyUse.isDown() && !mc.options.keyShift.isDown()), "keys released");
		command("item replace entity @a hotbar.4 with golden_carrot 2");
		// The crosshair is on the chest, which must stay closed.
		context.waitFor(mc -> {
			check(mc.screen == null, "opened " + mc.screen);
			return miner.status().equals("Mining");
		}, 200);
		context.waitTicks(2);
		check(carried(Items.GOLDEN_CARROT) == 3 && carried(Items.COOKED_BEEF) == 3, "one carrot of the hotbar");
		waitForStop(60);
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
		check(FakeServer.COMMANDS.equals(List.of("delhome 3", "sethome", "home 3", "delhome 3", "sethome")),
				"returns once, then saves a new checkpoint: " + FakeServer.COMMANDS);
	}
}
