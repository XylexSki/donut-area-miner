package dev.areaminer.action;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import org.lwjgl.glfw.GLFW;

/**
 * Presses the player's own controls, so mining, walking and placing all run through vanilla code.
 * Ask for keys with {@link #hold} during a tick; {@link #apply} releases whatever was not asked for.
 */
public final class Keys {
	private static final Set<KeyMapping> WANTED = new HashSet<>();
	private static final Set<KeyMapping> HELD = new HashSet<>();

	private Keys() {
	}

	public static void hold(KeyMapping key) {
		WANTED.add(key);
	}

	public static void apply(Minecraft mc) {
		for (KeyMapping key : Set.copyOf(HELD)) {
			if (!WANTED.contains(key)) {
				// Fall back to the real key state so a key the player is holding keeps working.
				set(key, pressed(mc, key));
				HELD.remove(key);
			}
		}
		for (KeyMapping key : WANTED) {
			set(key, true);
			HELD.add(key);
		}
		WANTED.clear();
	}

	/** Keys set to "toggle" mode only react to a press, so a second press is needed to let go. */
	private static void set(KeyMapping key, boolean down) {
		if (key.isDown() != down) {
			key.setDown(down);
			if (key.isDown() != down) {
				key.setDown(true);
			}
		}
	}

	/** True while the player physically holds a movement, attack or use control. */
	public static boolean playerInput(Minecraft mc) {
		Options o = mc.options;
		return List.of(o.keyUp, o.keyDown, o.keyLeft, o.keyRight, o.keyJump, o.keyShift, o.keySprint, o.keyAttack, o.keyUse)
				.stream().anyMatch(key -> pressed(mc, key));
	}

	private static boolean pressed(Minecraft mc, KeyMapping mapping) {
		InputConstants.Key key = KeyBindingHelper.getBoundKeyOf(mapping);
		if (key.getValue() < 0) {
			return false;
		}
		return switch (key.getType()) {
			case KEYSYM -> InputConstants.isKeyDown(mc.getWindow(), key.getValue());
			case MOUSE -> GLFW.glfwGetMouseButton(mc.getWindow().handle(), key.getValue()) == GLFW.GLFW_PRESS;
			case SCANCODE -> false;
		};
	}
}
