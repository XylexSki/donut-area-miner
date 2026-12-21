package dev.areaminer;

import com.mojang.blaze3d.platform.InputConstants;
import dev.areaminer.action.SelectionWand;
import dev.areaminer.config.Config;
import dev.areaminer.gui.ClickGui;
import dev.areaminer.gui.Overlay;
import dev.areaminer.world.Selection;
import java.nio.file.Path;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class AutoAreaMiner implements ClientModInitializer {
	public static final String ID = "autoareaminer";
	public static final Logger LOG = LoggerFactory.getLogger("Auto Area Miner");
	public static final Automation AUTOMATION = new Automation();
	public static final Selection SELECTION = new Selection();

	private static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(ID, "main"));
	public static final KeyMapping TOGGLE_KEY = new KeyMapping("key.autoareaminer.toggle", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_K, CATEGORY);
	public static final KeyMapping GUI_KEY = new KeyMapping("key.autoareaminer.gui", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_SHIFT, CATEGORY);

	@Override
	public void onInitializeClient() {
		Config.load(configFile());
		KeyBindingHelper.registerKeyBinding(TOGGLE_KEY);
		KeyBindingHelper.registerKeyBinding(GUI_KEY);
		SelectionWand.register();
		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(ID, "status"), Overlay::hud);
		// Start of tick: keys and camera set here are used by vanilla in the same tick.
		ClientTickEvents.START_CLIENT_TICK.register(this::tick);
		WorldRenderEvents.END_EXTRACTION.register(context ->
				AUTOMATION.frame(Minecraft.getInstance(), Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(true)));
		ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> mc.execute(() -> AUTOMATION.stop(mc, "Disconnected", true)));
	}

	private void tick(Minecraft mc) {
		while (TOGGLE_KEY.consumeClick()) {
			AUTOMATION.toggle(mc);
		}
		while (GUI_KEY.consumeClick()) {
			if (mc.player != null && mc.screen == null) {
				mc.setScreen(new ClickGui());
			}
		}
		AUTOMATION.tick(mc);
		if (mc.player != null) {
			Overlay.world(mc);
		}
	}

	public static Path configFile() {
		return FabricLoader.getInstance().getConfigDir().resolve("auto-area-miner.json");
	}

	public static void debug(String message, Object... args) {
		if (Config.DEBUG.get()) {
			LOG.info(message, args);
		}
	}
}
