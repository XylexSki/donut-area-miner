package dev.areaminer.test;

import com.mojang.brigadier.arguments.StringArgumentType;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.phys.BlockHitResult;

/** Test-only stand-in for a server with a 3x3 pickaxe, /ah and homes. Not part of the mod. */
public final class FakeServer implements ModInitializer {
	static final List<String> COMMANDS = Collections.synchronizedList(new ArrayList<>());
	static volatile boolean area3x3 = true;
	static volatile int sold;
	/** Ticks until the other eight blocks break, like a server far away. */
	static volatile int lag;
	private static final List<Late> LATE = new ArrayList<>();

	private record Late(int due, Runnable clear) {
	}

	@Override
	public void onInitialize() {
		PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, entity) -> {
			if (!area3x3 || !(player.pick(6, 1, false) instanceof BlockHitResult)) {
				return;
			}
			// The broken block is already gone, so work the face out from the eye position.
			Direction.Axis axis = Direction.getApproximateNearest(player.getViewVector(1)).getAxis();
			int due = level.getServer().getTickCount() + lag;
			for (int a = -1; a <= 1; a++) {
				for (int b = -1; b <= 1; b++) {
					BlockPos other = switch (axis) {
						case X -> pos.offset(0, a, b);
						case Y -> pos.offset(a, 0, b);
						case Z -> pos.offset(a, b, 0);
					};
					Runnable clear = () -> {
						if (level.getBlockState(other).is(state.getBlock())) {
							level.destroyBlock(other, false);
						}
					};
					if (lag == 0) {
						clear.run();
					} else {
						LATE.add(new Late(due, clear));
					}
				}
			}
		});
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			while (!LATE.isEmpty() && LATE.getFirst().due <= server.getTickCount()) {
				LATE.removeFirst().clear.run();
			}
		});
		CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> {
			dispatcher.register(Commands.literal("ah").then(Commands.argument("item", StringArgumentType.greedyString()).executes(c -> {
				COMMANDS.add("ah " + StringArgumentType.getString(c, "item"));
				openShop(c.getSource().getPlayerOrException());
				return 1;
			})));
			for (String name : List.of("delhome", "home")) {
				dispatcher.register(Commands.literal(name).then(Commands.argument("slot", StringArgumentType.word()).executes(c -> {
					COMMANDS.add(name + " " + StringArgumentType.getString(c, "slot"));
					return 1;
				})));
			}
			dispatcher.register(Commands.literal("sethome").executes(c -> {
				COMMANDS.add("sethome");
				return 1;
			}));
		});
	}

	private static ItemStack offer(ItemStack stack, String price) {
		stack.set(DataComponents.LORE, new ItemLore(List.of(Component.literal("Price: " + price), Component.literal("Seller: Test"))));
		return stack;
	}

	private static void openShop(ServerPlayer player) {
		SimpleContainer shop = new SimpleContainer(27);
		shop.setItem(10, offer(new ItemStack(Items.DEEPSLATE, 64), "$900K"));
		shop.setItem(11, offer(new ItemStack(Items.DEEPSLATE, 64), "$1,280"));
		shop.setItem(12, offer(new ItemStack(Items.DEEPSLATE, 1), "$600"));
		shop.setItem(13, offer(new ItemStack(Items.STONE, 64), "$1"));
		player.openMenu(new SimpleMenuProvider((id, inventory, p) -> new Shop(id, inventory, shop), Component.literal("Auction")));
	}

	private static final class Shop extends ChestMenu {
		private final SimpleContainer shop;
		private boolean confirming;

		Shop(int id, Inventory inventory, SimpleContainer shop) {
			super(MenuType.GENERIC_9x3, id, inventory, shop, 3);
			this.shop = shop;
		}

		@Override
		public void clicked(int slot, int button, ClickType type, Player player) {
			if (confirming && slot == 15) {
				sold++;
				player.getInventory().add(new ItemStack(Items.DEEPSLATE, 64));
				((ServerPlayer) player).closeContainer();
			} else if (!confirming && slot == 11) {
				confirming = true;
				shop.clearContent();
				ItemStack yes = new ItemStack(Items.LIME_STAINED_GLASS_PANE);
				yes.set(DataComponents.CUSTOM_NAME, Component.literal("CONFIRM"));
				ItemStack no = new ItemStack(Items.RED_STAINED_GLASS_PANE);
				no.set(DataComponents.CUSTOM_NAME, Component.literal("CANCEL"));
				shop.setItem(11, no);
				shop.setItem(13, offer(new ItemStack(Items.DEEPSLATE, 64), "$1,280"));
				shop.setItem(15, yes);
			}
			broadcastFullState();
		}
	}
}
