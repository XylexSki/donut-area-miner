package dev.areaminer.gui;

import com.mojang.blaze3d.platform.InputConstants;
import dev.areaminer.config.Config;
import dev.areaminer.config.Setting;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/** One line in a panel: a setting or a button. Works with mouse, keyboard and narrator. */
abstract class Row extends AbstractWidget {
	static final int PAD = 8;
	static final int LABEL = 0xFFD8D8D8;
	static final int MUTED = 0xFF8C8C8C;
	static final int TRACK = 0xFF343735;

	final ClickGui gui;
	final String label;

	Row(ClickGui gui, String label, String help, int height) {
		super(0, 0, 100, height, Component.literal(label));
		this.gui = gui;
		this.label = label;
		setTooltip(Tooltip.create(Component.literal(label).withStyle(ChatFormatting.WHITE)
				.append(Component.literal("\n" + help).withStyle(ChatFormatting.GRAY))));
	}

	static Row of(ClickGui gui, Setting<?> setting) {
		return switch (setting) {
			case Setting.Bool s -> new Toggle(gui, s);
			case Setting.Num s -> new Slider(gui, s);
			case Setting.Range s -> new Slider(gui, s);
			case Setting.Choice<?> s -> new Cycle(gui, s);
			case Setting.Text s -> new Field(gui, s);
			case Setting.Items s -> new Entries(gui, s);
			default -> throw new IllegalStateException(setting.key);
		};
	}

	abstract String value();

	/** Enter, space or a plain click. */
	abstract void activate();

	/** Left and right arrow keys. */
	void adjust(int direction, boolean shift) {
	}

	@Override
	protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float delta) {
		if (isFocused()) {
			g.renderOutline(getX() + 2, getY(), getWidth() - 4, getHeight(), accent());
		} else if (isHovered()) {
			g.fill(getX() + 2, getY(), getRight() - 2, getBottom(), 0x14FFFFFF);
		}
		text(g, label, getX() + PAD, getY() + 5, LABEL);
		draw(g, mouseX, mouseY);
		handleCursor(g);
	}

	abstract void draw(GuiGraphics g, int mouseX, int mouseY);

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (event.isSelection()) {
			activate();
			return true;
		}
		if (event.isLeft() || event.isRight()) {
			adjust(event.isRight() ? 1 : -1, event.hasShiftDown());
			return true;
		}
		return false;
	}

	@Override
	public void onClick(MouseButtonEvent event, boolean doubled) {
		activate();
	}

	/** When the click opened a text box, focus must stay on that box. */
	@Override
	public boolean shouldTakeFocusAfterInteraction() {
		return !gui.editing();
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput out) {
		out.add(NarratedElementType.TITLE, Component.literal(label + ": " + value()));
	}

	static int accent() {
		return Config.ACCENT.get().color;
	}

	static float scale() {
		return Config.TEXT_SIZE.get().floatValue() / 100;
	}

	static void text(GuiGraphics g, String text, int x, int y, int color) {
		g.pose().pushMatrix();
		g.pose().translate(x, y);
		g.pose().scale(scale());
		g.drawString(Minecraft.getInstance().font, text, 0, 0, color, false);
		g.pose().popMatrix();
	}

	static int width(String text) {
		return Math.round(Minecraft.getInstance().font.width(text) * scale());
	}

	/** Right-aligned and cut to fit next to the label. */
	void valueText(GuiGraphics g, String text) {
		String shown = fit(text, getWidth() - PAD * 3 - width(label));
		text(g, shown, getRight() - PAD - width(shown), getY() + 5, MUTED);
	}

	static String fit(String text, int room) {
		Font font = Minecraft.getInstance().font;
		return width(text) <= room ? text : font.plainSubstrByWidth(text, Math.max(0, (int) (room / scale()) - font.width("..."))) + "...";
	}

	/** A button such as "Copy config". */
	static final class Action extends Row {
		private final Supplier<String> value;
		private final Runnable action;

		Action(ClickGui gui, String label, String help, Supplier<String> value, Runnable action) {
			super(gui, label, help, 18);
			this.value = value;
			this.action = action;
		}

		@Override
		String value() {
			return value.get();
		}

		@Override
		void activate() {
			action.run();
		}

		@Override
		void draw(GuiGraphics g, int mouseX, int mouseY) {
			valueText(g, value());
		}
	}

	private static final class Toggle extends Row {
		private final Setting.Bool setting;
		private float knob;

		Toggle(ClickGui gui, Setting.Bool setting) {
			super(gui, setting.label, setting.help, 18);
			this.setting = setting;
			knob = setting.get() ? 1 : 0;
		}

		@Override
		String value() {
			return setting.text();
		}

		@Override
		void activate() {
			setting.set(!setting.get());
		}

		@Override
		void adjust(int direction, boolean shift) {
			setting.set(direction > 0);
		}

		@Override
		void draw(GuiGraphics g, int mouseX, int mouseY) {
			float goal = setting.get() ? 1 : 0;
			float step = Minecraft.getInstance().getDeltaTracker().getRealtimeDeltaTicks() * 0.35f;
			knob = Config.ANIMATIONS.get() ? Mth.approach(knob, goal, step) : goal;
			int x = getRight() - PAD - 18;
			int y = getY() + 5;
			int body = setting.get() ? accent() : 0xFF4A4D4B;
			g.fill(x + 1, y, x + 17, y + 9, body);
			g.fill(x, y + 1, x + 18, y + 8, body);
			int k = x + 2 + Math.round(knob * 8);
			g.fill(k, y + 1, k + 6, y + 8, setting.get() ? 0xFF1A1C1B : 0xFF9A9A9A);
		}
	}

	private static final class Cycle extends Row {
		private final Setting.Choice<?> setting;

		Cycle(ClickGui gui, Setting.Choice<?> setting) {
			super(gui, setting.label, setting.help, 18);
			this.setting = setting;
		}

		@Override
		String value() {
			return setting.text();
		}

		@Override
		void activate() {
			setting.cycle(1);
		}

		@Override
		void adjust(int direction, boolean shift) {
			setting.cycle(direction);
		}

		@Override
		void draw(GuiGraphics g, int mouseX, int mouseY) {
			valueText(g, value());
		}
	}

	/** One knob for a number, two for a range. */
	private static final class Slider extends Row {
		private final Setting<?> setting;
		private final double min;
		private final double max;
		private final double step;
		private boolean dragging;
		private boolean dragLow;

		Slider(ClickGui gui, Setting.Num s) {
			this(gui, s, s.min, s.max, s.step);
		}

		Slider(ClickGui gui, Setting.Range s) {
			this(gui, s, s.min, s.max, s.step);
		}

		private Slider(ClickGui gui, Setting<?> setting, double min, double max, double step) {
			super(gui, setting.label, setting.help, 28);
			this.setting = setting;
			this.min = min;
			this.max = max;
			this.step = step;
		}

		@Override
		String value() {
			return setting.text();
		}

		@Override
		void activate() {
			gui.edit(this, setting.text(), setting::setText);
		}

		/** Arrow keys move the value, or the upper end of a range; shift moves the lower end. */
		@Override
		void adjust(int direction, boolean shift) {
			double by = direction * Math.max(step, step < 1 ? 0.1 : 0);
			if (setting instanceof Setting.Num num) {
				num.set(num.get() + by);
			} else if (setting instanceof Setting.Range range) {
				Setting.Span span = range.get();
				range.set(shift ? new Setting.Span(Math.min(span.lo() + by, span.hi()), span.hi())
						: new Setting.Span(span.lo(), Math.max(span.hi() + by, span.lo())));
			}
		}

		@Override
		public void onClick(MouseButtonEvent event, boolean doubled) {
			dragging = event.y() >= getY() + 14;
			if (!dragging) {
				activate();
				return;
			}
			if (setting instanceof Setting.Range range) {
				double at = at(event.x());
				double toLow = Math.abs(at - range.get().lo());
				double toHigh = Math.abs(at - range.get().hi());
				dragLow = toLow < toHigh || toLow == toHigh && at < range.get().lo();
			}
			drag(event.x());
		}

		@Override
		protected void onDrag(MouseButtonEvent event, double dx, double dy) {
			if (dragging) {
				drag(event.x());
			}
		}

		private void drag(double x) {
			double value = Math.round(at(x) / step) * step;
			if (setting instanceof Setting.Num num) {
				num.set(value);
			} else if (setting instanceof Setting.Range range) {
				Setting.Span span = range.get();
				range.set(dragLow ? new Setting.Span(Math.min(value, span.hi()), span.hi()) : new Setting.Span(span.lo(), Math.max(value, span.lo())));
			}
		}

		private double at(double x) {
			return min + Mth.clamp((x - getX() - PAD) / (getWidth() - PAD * 2), 0, 1) * (max - min);
		}

		private int pixel(double value) {
			return getX() + PAD + (int) Math.round((value - min) / (max - min) * (getWidth() - PAD * 2));
		}

		@Override
		void draw(GuiGraphics g, int mouseX, int mouseY) {
			valueText(g, value());
			int y = getY() + 20;
			g.fill(getX() + PAD, y, getRight() - PAD, y + 1, TRACK);
			if (setting instanceof Setting.Range range) {
				int lo = pixel(range.get().lo());
				int hi = pixel(range.get().hi());
				g.fill(lo, y, hi, y + 1, accent());
				for (int i = 0; i < 4; i++) {
					// Two arrow heads pointing at each other, like > <
					g.fill(lo - 4, y - 3 + i, lo - 3 + i * 2, y - 2 + i, accent());
					g.fill(lo - 4, y + 3 - i, lo - 3 + i * 2, y + 4 - i, accent());
					g.fill(hi + 3 - i * 2, y - 3 + i, hi + 4, y - 2 + i, accent());
					g.fill(hi + 3 - i * 2, y + 3 - i, hi + 4, y + 4 - i, accent());
				}
			} else if (setting instanceof Setting.Num num) {
				int x = pixel(num.get());
				g.fill(getX() + PAD, y, x, y + 1, accent());
				g.fill(x - 2, y - 3, x + 3, y + 4, accent());
				g.fill(x - 3, y - 2, x + 4, y + 3, accent());
			}
		}
	}

	private static final class Field extends Row {
		private final Setting.Text setting;

		Field(ClickGui gui, Setting.Text setting) {
			super(gui, setting.label, setting.help, 32);
			this.setting = setting;
		}

		@Override
		String value() {
			return setting.text();
		}

		@Override
		void activate() {
			gui.edit(this, setting.text(), setting::setText);
		}

		@Override
		void draw(GuiGraphics g, int mouseX, int mouseY) {
			g.fill(getX() + PAD, getY() + 16, getRight() - PAD, getY() + 29, 0xFF1D1F1E);
			String shown = value().isEmpty() ? "Click to edit" : value();
			text(g, fit(shown, getWidth() - PAD * 2 - 8), getX() + PAD + 4, getY() + 19, MUTED);
		}
	}

	/** A list with a remove mark per entry and an add line at the end. */
	private static final class Entries extends Row {
		private static final int LINE = 12;
		private final Setting.Items setting;
		private int selected;

		Entries(ClickGui gui, Setting.Items setting) {
			super(gui, setting.label, setting.help + " Click x to remove, or use up, down and Delete.", 0);
			this.setting = setting;
		}

		private List<String> entries() {
			return setting.get();
		}

		@Override
		public int getHeight() {
			// Read by the layout every frame, so the panel grows with the list.
			height = 18 + LINE * (entries().size() + 1) + 4;
			return height;
		}

		@Override
		String value() {
			return entries().size() + " entries, " + (selected < entries().size() ? entries().get(selected) + " selected" : "add new");
		}

		@Override
		void activate() {
			gui.edit(this, "", text -> {
				if (!text.isBlank()) {
					setting.add(text);
				}
			});
		}

		@Override
		public boolean keyPressed(KeyEvent event) {
			int size = entries().size();
			if (event.isUp() && selected > 0) {
				selected--;
				return true;
			}
			if (event.isDown() && selected < size) {
				selected++;
				return true;
			}
			if ((event.key() == InputConstants.KEY_DELETE || event.key() == InputConstants.KEY_BACKSPACE) && selected < size) {
				setting.remove(selected);
				return true;
			}
			return super.keyPressed(event);
		}

		@Override
		public void onClick(MouseButtonEvent event, boolean doubled) {
			int line = (int) Math.floor((event.y() - getY() - 18) / LINE);
			if (line == entries().size()) {
				activate();
			} else if (line >= 0 && line < entries().size()) {
				selected = line;
				if (event.x() >= getRight() - PAD - 12) {
					setting.remove(line);
				}
			}
		}

		@Override
		void draw(GuiGraphics g, int mouseX, int mouseY) {
			for (int i = 0; i <= entries().size(); i++) {
				int y = getY() + 18 + i * LINE;
				boolean hot = isHovered() && mouseY >= y && mouseY < y + LINE || isFocused() && i == selected;
				if (hot) {
					g.fill(getX() + PAD, y, getRight() - PAD, y + LINE - 1, 0xFF262928);
				}
				if (i == entries().size()) {
					text(g, "+ Add", getX() + PAD + 4, y + 2, accent());
				} else {
					String entry = entries().get(i).replace("minecraft:", "");
					text(g, fit(entry, getWidth() - PAD * 2 - 20), getX() + PAD + 4, y + 2, MUTED);
					text(g, "x", getRight() - PAD - 9, y + 2, hot ? 0xFFF07A7A : MUTED);
				}
			}
		}
	}
}
