package dev.areaminer.gui;

import com.mojang.blaze3d.platform.InputConstants;
import dev.areaminer.AutoAreaMiner;
import dev.areaminer.config.Config;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/** The settings screen: one panel per section, laid out in as many columns as fit. */
public final class ClickGui extends Screen {
	private static final int TOP = 24;
	private static final int GAP = 6;
	private static final int HEADER = 18;
	private static final Set<String> COLLAPSED = new HashSet<>();

	private final Map<String, Panel> panels = new LinkedHashMap<>();
	private double scroll;
	private int contentHeight;
	private EditBox editor;
	private Consumer<String> editorSave;
	private Row editorRow;
	private String error = "";
	private KeyMapping capturing;
	private boolean resetArmed;
	private boolean copied;

	private static final class Panel {
		final List<Row> rows = new ArrayList<>();
		int x;
		int y;
		int width;
		int height;

		boolean headerAt(double mx, double my) {
			return mx >= x && mx < x + width && my >= y && my < y + HEADER;
		}
	}

	public ClickGui() {
		super(Component.literal("Auto Area Miner settings"));
	}

	@Override
	protected void init() {
		panels.clear();
		editor = null;
		Panel actions = panel("Actions");
		add(actions, new Row.Action(this, "Mining", "Start or stop. First left-click and right-click two corner blocks with a wooden hoe, then hold your mining tool.",
				() -> AutoAreaMiner.AUTOMATION.running() ? "Stop" : "Start", () -> {
					onClose();
					AutoAreaMiner.AUTOMATION.toggle(minecraft);
				}));
		add(actions, keyRow("Start / stop key", AutoAreaMiner.TOGGLE_KEY));
		add(actions, keyRow("Menu key", AutoAreaMiner.GUI_KEY));
		add(actions, new Row.Action(this, "Copy config", "Copy all settings to the clipboard. The webhook address is left out.",
				() -> copied ? "Copied" : "", () -> {
					minecraft.keyboardHandler.setClipboard(Config.shareable());
					copied = true;
				}));
		add(actions, new Row.Action(this, "Reset all", "Put every setting back to its default. Click twice to confirm.",
				() -> resetArmed ? "Click again" : "", () -> {
					if (resetArmed) {
						Config.reset();
						rebuildWidgets();
					}
					resetArmed = !resetArmed;
				}));
		Config.SECTIONS.forEach((name, settings) -> settings.forEach(s -> add(panel(name), Row.of(this, s))));
		layout();
	}

	private Panel panel(String name) {
		return panels.computeIfAbsent(name, k -> new Panel());
	}

	private void add(Panel panel, Row row) {
		panel.rows.add(row);
		addRenderableWidget(row);
	}

	private Row keyRow(String label, KeyMapping key) {
		return new Row.Action(this, label, "Click, then press a key. Escape cancels, Delete clears it. Also listed in Controls.",
				() -> capturing == key ? "Press a key" : key.getTranslatedKeyMessage().getString(), () -> capturing = key);
	}

	private void layout() {
		int panelWidth = Math.min(Config.PANEL_WIDTH.asInt(), width - GAP * 2);
		int columns = Math.max(1, (width - GAP) / (panelWidth + GAP));
		int left = (width - columns * (panelWidth + GAP) + GAP) / 2;
		int[] bottoms = new int[columns];
		scroll = Mth.clamp(scroll, 0, Math.max(0, contentHeight - (height - TOP)));
		for (Map.Entry<String, Panel> entry : panels.entrySet()) {
			Panel panel = entry.getValue();
			int column = 0;
			for (int i = 1; i < columns; i++) {
				if (bottoms[i] < bottoms[column]) {
					column = i;
				}
			}
			boolean open = !COLLAPSED.contains(entry.getKey());
			panel.x = left + column * (panelWidth + GAP);
			panel.y = TOP + GAP + bottoms[column] - (int) scroll;
			panel.width = panelWidth;
			int y = panel.y + HEADER + 2;
			for (Row row : panel.rows) {
				row.visible = open;
				row.setPosition(panel.x, y);
				row.setWidth(panelWidth);
				y += open ? row.getHeight() : 0;
			}
			panel.height = open ? y + 3 - panel.y : HEADER;
			bottoms[column] += panel.height + GAP;
		}
		contentHeight = GAP;
		for (int bottom : bottoms) {
			contentHeight = Math.max(contentHeight, bottom + GAP);
		}
		if (editor != null) {
			editor.setPosition(editorRow.getX() + 4, editorRow.getBottom() - 17);
		}
	}

	/** Opens a text box on a row. {@code save} may throw IllegalArgumentException to reject the text. */
	void edit(Row row, String text, Consumer<String> save) {
		closeEditor();
		editorRow = row;
		editorSave = save;
		editor = new EditBox(font, row.getWidth() - 8, 16, Component.literal(row.label));
		editor.setMaxLength(4096);
		editor.setValue(text);
		addRenderableWidget(editor);
		setFocused(editor);
		layout();
	}

	boolean editing() {
		return editor != null;
	}

	private void commitEditor() {
		try {
			editorSave.accept(editor.getValue());
			closeEditor();
		} catch (IllegalArgumentException e) {
			error = e.getMessage();
		}
	}

	private void closeEditor() {
		if (editor != null) {
			removeWidget(editor);
			editor = null;
			setFocused(editorRow);
		}
		error = "";
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
		layout();
		g.enableScissor(0, TOP, width, height);
		panels.forEach((name, panel) -> drawPanel(g, name, panel));
		super.render(g, mouseX, mouseY, delta);
		if (editor != null && !error.isEmpty()) {
			int y = editor.getBottom() + 1;
			g.fill(editor.getX(), y, editor.getX() + Row.width(error) + 6, y + 12, 0xFF4A1C1C);
			Row.text(g, error, editor.getX() + 3, y + 2, 0xFFFFB3B3);
		}
		g.disableScissor();
		g.fill(0, 0, width, TOP, 0xF0151716);
		g.drawString(font, title, 8, 8, 0xFFF2F2F2, false);
		String state = AutoAreaMiner.AUTOMATION.running() ? "On: " + AutoAreaMiner.AUTOMATION.status() : "Off";
		g.drawString(font, state, width - 8 - font.width(state), 8, Row.MUTED, false);
	}

	private void drawPanel(GuiGraphics g, String name, Panel p) {
		if (Config.SHADOWS.get()) {
			g.fill(p.x + 2, p.y + 2, p.x + p.width + 2, p.y + p.height + 2, 0x60000000);
		}
		g.fill(p.x, p.y, p.x + p.width, p.y + p.height, 0xF0101211);
		g.fill(p.x, p.y, p.x + p.width, p.y + HEADER, 0xFF1B1D1C);
		Row.text(g, name, p.x + Row.PAD, p.y + 5, 0xFFF2F2F2);
		Row.text(g, COLLAPSED.contains(name) ? "+" : "-", p.x + p.width - Row.PAD - 5, p.y + 5, Row.MUTED);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubled) {
		capturing = null;
		if (editor != null) {
			if (editor.isMouseOver(event.x(), event.y())) {
				return editor.mouseClicked(event, doubled);
			}
			commitEditor();
			return true;
		}
		if (event.y() < TOP) {
			return false;
		}
		for (Map.Entry<String, Panel> entry : panels.entrySet()) {
			if (entry.getValue().headerAt(event.x(), event.y())) {
				if (!COLLAPSED.remove(entry.getKey())) {
					COLLAPSED.add(entry.getKey());
				}
				return true;
			}
		}
		return super.mouseClicked(event, doubled);
	}

	@Override
	public boolean mouseScrolled(double x, double y, double dx, double dy) {
		scroll -= dy * 20;
		return true;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (capturing != null) {
			if (!event.isEscape()) {
				boolean clear = event.key() == InputConstants.KEY_DELETE;
				capturing.setKey(clear ? InputConstants.UNKNOWN : InputConstants.getKey(event));
				KeyMapping.resetMapping();
				minecraft.options.save();
			}
			capturing = null;
			return true;
		}
		if (editor != null) {
			if (event.isConfirmation()) {
				commitEditor();
				return true;
			}
			if (event.isEscape()) {
				closeEditor();
				return true;
			}
			error = "";
			return editor.keyPressed(event);
		}
		return super.keyPressed(event);
	}

	/** Keeps the row chosen with the keyboard on screen. */
	@Override
	public void setFocused(GuiEventListener listener) {
		super.setFocused(listener);
		if (listener instanceof Row row && minecraft.getLastInputType().isKeyboard()) {
			if (row.getY() < TOP + HEADER) {
				scroll -= TOP + HEADER - row.getY();
			} else if (row.getBottom() > height) {
				scroll += row.getBottom() - height + GAP;
			}
		}
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void removed() {
		Config.save(AutoAreaMiner.configFile());
	}
}
