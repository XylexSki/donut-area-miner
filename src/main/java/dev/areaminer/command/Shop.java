package dev.areaminer.command;

import dev.areaminer.AutoAreaMiner;
import dev.areaminer.config.Config;
import dev.areaminer.config.Config.ShopMode;
import dev.areaminer.config.Config.ShopSource;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalDouble;
import java.util.Random;
import java.util.regex.Pattern;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

/**
 * Runs one shop visit at a time: send the command, read the menu, ask, click once, check the item arrived.
 * Anything unexpected closes the menu and buys nothing.
 */
public final class Shop {
	private enum State { IDLE, WAIT_MENU, READ, ASK, AFTER_CLICK, VERIFY, PLAYER_BUYS }

	public record Listing(int slot, Item item, int count, double price) {
		double each() {
			return price / count;
		}
	}

	private static final long MENU_TIMEOUT_MS = 6_000;
	private static final long ASK_TIMEOUT_MS = 60_000;
	private static final long COMMAND_GAP_MS = 500;

	private final Random random = new Random();
	private PurchaseGuard guard = new PurchaseGuard();
	private State state = State.IDLE;
	private Item item;
	private int before;
	private int commandMenu;
	private long since;
	private long readyAt;
	private Listing listing;
	private Button buy;
	private Button skip;
	private String note = "";

	public void reset() {
		guard = new PurchaseGuard();
		state = State.IDLE;
		note = "";
	}

	public boolean busy() {
		return state != State.IDLE;
	}

	/** Short status or the last problem, for the on-screen text. */
	public String note() {
		return note;
	}

	/** Sends the shop command if something is missing and every limit allows it. */
	public boolean maybeStart(Minecraft mc) {
		if (!Config.SHOP.get()) {
			return false;
		}
		Item missing = missing(mc.player.getInventory());
		if (missing == null) {
			return false;
		}
		long now = Util.getMillis();
		String refusal = guard.refuse(now, Config.SHOP_TRIES.asInt(), Config.SHOP_COOLDOWN.get());
		if (refusal != null) {
			note = refusal;
			return false;
		}
		guard.recordTry(now);
		item = missing;
		before = count(mc.player.getInventory(), item);
		commandMenu = mc.player.containerMenu.containerId;
		String command = switch (Config.SHOP_SOURCE.get()) {
			case AH -> Config.AH_CMD.get();
			case SHOP -> Config.SHOP_CMD.get();
			case ORDERS -> Config.ORDERS_CMD.get();
		};
		Home.send(mc, command.replace("%item%", BuiltInRegistries.ITEM.getKey(item).getPath().replace('_', ' ')));
		go(State.WAIT_MENU, "Opening shop for " + name(item));
		readyAt = now + COMMAND_GAP_MS;
		return true;
	}

	/** @return true while a shop visit is going on */
	public boolean tick(Minecraft mc) {
		long now = Util.getMillis();
		if (state == State.IDLE) {
			return false;
		}
		if (now < readyAt) {
			return true;
		}
		AbstractContainerScreen<?> menu = mc.screen instanceof AbstractContainerScreen<?> s && !(s instanceof InventoryScreen) ? s : null;
		boolean timedOut = now - since > (state == State.ASK ? ASK_TIMEOUT_MS : MENU_TIMEOUT_MS);
		switch (state) {
			case WAIT_MENU -> {
				if (menu != null && menu.getMenu().containerId != commandMenu) {
					boolean manual = Config.SHOP_MODE.get() == ShopMode.OPEN_ONLY || Config.SHOP_SOURCE.get() == ShopSource.ORDERS;
					go(manual ? State.PLAYER_BUYS : State.READ, manual ? "Buy " + name(item) + ", then close the menu" : "Looking for " + name(item));
					openWait();
				} else if (timedOut) {
					end(mc, "Shop menu did not open");
				}
			}
			case PLAYER_BUYS -> {
				if (menu == null) {
					end(mc, count(mc.player.getInventory(), item) > before ? "Got " + name(item) : "Nothing bought");
				}
			}
			case READ -> {
				if (menu == null) {
					end(mc, "Shop closed");
					return false;
				}
				listing = best(read(mc, menu), item, Config.BUY_LIMIT.get());
				if (listing != null) {
					if (Config.CONFIRM.get()) {
						go(State.ASK, "Confirm the purchase");
					} else {
						click(mc, menu);
					}
				} else if (timedOut) {
					end(mc, "No " + name(item) + " within the buy limit");
				}
			}
			case ASK -> {
				if (menu == null || timedOut) {
					end(mc, "Purchase skipped");
				} else if (!Screens.getButtons(menu).contains(buy)) {
					showButtons(mc, menu); // also re-adds them after a resize
				}
			}
			case AFTER_CLICK, VERIFY -> {
				if (count(mc.player.getInventory(), item) > before) {
					Webhook.send("bought " + listing.count + "x " + name(item) + " for " + money(listing.price));
					end(mc, "Bought " + name(item) + " for " + money(listing.price));
				} else if (timedOut) {
					guard.lock();
					end(mc, "Purchase not confirmed, shop is off until the next start");
				} else if (state == State.AFTER_CLICK && menu != null) {
					serverConfirm(mc, menu);
				}
			}
			default -> {
			}
		}
		return busy();
	}

	public void cancel(Minecraft mc) {
		if (busy()) {
			end(mc, "Shop cancelled");
		}
	}

	private void showButtons(Minecraft mc, AbstractContainerScreen<?> menu) {
		String label = "Buy " + listing.count + "x " + name(item) + " for " + money(listing.price);
		int width = Math.min(mc.font.width(label) + 16, menu.width - 80);
		int x = (menu.width - width - 64) / 2;
		buy = Button.builder(Component.literal(label), b -> {
			if (state == State.ASK && mc.screen == menu) {
				click(mc, menu);
			}
		}).bounds(x, 4, width, 20).build();
		skip = Button.builder(Component.literal("Skip"), b -> end(mc, "Purchase skipped")).bounds(x + width + 4, 4, 60, 20).build();
		Screens.getButtons(menu).add(buy);
		Screens.getButtons(menu).add(skip);
	}

	private void click(Minecraft mc, AbstractContainerScreen<?> menu) {
		Screens.getButtons(menu).remove(buy);
		Screens.getButtons(menu).remove(skip);
		// Menus can reorder while the player decides, so the slot must still hold the same offer.
		boolean same = read(mc, menu).stream().anyMatch(listing::equals);
		if (!same || !PurchaseGuard.affordable(OptionalDouble.of(listing.price), Config.BUY_LIMIT.get())) {
			end(mc, "Listing changed, nothing bought");
			return;
		}
		commandMenu = menu.getMenu().containerId;
		press(mc, menu, listing.slot);
		go(State.AFTER_CLICK, "Waiting for " + name(item));
		openWait();
	}

	/** Presses the server's own confirm button, once, if the price shown there is not higher than agreed. */
	private void serverConfirm(Minecraft mc, AbstractContainerScreen<?> menu) {
		Pattern pattern = Pattern.compile(Config.CONFIRM_PATTERN.get());
		Slot button = null;
		for (Slot slot : shopSlots(mc, menu)) {
			ItemStack stack = slot.getItem();
			if (stack.isEmpty()) {
				continue;
			}
			String label = stack.getHoverName().getString();
			boolean isButton = pattern.matcher(label).find() && !stack.is(item);
			if (isButton && button != null && !button.getItem().getHoverName().getString().equals(label)) {
				guard.lock();
				end(mc, "Unclear confirmation menu, nothing confirmed");
				return;
			}
			if (isButton || stack.is(item) && menu.getMenu().containerId != commandMenu) {
				List<String> lines = lines(stack);
				OptionalDouble price = Prices.highest(lines, Config.PRICE_PATTERN.get(), stack.getCount());
				if (price.isPresent() && price.getAsDouble() > listing.price) {
					guard.lock();
					end(mc, "Price went up, nothing confirmed");
					return;
				}
			}
			if (isButton) {
				button = slot;
			}
		}
		if (button != null) {
			press(mc, menu, button.index);
			go(State.VERIFY, "Waiting for " + name(item));
		}
	}

	private static void press(Minecraft mc, AbstractContainerScreen<?> menu, int slot) {
		mc.gameMode.handleInventoryMouseClick(menu.getMenu().containerId, slot, 0, ClickType.PICKUP, mc.player);
	}

	/** The cheapest affordable offer per item, or null. */
	public static Listing best(List<Listing> listings, Item item, double limit) {
		Listing best = null;
		for (Listing l : listings) {
			if (l.item == item && PurchaseGuard.affordable(OptionalDouble.of(l.price), limit) && (best == null || l.each() < best.each())) {
				best = l;
			}
		}
		return best;
	}

	private static List<Listing> read(Minecraft mc, AbstractContainerScreen<?> menu) {
		List<Listing> out = new ArrayList<>();
		for (Slot slot : shopSlots(mc, menu)) {
			ItemStack stack = slot.getItem();
			if (!stack.isEmpty()) {
				Prices.highest(lines(stack), Config.PRICE_PATTERN.get(), stack.getCount())
						.ifPresent(price -> out.add(new Listing(slot.index, stack.getItem(), stack.getCount(), price)));
			}
		}
		return out;
	}

	private static List<Slot> shopSlots(Minecraft mc, AbstractContainerScreen<?> menu) {
		return menu.getMenu().slots.stream().filter(slot -> slot.container != mc.player.getInventory()).toList();
	}

	private static List<String> lines(ItemStack stack) {
		List<String> out = new ArrayList<>();
		out.add(stack.getHoverName().getString());
		stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines().forEach(line -> out.add(line.getString()));
		return out;
	}

	private static Item missing(Inventory inventory) {
		for (String entry : Config.WANTED.get()) {
			String[] parts = entry.split("=");
			Item wanted = BuiltInRegistries.ITEM.getValue(Identifier.parse(parts[0]));
			if (count(inventory, wanted) < Integer.parseInt(parts[1])) {
				return wanted;
			}
		}
		return null;
	}

	private static int count(Inventory inventory, Item item) {
		int total = 0;
		for (int i = 0; i < inventory.getContainerSize(); i++) {
			ItemStack stack = inventory.getItem(i);
			total += stack.is(item) ? stack.getCount() : 0;
		}
		return total;
	}

	private void openWait() {
		readyAt = Util.getMillis() + (long) Config.OPEN_WAIT.get().sample(random);
	}

	private void go(State next, String text) {
		state = next;
		since = Util.getMillis();
		note = text;
		AutoAreaMiner.debug("Shop: {} ({})", next, text);
	}

	private void end(Minecraft mc, String text) {
		go(State.IDLE, text);
		if (mc.screen instanceof AbstractContainerScreen<?> && mc.player != null) {
			mc.player.closeContainer();
		}
	}

	private static String name(Item item) {
		return item.getName(item.getDefaultInstance()).getString();
	}

	private static String money(double value) {
		return String.format(java.util.Locale.ROOT, "$%,.0f", value);
	}
}
