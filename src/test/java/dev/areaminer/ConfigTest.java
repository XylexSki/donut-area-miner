package dev.areaminer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.areaminer.config.Config;
import dev.areaminer.config.Setting;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ConfigTest {
	@TempDir
	Path dir;

	@BeforeAll
	static void startRegistries() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	@BeforeEach
	void defaults() {
		Config.reset();
	}

	@Test
	void aimSpeedStaysBetweenOneAndNinety() {
		Config.AIM_SPEED.setText("0, 500");
		assertEquals(new Setting.Span(1, 90), Config.AIM_SPEED.get());
		Config.AIM_SPEED.setText("40 - 20");
		assertEquals(new Setting.Span(20, 40), Config.AIM_SPEED.get());
		Config.AIM_SPEED.setText("15");
		assertEquals(new Setting.Span(15, 15), Config.AIM_SPEED.get());
		assertThrows(IllegalArgumentException.class, () -> Config.AIM_SPEED.setText("fast"));
		assertThrows(IllegalArgumentException.class, () -> Config.AIM_SPEED.setText("NaN"));
		assertEquals(new Setting.Span(15, 15), Config.AIM_SPEED.get(), "bad input keeps the old value");
	}

	@Test
	void textSettingsRejectUnsafeValues() {
		assertThrows(IllegalArgumentException.class, () -> Config.AH_CMD.setText("ah stone"));
		assertThrows(IllegalArgumentException.class, () -> Config.AH_CMD.setText("/ah\nstone"));
		assertThrows(IllegalArgumentException.class, () -> Config.WEBHOOK.setText("http://example.com/x"));
		assertThrows(IllegalArgumentException.class, () -> Config.PRICE_PATTERN.setText("no groups"));
		assertThrows(IllegalArgumentException.class, () -> Config.CONFIRM_PATTERN.setText("("));
		assertThrows(IllegalArgumentException.class, () -> Config.TARGETS.add("not_a_block"));
		assertThrows(IllegalArgumentException.class, () -> Config.WANTED.add("deepslate=0"));
	}

	@Test
	void blocksCanBeAddedAndRemoved() {
		Config.TARGETS.add("end_stone");
		Config.TARGETS.add("minecraft:end_stone");
		assertEquals(1, Config.TARGETS.get().stream().filter("minecraft:end_stone"::equals).count());
		Config.TARGETS.remove(Config.TARGETS.get().indexOf("minecraft:end_stone"));
		assertFalse(Config.TARGETS.get().contains("minecraft:end_stone"));
	}

	@Test
	void everySettingSurvivesARestart() {
		Config.AIM_SPEED.setText("5, 60");
		Config.TARGETS.setText("netherrack, basalt");
		Config.SUPPORT.set(Config.Support.NETHERRACK);
		Config.BUY_LIMIT.setText("12000");
		Config.HUMANIZE.set(true);
		Config.WANTED.setText("deepslate=64");
		String before = Config.toJson().toString();
		Path file = dir.resolve("sub/config.json");
		Config.save(file);
		Config.reset();
		Config.load(file);
		assertEquals(before, Config.toJson().toString());
		assertEquals(List.of("minecraft:netherrack", "minecraft:basalt"), Config.TARGETS.get());
	}

	@Test
	void badEntriesFallBackOneByOne() throws IOException {
		Path file = dir.resolve("config.json");
		Files.writeString(file, "{\"max_drop\": 9999, \"radius\": 9, \"aim_speed\": \"oops\", \"target_blocks\": [], \"debug\": true, \"unknown\": 1}");
		Config.load(file);
		assertEquals(3, Config.MAX_DROP.asInt());
		assertEquals(Config.AIM_SPEED.def, Config.AIM_SPEED.get());
		assertEquals(Config.TARGETS.def, Config.TARGETS.get());
		assertTrue(Config.DEBUG.get());
		assertFalse(Config.toJson().toString().contains("radius"), "settings of older versions are dropped");
	}

	@Test
	void brokenFileIsKeptAsBackup() throws IOException {
		Path file = dir.resolve("config.json");
		Files.writeString(file, "{ not json");
		Config.load(file);
		assertEquals("{ not json", Files.readString(dir.resolve("config.json.broken")));
		assertEquals(Config.MAX_DROP.def, Config.MAX_DROP.get());
	}

	@Test
	void copiedConfigLeavesOutTheWebhook() {
		Config.WEBHOOK.setText("https://example.com/secret");
		assertFalse(Config.shareable().contains("secret"));
	}

	@Test
	void spendingIsOffByDefault() {
		assertFalse(Config.SHOP.get());
		assertTrue(Config.CONFIRM.get());
		assertEquals(Config.ShopMode.OPEN_ONLY, Config.SHOP_MODE.get());
	}

	/** Keeps the settings reference in the README equal to the code. */
	@Test
	void readmeListsEverySetting() throws IOException {
		StringBuilder table = new StringBuilder();
		Set<String> keys = new HashSet<>();
		Config.SECTIONS.forEach((name, settings) -> {
			table.append("\n### ").append(name).append("\n\n| Setting | Default | Allowed | What it does |\n|---|---|---|---|\n");
			for (Setting<?> s : settings) {
				assertTrue(keys.add(s.key), "duplicate key " + s.key);
				assertEquals(s.text(), roundTrip(s), s.key + " must read back its own text");
				table.append("| ").append(s.label).append(" | ").append(cell(s.text())).append(" | ").append(cell(s.allowed()))
						.append(" | ").append(cell(s.help)).append(" |\n");
			}
		});
		Path out = Path.of("build/settings.md");
		Files.createDirectories(out.getParent());
		Files.writeString(out, table);
		assertTrue(Files.readString(Path.of("README.md")).contains(table), "README settings are out of date, copy build/settings.md");
	}

	private static String cell(String text) {
		return text.isEmpty() ? "(empty)" : text.replace("|", "\\|");
	}

	private static <T> String roundTrip(Setting<T> setting) {
		return setting.format(setting.parse(setting.text()));
	}
}
