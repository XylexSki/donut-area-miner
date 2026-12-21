package dev.areaminer.world;

import dev.areaminer.config.Config;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/** The two corners a player picked, always in one world. */
public final class Selection {
	/** shortcut: a search may visit every block, so mining is capped here; search by chunk section to raise it. */
	public static final long MAX_BLOCKS = 4_000_000;

	private final BlockPos[] corners = new BlockPos[2];
	private ResourceKey<Level> world;

	/**
	 * @param position 1 or 2
	 * @return what to tell the player, line by line
	 */
	public List<String> set(int position, BlockPos pos, ResourceKey<Level> in) {
		List<String> lines = new ArrayList<>();
		if (!in.equals(world)) {
			if (world != null) {
				lines.add("Your selection in the other world was cleared.");
			}
			clear();
			world = in;
		}
		if (pos.equals(corners[position - 1])) {
			return List.of("Position " + position + " is already set there.");
		}
		corners[position - 1] = pos.immutable();
		lines.add("Position " + position + " set to " + pos.toShortString() + ".");
		Area area = area(in);
		if (area == null) {
			lines.add(position == 1 ? "Now right-click a block to set position 2." : "Now left-click a block to set position 1.");
		} else {
			lines.add("Selection complete: " + area + "." + (area.blocks() > MAX_BLOCKS ? " " + tooLarge() + "." : ""));
			if (area.size(Direction.Axis.Y) == 1 && Config.PATTERN.get() == Config.Pattern.LANES && Config.FLAT_DEPTH.asInt() > 1) {
				lines.add("It is 1 block high. Start on top of it to mine " + Config.FLAT_DEPTH.asInt() + " blocks deep.");
			}
		}
		return lines;
	}

	/** The whole selection, or null when it is not complete in this world. */
	public Area area(ResourceKey<Level> in) {
		return in.equals(world) && corners[0] != null && corners[1] != null ? Area.between(corners[0], corners[1]) : null;
	}

	/** Like {@link #area}, but a single corner counts as a box of one block. */
	public Area outline(ResourceKey<Level> in) {
		if (!in.equals(world)) {
			return null;
		}
		return Area.between(corners[0] != null ? corners[0] : corners[1], corners[1] != null ? corners[1] : corners[0]);
	}

	/** Why this selection cannot be mined here, or null when it can. */
	public String problem(ResourceKey<Level> in) {
		if (world == null) {
			return "Select an area with a wooden hoe first";
		}
		if (!in.equals(world)) {
			return "Your selection is in another world";
		}
		Area area = area(in);
		if (area == null) {
			return "Position " + (corners[0] == null ? 1 : 2) + " is not set yet";
		}
		return area.blocks() > MAX_BLOCKS ? tooLarge() : null;
	}

	public void clear() {
		world = null;
		corners[0] = null;
		corners[1] = null;
	}

	public static String tooLarge() {
		return String.format(Locale.ROOT, "Too large to mine, the limit is %,d blocks", MAX_BLOCKS);
	}
}
