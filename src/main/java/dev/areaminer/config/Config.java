package dev.areaminer.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import dev.areaminer.AutoAreaMiner;
import dev.areaminer.command.Prices;
import dev.areaminer.config.Setting.Bool;
import dev.areaminer.config.Setting.Choice;
import dev.areaminer.config.Setting.Items;
import dev.areaminer.config.Setting.Num;
import dev.areaminer.config.Setting.Range;
import dev.areaminer.config.Setting.Text;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;

/** Every option, grouped by GUI section, plus loading and saving. */
public final class Config {
	public static final Map<String, List<Setting<?>>> SECTIONS = new LinkedHashMap<>();
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

	public enum ToolMode {
		AREA_3X3("3x3 tool"), SINGLE("Single block");

		private final String label;

		ToolMode(String label) {
			this.label = label;
		}

		@Override
		public String toString() {
			return label;
		}
	}

	public enum Plane {
		AUTO("Auto"), FACING("Always upright"), FACE("Block face"), LOOK("Look direction");

		private final String label;

		Plane(String label) {
			this.label = label;
		}

		@Override
		public String toString() {
			return label;
		}
	}

	public enum Pattern {
		LANES("Lanes"), NEAREST("Nearest");

		private final String label;

		Pattern(String label) {
			this.label = label;
		}

		@Override
		public String toString() {
			return label;
		}
	}

	public enum Priority {
		NEAREST("Nearest"), TOP_DOWN("Top down"), LEAST_TURN("Least turning");

		private final String label;

		Priority(String label) {
			this.label = label;
		}

		@Override
		public String toString() {
			return label;
		}
	}

	public enum Support {
		AUTO("Auto", ""),
		DEEPSLATE("Deepslate", "deepslate"),
		COBBLED_DEEPSLATE("Cobbled Deepslate", "cobbled_deepslate"),
		COBBLESTONE("Cobblestone", "cobblestone"),
		STONE("Stone", "stone"),
		NETHERRACK("Netherrack", "netherrack"),
		DIRT("Dirt", "dirt");

		private final String label;
		public final String id;

		Support(String label, String id) {
			this.label = label;
			this.id = id;
		}

		@Override
		public String toString() {
			return label;
		}
	}

	public enum Food {
		STEAK("Steak", "cooked_beef"), GOLDEN_CARROT("Golden Carrots", "golden_carrot");

		private final String label;
		public final String id;

		Food(String label, String id) {
			this.label = label;
			this.id = id;
		}

		@Override
		public String toString() {
			return label;
		}
	}

	public enum OnProblem {
		PAUSE("Pause"), STOP("Stop");

		private final String label;

		OnProblem(String label) {
			this.label = label;
		}

		@Override
		public String toString() {
			return label;
		}
	}

	public enum HomeVia {
		HOME("/home"), TP("/tp");

		private final String label;

		HomeVia(String label) {
			this.label = label;
		}

		@Override
		public String toString() {
			return label;
		}
	}

	public enum ShopSource {
		AH("Auction house"), SHOP("Shop"), ORDERS("Orders");

		private final String label;

		ShopSource(String label) {
			this.label = label;
		}

		@Override
		public String toString() {
			return label;
		}
	}

	public enum ShopMode {
		OPEN_ONLY("Open menu only"), FIND("Find listing");

		private final String label;

		ShopMode(String label) {
			this.label = label;
		}

		@Override
		public String toString() {
			return label;
		}
	}

	public enum Accent {
		WHITE("White", 0xFFF2F2F2), CYAN("Cyan", 0xFF5BD1E6), GREEN("Green", 0xFF6FD98A),
		PURPLE("Purple", 0xFFB79CF7), ORANGE("Orange", 0xFFF2A65A);

		private final String label;
		public final int color;

		Accent(String label, int color) {
			this.label = label;
			this.color = color;
		}

		@Override
		public String toString() {
			return label;
		}
	}

	// ---- Mining ----
	public static final Bool GUIDE = add("Mining", new Bool("guide", "Guide only", false,
			"Only show the route and the next block. You do all the mining, walking and placing, the mod presses nothing. A change counts from the next start."));
	public static final Choice<ToolMode> TOOL_MODE = add("Mining", new Choice<>("tool_mode", "Tool mode", ToolMode.AREA_3X3,
			"3x3 tool: break one block and let the server or item clear the other eight. Single block: break every block one by one."));
	public static final Choice<Plane> PLANE = add("Mining", new Choice<>("tool_plane", "3x3 plane", Plane.AUTO,
			"How your tool lines up its 3x3. Auto: only make hits that stay inside the area for every kind of tool, and find out which one you have. "
					+ "Always upright: a wall across the way you face, even when you hit the floor. Block face: flat on the face you hit. Look direction: across your view, flat when you look down."));
	public static final Num SETTLE = add("Mining", new Num("settle_ticks", "3x3 update wait", 4, 0, 20, 1,
			"Extra ticks the server gets to remove the other blocks of a 3x3 before the mod hits them again. Your ping is added to it. Mining goes on meanwhile."));
	public static final Num CLICK_DELAY = add("Mining", new Num("click_delay", "Click delay", 2, 0, 20, 1,
			"Ticks the crosshair rests on a block before a mouse button goes down, 20 are one second. The left button then stays down from block to block. 0 presses at once."));
	public static final Choice<Pattern> PATTERN = add("Mining", new Choice<>("pattern", "Mining pattern", Pattern.LANES,
			"Lanes: up one lane and down the next, layer by layer from the top. Nearest: always the closest block. Lanes needs Auto move."));
	public static final Num FLAT_DEPTH = add("Mining", new Num("flat_depth", "Flat area depth", 3, 1, 60, 1,
			"How deep lanes go when the selection is 1 block high and you start on top of it. 3 is one full layer for a 3x3 tool. 1 mines only what you selected."));
	public static final Choice<Priority> PRIORITY = add("Mining", new Choice<>("priority", "Target priority", Priority.NEAREST,
			"Which block comes next once the 3x3 in front of you is clear. With lanes this only applies to blocks the lanes left behind."));
	public static final Bool SHOW_AREA = add("Mining", new Bool("show_area", "Show area", true,
			"Outline the selected area while you hold the wooden hoe or mine, plus the current target and the walking path."));
	public static final Bool DEBUG = add("Mining", new Bool("debug", "Debug", false,
			"Show extra details on screen and write state changes to the game log."));

	// ---- Blocks ----
	public static final Items TARGETS = add("Blocks", new Items("target_blocks", "Target blocks",
			List.of("minecraft:stone", "minecraft:deepslate", "minecraft:cobblestone", "minecraft:cobbled_deepslate",
					"minecraft:granite", "minecraft:diorite", "minecraft:andesite", "minecraft:tuff", "minecraft:netherrack"),
			"block ids, comma separated", Config::block,
			"Blocks to mine. Full cubes only. Support blocks placed by the mod are never mined again."));
	public static final Choice<Support> SUPPORT = add("Blocks", new Choice<>("support", "Support", Support.DEEPSLATE,
			"Choose the block used for bridges, steps, fluid seals and missing middle blocks of a 3x3. Auto uses common full blocks you already carry."));
	public static final Range PLACE_DELAY = add("Blocks", new Range("place_delay", "Place delay", 3, 12, 0, 20, 1,
			"Total ticks between placements, sampled once per placement in the selected range. No fixed delay is added. "
					+ "Equal endpoints give a fixed delay; placement confirmations still apply."));
	public static final Bool SEAL = add("Blocks", new Bool("seal_fluids", "Seal fluids", true,
			"Place a support block into open lava or water that touches a target. Hidden pockets are never opened, so blocks around them are skipped."));

	// ---- Navigation ----
	public static final Bool MOVE = add("Navigation", new Bool("auto_move", "Auto move", true,
			"Walk to the next reachable block inside the area. When off, only blocks within reach are mined."));
	public static final Bool BRIDGE = add("Navigation", new Bool("bridge", "Bridges and steps", true,
			"Place support blocks to cross gaps or climb two-high ledges."));
	public static final Num MAX_DROP = add("Navigation", new Num("max_drop", "Max drop", 1, 0, 3, 1,
			"Highest ledge to walk down. A drop above 1 may leave no way back up. Going down to the next layer or to the last blocks may take 3, which does not hurt."));
	public static final Num HAZARD = add("Navigation", new Num("hazard_distance", "Hazard distance", 1, 0, 3, 1,
			"Blocks to stay away from lava, fire, cactus and other harmful blocks while walking."));
	public static final Bool SNEAK = add("Navigation", new Bool("sneak_ledges", "Sneak at ledges", true,
			"Sneak next to drops so you cannot slip off."));
	public static final Num INPUT_WAIT = add("Navigation", new Num("input_wait", "Input wait", 2, 0, 2, 0.05,
			"Seconds. Pause while any player input is held, then wait this long after release before resuming. "
					+ "Zero resumes right after release; menus opened by the mod recover on their own. Menus you open stay paused until closed."));
	public static final Num MIN_HEALTH = add("Navigation", new Num("min_health", "Stop at health", 10, 0, 20, 1,
			"Stop when health is at or below this. 20 is full health, 2 is one heart. 0 turns it off."));

	// ---- Camera ----
	public static final Bool INTERPOLATE = add("Camera", new Bool("interpolation", "Interpolation Camera", true,
			"Smooth camera: every turn speeds up and slows down gently and is drawn in every frame, instead of jumping 20 times a second."));
	public static final Range AIM_SPEED = add("Camera", new Range("aim_speed", "Aim speed", 1.7, 27.77, 1, 90, 0.01,
			"Top speed of the camera in degrees per tick (20 ticks a second), 1 to 90. It caps yaw and pitch together. Lower is calmer but mines slower. Set both endpoints equal for a fixed top speed."));
	public static final Bool VARY = add("Camera", new Bool("vary_aim_speed", "Vary Aim Speed", true,
			"Smoothly change speed within the Aim speed range during a turn. When off, one speed is picked per turn. "
					+ "Equal endpoints give a fixed top speed."));
	public static final Bool HUMANIZE = add("Camera", new Bool("humanize", "Humanized camera", false,
			"Add a slight curve and small timing changes to each turn. For looks only: it does not hide automation from a server."));
	public static final Num HUMANIZE_AMOUNT = add("Camera", new Num("humanize_amount", "Humanize amount", 40, 0, 100, 1,
			"Percent. Higher means wider curves and longer pauses before a turn. Every turn still ends on its target."));

	// ---- Inventory ----
	public static final Range OPEN_WAIT = add("Inventory", new Range("open_inventory_wait", "Open inv. wait", 200, 450, 0, 1000, 1,
			"Milliseconds. Wait once after opening an inventory menu, sampled in this range. Inventory speed controls later clicks. "
					+ "Drag either endpoint or type minimum, maximum."));
	public static final Range INV_SPEED = add("Inventory", new Range("inventory_speed", "Inventory speed", 300, 900, 0, 1000, 1,
			"Milliseconds. Wait between automated inventory actions, sampled in this range. Open inventory wait is not added to it. "
					+ "Server confirmations still apply."));
	public static final Bool CLICK_SWAPS = add("Inventory", new Bool("click_swaps", "Click swaps", false,
			"Move stacks with left-click pickup, destination click, then return any displaced stack before closing. Turn off to use hotbar-key swaps."));
	public static final Bool SWAP_TOOL = add("Inventory", new Bool("replace_tool", "Replace tool", true,
			"When the tool is missing or worn out, switch to another of the same item from your inventory."));
	public static final Num MIN_DURABILITY = add("Inventory", new Num("min_durability", "Tool durability", 10, 1, 500, 1,
			"Treat the tool as used up at or below this many uses left, so it never breaks."));
	public static final Num FREE_SLOTS = add("Inventory", new Num("free_slots", "Free slots", 1, 0, 9, 1,
			"Needs at least this many empty slots to keep mining. 0 ignores a full inventory."));
	public static final Choice<OnProblem> ON_PROBLEM = add("Inventory", new Choice<>("on_problem", "On problem", OnProblem.PAUSE,
			"What to do when the tool is gone or the inventory is full. Pause carries on by itself once you fix it."));

	// ---- Food ----
	public static final Num EAT_AT = add("Food", new Num("eat_at", "Eat at hunger", 12, 0, 19, 1,
			"Pause mining and eat when hunger is at or below this. 20 is a full bar, 2 is one drumstick. 0 turns it off."));
	public static final Choice<Food> FOOD = add("Food", new Choice<>("food", "Food", Food.STEAK,
			"What to eat, always from the hotbar. When it runs out mining pauses, and goes on by itself once you add more."));

	// ---- Home ----
	public static final Bool USE_HOME = add("Home", new Bool("use_home", "Use home", false,
			"Save safe layer checkpoints for recovery. WARNING: saving deletes and replaces the home in the slot below, without asking."));
	public static final Choice<HomeVia> HOME_VIA = add("Home", new Choice<>("home_via", "Return with", HomeVia.HOME,
			"/home for servers with homes such as DonutSMP. /tp remembers coordinates instead and needs permission to teleport."));
	public static final Num HOME_SLOT = add("Home", new Num("home_slot", "Home slot", 3, 1, 10, 1,
			"The home that checkpoints overwrite."));
	public static final Range COMMAND_DELAY = add("Home", new Range("command_delay", "Command delay (s)", 1.3, 2, 0.5, 2, 0.05,
			"Seconds. Random wait for home and tp commands. Saving sends delete, waits, then sets without confirmation. "
					+ "Returning sends the command once and waits. Shop commands use their own 0.5-second gap."));
	public static final Text DELHOME_CMD = add("Home", command("delhome_command", "Delete home", "/delhome %slot%", "%slot% becomes the home slot."));
	public static final Text SETHOME_CMD = add("Home", command("sethome_command", "Set home", "/sethome", "On DonutSMP this fills the next free slot, so slots below yours must be in use. Elsewhere try /sethome %slot%."));
	public static final Text HOME_CMD = add("Home", command("home_command", "Go home", "/home %slot%", "%slot% becomes the home slot."));
	public static final Text TP_CMD = add("Home", command("tp_command", "Teleport", "/tp %x% %y% %z%", "Used when Return with is /tp."));

	// ---- Shop Commands ----
	public static final Bool SHOP = add("Shop Commands", new Bool("shop_enabled", "Shop commands", false,
			"Allow /ah, /shop or /orders when a wanted item runs low. Off means no shop command is ever sent."));
	public static final Items WANTED = add("Shop Commands", new Items("wanted_items", "Wanted items", List.of(),
			"item=amount, comma separated", Config::wanted,
			"Items to keep in stock, such as deepslate=64. A purchase is only considered when you carry fewer than this."));
	public static final Choice<ShopSource> SHOP_SOURCE = add("Shop Commands", new Choice<>("shop_source", "Buy from", ShopSource.AH,
			"Which command to use. Orders only ever opens the menu, because clicking there can hand over your items."));
	public static final Choice<ShopMode> SHOP_MODE = add("Shop Commands", new Choice<>("shop_mode", "Shop mode", ShopMode.OPEN_ONLY,
			"Open menu only: you do the buying. Find listing: the mod picks the best listing within the buy limit."));
	public static final Bool CONFIRM = add("Shop Commands", new Bool("require_confirm", "Ask before buying", true,
			"Show the item and price with a Buy button before anything is clicked. Turn off to let the mod spend money on its own."));
	public static final Num BUY_LIMIT = add("Shop Commands", new Num("buy_limit", "Buy limit", 670000, 0, 2000000, 1000,
			"Highest price for one purchase. Listings without a readable price are never bought."));
	public static final Num SHOP_TRIES = add("Shop Commands", new Num("shop_tries", "Tries per session", 3, 1, 20, 1,
			"Shop commands allowed from Start to Stop, whether or not they succeed. Most you can spend is this times the buy limit."));
	public static final Num SHOP_COOLDOWN = add("Shop Commands", new Num("shop_cooldown", "Shop cooldown (s)", 30, 5, 600, 1,
			"Seconds between shop commands."));
	public static final Text AH_CMD = add("Shop Commands", command("ah_command", "Auction command", "/ah %item%", "%item% becomes the item name."));
	public static final Text SHOP_CMD = add("Shop Commands", command("shop_command", "Shop command", "/shop", "%item% becomes the item name."));
	public static final Text ORDERS_CMD = add("Shop Commands", command("orders_command", "Orders command", "/orders %item%", "%item% becomes the item name."));
	public static final Text PRICE_PATTERN = add("Shop Commands", new Text("price_pattern", "Price pattern", Prices.DEFAULT_PATTERN,
			"regex with 1 or 2 groups", Prices::checkPattern,
			"How prices look in item descriptions. Group 1 is the number, group 2 an optional K, M or B."));
	public static final Text CONFIRM_PATTERN = add("Shop Commands", new Text("confirm_pattern", "Confirm button", "(?i)\\b(confirm|accept)\\b",
			"regex", Config::regex, "Name of the button in the server's own confirmation menu, if it has one."));

	// ---- Alerts ----
	public static final Text WEBHOOK = add("Alerts", new Text("webhook", "Webhook", "", "empty or https:// address", Config::webhook,
			"Optional Discord webhook that gets a short message when mining stops or something is bought. No name or position is sent."));

	// ---- GUI ----
	public static final Num PANEL_WIDTH = add("GUI", new Num("panel_width", "Panel width", 145, 110, 240, 1, "Width of each settings panel."));
	public static final Num TEXT_SIZE = add("GUI", new Num("text_size", "Text size", 90, 70, 130, 1, "Percent. Size of the text in this menu."));
	public static final Bool SHADOWS = add("GUI", new Bool("shadows", "Shadows", true, "Draw a shadow behind each panel."));
	public static final Bool ANIMATIONS = add("GUI", new Bool("animations", "Animations", true, "Slide switches instead of flipping them at once."));
	public static final Choice<Accent> ACCENT = add("GUI", new Choice<>("accent", "Accent", Accent.WHITE, "Highlight colour in the menu, status text and outline."));

	private Config() {
	}

	private static <S extends Setting<?>> S add(String section, S setting) {
		SECTIONS.computeIfAbsent(section, k -> new ArrayList<>()).add(setting);
		return setting;
	}

	private static Text command(String key, String label, String def, String help) {
		return new Text(key, label, def, "a / command", Config::checkCommand, "Command to send. " + help);
	}

	private static String checkCommand(String text) {
		if (!text.startsWith("/") || text.length() < 2 || text.length() > 200 || text.chars().anyMatch(c -> c < ' ' || c == '\u00a7')) {
			throw new IllegalArgumentException("Must be a command starting with /");
		}
		return text;
	}

	private static String regex(String text) {
		try {
			java.util.regex.Pattern.compile(text);
		} catch (java.util.regex.PatternSyntaxException e) {
			throw new IllegalArgumentException("Bad pattern: " + e.getDescription());
		}
		if (text.isBlank()) {
			throw new IllegalArgumentException("Pattern cannot be empty");
		}
		return text;
	}

	private static String webhook(String text) {
		if (text.isEmpty()) {
			return text;
		}
		try {
			URI uri = URI.create(text);
			if ("https".equals(uri.getScheme()) && uri.getHost() != null) {
				return text;
			}
		} catch (IllegalArgumentException ignored) {
			// reported below
		}
		throw new IllegalArgumentException("Must be a full https:// address");
	}

	private static String block(String text) {
		Identifier id = Identifier.tryParse(text);
		if (id == null || !BuiltInRegistries.BLOCK.containsKey(id)) {
			throw new IllegalArgumentException("Unknown block: " + text);
		}
		return id.toString();
	}

	private static String wanted(String text) {
		String[] parts = text.split("=", 2);
		Identifier id = Identifier.tryParse(parts[0].trim());
		if (id == null || !BuiltInRegistries.ITEM.containsKey(id)) {
			throw new IllegalArgumentException("Unknown item: " + parts[0]);
		}
		int count;
		try {
			count = parts.length == 2 ? Integer.parseInt(parts[1].trim()) : 1;
		} catch (NumberFormatException e) {
			count = 0;
		}
		if (count < 1 || count > 2304) {
			throw new IllegalArgumentException("Amount must be 1 to 2304, like deepslate=64");
		}
		return id + "=" + count;
	}

	public static JsonObject toJson() {
		JsonObject json = new JsonObject();
		SECTIONS.values().forEach(list -> list.forEach(s -> json.addProperty(s.key, s.text())));
		return json;
	}

	/** Config for sharing. The webhook address is a secret, so it is left out. */
	public static String shareable() {
		JsonObject json = toJson();
		json.remove(WEBHOOK.key);
		return GSON.toJson(json);
	}

	public static void reset() {
		SECTIONS.values().forEach(list -> list.forEach(Config::resetOne));
	}

	private static <T> void resetOne(Setting<T> setting) {
		setting.set(setting.def);
	}

	/** Bad entries fall back to their default; an unreadable file is kept as .broken so nothing is lost. */
	public static void load(Path file) {
		reset();
		if (!Files.exists(file)) {
			return;
		}
		JsonObject json;
		try {
			json = GSON.fromJson(Files.readString(file), JsonObject.class);
			if (json == null) {
				throw new JsonParseException("empty file");
			}
		} catch (IOException | JsonParseException e) {
			AutoAreaMiner.LOG.error("Could not read {}, using defaults", file, e);
			try {
				Files.move(file, file.resolveSibling(file.getFileName() + ".broken"), StandardCopyOption.REPLACE_EXISTING);
			} catch (IOException moveError) {
				AutoAreaMiner.LOG.error("Could not back up {}", file, moveError);
			}
			return;
		}
		for (List<Setting<?>> list : SECTIONS.values()) {
			for (Setting<?> setting : list) {
				JsonElement element = json.get(setting.key);
				if (element == null) {
					continue;
				}
				try {
					setting.setText(element.getAsString());
				} catch (RuntimeException e) {
					AutoAreaMiner.LOG.warn("Ignoring bad value for {}: {}", setting.key, e.getMessage());
				}
			}
		}
	}

	public static void save(Path file) {
		try {
			Files.createDirectories(file.getParent());
			Path temp = file.resolveSibling(file.getFileName() + ".tmp");
			Files.writeString(temp, GSON.toJson(toJson()));
			Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException e) {
			AutoAreaMiner.LOG.error("Could not save {}", file, e);
		}
	}
}
