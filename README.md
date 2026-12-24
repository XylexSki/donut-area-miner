# Auto Area Miner

A client-side Fabric mod for Minecraft 1.21.11. It mines the area you select with a 3x3 tool, lane by lane and layer by layer, walks through caves inside that area, and gives control back the moment you touch a key or the mouse. Or let it [only show you the way](#mining-guide) and mine yourself.

**Check the server's rules first.** Many servers ban automated mining. This mod does nothing to hide itself, and "Humanized camera" is only for looks.

## Download

[Download auto-area-miner-1.7.0.zip](https://github.com/XylexSki/donut-area-miner/raw/main/download/auto-area-miner-1.7.0.zip). Unzip it and put the `.jar` in your `mods` folder together with [Fabric API](https://modrinth.com/mod/fabric-api) for 1.21.11, on Fabric Loader 0.19.0 or newer.

## Build and run

You need JDK 21. Nothing else has to be installed.

```bash
./gradlew build
```

The mod is `build/libs/auto-area-miner-1.7.0.jar`.

To try it in a development client:

```bash
./gradlew runClient
```

## Use

1. Select an area (see below).
2. Stand within 5 blocks of it and hold your mining tool.
3. Press **K** to start or stop.
4. Press **Right Shift** for the settings.

Both keys can be changed in the settings menu or in Controls. Settings are saved in `config/auto-area-miner.json`.

In the menu: click a name to change it, click a number to type it, drag the sliders, scroll to see more, click a panel title to fold it. By keyboard: Tab moves, Enter opens or toggles, left and right adjust, Shift with left and right moves the lower end of a range.

### Select an area

Hold a **wooden hoe** in your main hand:

- **Left-click** a block to set position 1.
- **Right-click** a block to set position 2.

The two blocks are opposite corners of the box, and both are part of it. If you click a floor block, that floor layer is mined too. Chat shows each position and the final size, and the box is outlined while you hold the hoe.

- Click again to move a corner. Stop mining first.
- Both corners must be in the same world. Setting one in another world clears the old selection.
- The selection is only in your own game. It is forgotten when you leave or switch servers.
- Up to 4,000,000 blocks can be mined at once.
- While you hold the wooden hoe it does not break blocks, till the ground or open chests, and these clicks are not sent to the server. Hitting mobs and every other item work as usual.

### Mining guide

Turn on `Guide only` in the settings, then start with **K** as usual. The mod shows what to do and you do it:

- **Red line:** the rest of the snake route in this layer.
- **Marked block:** the next one to mine. For a 3x3 tool it is the middle of the 3x3.
- **Line with a square at its end:** where to stand next.
- **Text in the corner:** what to do now, and which layer and lane you are in.
- Sometimes it asks you to place a block, then break it. That opens the next layer cleanly. Over a gap it marks where to place blocks to walk on.

The mod presses no key, turns no camera, moves no item and sends no command in this mode, so shop, home and auto-eat are off too. It cannot stop you from hitting a block outside the area. It pauses when you leave the area or your tool is missing or nearly worn out. The guide always uses lanes.

### Mining pattern

With `Mining pattern` on **Lanes** (default) the mod mines like this, from the top layer down:

1. It starts at the corner nearest to you and goes up the first lane, in the direction you look.
2. It turns one block before the edge, crosses to the next lane and comes back down. Every lane is the middle of the 3 blocks it clears, so lanes are up to three blocks apart and nothing next to the area breaks. An area 8 wide has lanes 2, 4 and 7.
3. At the end of a layer it opens the next one: place a block at the edge, break that same block, walk there, break another block. Those two hits open one row, 3 deep, and nothing else.
4. The next layer runs the same way, starting where the last one ended.

- A layer is up to 3 blocks high, the height of the 3x3.
- **Middle block missing?** The mod places a block in the hole and breaks it, which clears the full 3x3. So it stays on the lane and the next lanes keep their middle blocks.
- **Nothing outside the selection is broken.** A hit is only made if the whole 3x3 fits inside. The one exception is a selection 1 block high, see below.
- Blocks no such hit can reach get a helper: the mod places a block in the right spot and breaks it. What still cannot be done stays, and the mod says how many blocks are left. Areas less than 3 wide or high inside solid rock are the usual case.
- Step 3, missing middles and the helper need a `Support` block in your inventory (Deepslate unless you change it) and a 3x3 tool. Without them the mod digs down at the edge and may leave a few blocks.
- If one hit above or below the hole takes everything that is left there, the mod does that and saves the block.
- To enter the first layer from above, stand on top of the area. If its side is open, the mod walks in from there.
- If something that is not mined, like an ore or bedrock, blocks a lane, the mod goes around it, and comes back to the parts it had to pass over as soon as there is a way. What no lane can reach, or what was not loaded yet, is mined nearest first before the next layer.
- **Selected only the top blocks?** Stand on them and start. The mod goes down and mines a full layer, 3 blocks deep, so 2 blocks below your selection. Set `Flat area depth` to 1 to mine only what you selected. Seen from the side, a selection 1 block high uses the nearest block.
- `Auto move` off always uses the nearest block.
- If there is a cave or a pit where a layer should be opened, the mod opens it further along.
- The rest of the lane is drawn in red while mining.

Choose **Nearest** for the old behaviour: always the closest block.

### Auto-eat

When hunger is at or below `Eat at hunger` (12 of 20 by default) the mod stops mining, takes the chosen `Food` (Steak or Golden Carrots) from the hotbar, eats until hunger is above that number and goes on mining with the tool.

- Only the hotbar counts, not the backpack or the other hand.
- Without the chosen food in the hotbar mining pauses and the status line says so. It goes on by itself once you add some. Turn on `Debug` to also see your hunger and whether the food was found, and to write it to the game log.
- It sneaks while eating, so it cannot slip off an edge or open a chest in front of it.
- Set `Eat at hunger` to 0 to turn it off.

## How it works

Every tick does one thing, in this order: safety checks, item moves, shop, home, eating, mining, sealing fluids, walking. In a lane it walks while it mines, and left click stays held from block to block. Minecraft itself waits 5 ticks (a quarter of a second) between two blocks unless the tool breaks them instantly; the mod keeps that pause. Mining, walking and placing press your normal controls, so vanilla code sends every action. On open ground the mod cuts corners, weaves a little and looks ahead instead of at the next block; the view stays level between two blocks. That is only for looks, it does not hide the mod from a server. The mod never edits the world or builds block packets itself.

| Package | Job |
|---|---|
| `AutoAreaMiner` | Start-up, keybinds, events |
| `Automation`, `Safety` | Main loop, guide, pause and stop rules |
| `config` | All settings, validation, saving |
| `world` | Selection, simplified view of nearby blocks |
| `mining` | 3x3 shape and target choice, never outside the area |
| `nav` | Lanes, path search and walking |
| `camera`, `mixin` | Turning, in every frame |
| `action` | Wooden hoe clicks, keys, block placing, item moves, eating |
| `command` | Shop, home, prices, webhook |
| `gui` | Menu, status text, outlines |

```text
.gitignore
LICENSE
README.md
build.gradle
download/auto-area-miner-1.7.0.zip
gradle.properties
gradle/wrapper/gradle-wrapper.jar
gradle/wrapper/gradle-wrapper.properties
gradlew
gradlew.bat
settings.gradle
src/gametest/java/dev/areaminer/test/FakeServer.java
src/gametest/java/dev/areaminer/test/InGameTest.java
src/gametest/resources/fabric.mod.json
src/main/java/dev/areaminer/AutoAreaMiner.java
src/main/java/dev/areaminer/Automation.java
src/main/java/dev/areaminer/Safety.java
src/main/java/dev/areaminer/action/Eater.java
src/main/java/dev/areaminer/action/InventoryMover.java
src/main/java/dev/areaminer/action/Keys.java
src/main/java/dev/areaminer/action/Placer.java
src/main/java/dev/areaminer/action/SelectionWand.java
src/main/java/dev/areaminer/camera/CameraController.java
src/main/java/dev/areaminer/camera/CameraMotion.java
src/main/java/dev/areaminer/command/Home.java
src/main/java/dev/areaminer/command/Prices.java
src/main/java/dev/areaminer/command/PurchaseGuard.java
src/main/java/dev/areaminer/command/Shop.java
src/main/java/dev/areaminer/command/Webhook.java
src/main/java/dev/areaminer/config/Config.java
src/main/java/dev/areaminer/config/Setting.java
src/main/java/dev/areaminer/gui/ClickGui.java
src/main/java/dev/areaminer/gui/Overlay.java
src/main/java/dev/areaminer/gui/Row.java
src/main/java/dev/areaminer/mining/MiningPattern.java
src/main/java/dev/areaminer/mining/Target.java
src/main/java/dev/areaminer/mining/TargetSelector.java
src/main/java/dev/areaminer/mixin/GameRendererMixin.java
src/main/java/dev/areaminer/nav/LaneRoute.java
src/main/java/dev/areaminer/nav/Patch.java
src/main/java/dev/areaminer/nav/PathSearch.java
src/main/java/dev/areaminer/nav/Walker.java
src/main/java/dev/areaminer/world/Area.java
src/main/java/dev/areaminer/world/Cell.java
src/main/java/dev/areaminer/world/Grid.java
src/main/java/dev/areaminer/world/Selection.java
src/main/java/dev/areaminer/world/WorldGrid.java
src/main/resources/assets/autoareaminer/lang/en_us.json
src/main/resources/autoareaminer.mixins.json
src/main/resources/fabric.mod.json
src/test/java/dev/areaminer/CameraMotionTest.java
src/test/java/dev/areaminer/ConfigTest.java
src/test/java/dev/areaminer/LaneRouteTest.java
src/test/java/dev/areaminer/MiningTest.java
src/test/java/dev/areaminer/PathSearchTest.java
src/test/java/dev/areaminer/RulesTest.java
src/test/java/dev/areaminer/SelectionTest.java
src/test/java/dev/areaminer/TestGrid.java
```

## Assumptions

- **3x3 tool.** Vanilla has no such tool. The mod breaks one block the normal way and expects the server or item to clear the other eight. If nothing else breaks, it carries on with the blocks that are left, or you can choose Single block.
- **3x3 direction.** Tools line up their 3x3 in different ways. With `3x3 plane` on Auto the mod only makes hits that stay inside the area for every way it knows, and works out yours from what breaks. If your tool does something else, for example 5x5, blocks outside can still go.
- **Screenshots.** All options in the 12 screenshots are included. `Webhook`, `Buy limit`, `Home slot` and `Debug` had no description there, so their behaviour is a best guess. Slider limits that were not written down are estimates. Options from other modules (Freelook, Freecam, Break Reset) are left out.
- **DonutSMP commands.** Defaults follow a community wiki summary, not official documentation, and were not tried on the live server: `/ah name`, `/orders name`, `/sethome` without a slot. `/shop` is a guess. Every command can be changed.
- **Server menus.** Their layout is unknown. The mod looks only for the wanted item with a readable price in its description, and a button whose name matches the confirm pattern.

## Shop safeguards

Off by default. When on:

- Your inventory is checked first. A command is sent only when a wanted item is below its amount.
- `Open menu only` (default) never clicks. `Find listing` picks the cheapest offer per item within the buy limit.
- `Ask before buying` (default) shows the exact item and price and waits for your click.
- The offer is read again right before the click. If it changed, nothing is bought.
- Unclear prices such as `$1.200` are refused. If several prices are shown, the highest counts.
- Tries, cooldown and buy limit cap the total. If a purchase cannot be verified, the shop stays off until the next start.
- `/orders` only opens the menu.

An offer is matched by item type only, so read the enchantments yourself before you confirm a tool.

## Limits

- Pathfinding is simple: flat ground, one-block climbs, small drops, bridges and single steps. No swimming, ladders, parkour or pillaring up.
- The mod may walk up to 5 blocks outside the selection, for example to mine a wall from in front of it.
- Only chunks your client has loaded can be mined. If part of the selection is too far away, the mod says so when it stops.
- Full-cube blocks only. A block hidden behind vines, grass or torches is skipped.
- Targets touching lava or water are sealed or skipped, never mined open.
- When something cannot be reached safely, mining stops and tells you how many blocks are left.

## Settings

### Mining

| Setting | Default | Allowed | What it does |
|---|---|---|---|
| Guide only | off | on, off | Only show the route and the next block. You do all the mining, walking and placing, the mod presses nothing. A change counts from the next start. |
| Tool mode | 3x3 tool | 3x3 tool, Single block | 3x3 tool: break one block and let the server or item clear the other eight. Single block: break every block one by one. |
| 3x3 plane | Auto | Auto, Always upright, Block face, Look direction | How your tool lines up its 3x3. Auto: only make hits that stay inside the area for every kind of tool, and find out which one you have. Always upright: a wall across the way you face, even when you hit the floor. Block face: flat on the face you hit. Look direction: across your view, flat when you look down. |
| 3x3 update wait | 4 | 0 to 20 | Extra ticks the server gets to remove the other blocks of a 3x3 before the mod hits them again. Your ping is added to it. Mining goes on meanwhile. |
| Click delay | 2 | 0 to 20 | Ticks the crosshair rests on a block before a mouse button goes down, 20 are one second. The left button then stays down from block to block. 0 presses at once. |
| Mining pattern | Lanes | Lanes, Nearest | Lanes: up one lane and down the next, layer by layer from the top. Nearest: always the closest block. Lanes needs Auto move. |
| Flat area depth | 3 | 1 to 60 | How deep lanes go when the selection is 1 block high and you start on top of it. 3 is one full layer for a 3x3 tool. 1 mines only what you selected. |
| Target priority | Nearest | Nearest, Top down, Least turning | Which block comes next once the 3x3 in front of you is clear. With lanes this only applies to blocks the lanes left behind. |
| Show area | on | on, off | Outline the selected area while you hold the wooden hoe or mine, plus the current target and the walking path. |
| Debug | off | on, off | Show extra details on screen and write state changes to the game log. |

### Blocks

| Setting | Default | Allowed | What it does |
|---|---|---|---|
| Target blocks | minecraft:stone, minecraft:deepslate, minecraft:cobblestone, minecraft:cobbled_deepslate, minecraft:granite, minecraft:diorite, minecraft:andesite, minecraft:tuff, minecraft:netherrack | block ids, comma separated | Blocks to mine. Full cubes only. Support blocks placed by the mod are never mined again. |
| Support | Deepslate | Auto, Deepslate, Cobbled Deepslate, Cobblestone, Stone, Netherrack, Dirt | Choose the block used for bridges, steps, fluid seals and missing middle blocks of a 3x3. Auto uses common full blocks you already carry. |
| Place delay | 3 - 12 | 0 to 20 (min, max) | Total ticks between placements, sampled once per placement in the selected range. No fixed delay is added. Equal endpoints give a fixed delay; placement confirmations still apply. |
| Seal fluids | on | on, off | Place a support block into open lava or water that touches a target. Hidden pockets are never opened, so blocks around them are skipped. |

### Navigation

| Setting | Default | Allowed | What it does |
|---|---|---|---|
| Auto move | on | on, off | Walk to the next reachable block inside the area. When off, only blocks within reach are mined. |
| Bridges and steps | on | on, off | Place support blocks to cross gaps or climb two-high ledges. |
| Max drop | 1 | 0 to 3 | Highest ledge to walk down. A drop above 1 may leave no way back up. Going down to the next layer or to the last blocks may take 3, which does not hurt. |
| Hazard distance | 1 | 0 to 3 | Blocks to stay away from lava, fire, cactus and other harmful blocks while walking. |
| Sneak at ledges | on | on, off | Sneak next to drops so you cannot slip off. |
| Input wait | 2 | 0 to 2 | Seconds. Pause while any player input is held, then wait this long after release before resuming. Zero resumes right after release; menus opened by the mod recover on their own. Menus you open stay paused until closed. |
| Stop at health | 10 | 0 to 20 | Stop when health is at or below this. 20 is full health, 2 is one heart. 0 turns it off. |

### Camera

| Setting | Default | Allowed | What it does |
|---|---|---|---|
| Interpolation Camera | on | on, off | Smooth camera: every turn speeds up and slows down gently and is drawn in every frame, instead of jumping 20 times a second. |
| Aim speed | 1.7 - 27.77 | 1 to 90 (min, max) | Top speed of the camera in degrees per tick (20 ticks a second), 1 to 90. It caps yaw and pitch together. Lower is calmer but mines slower. Set both endpoints equal for a fixed top speed. |
| Vary Aim Speed | on | on, off | Smoothly change speed within the Aim speed range during a turn. When off, one speed is picked per turn. Equal endpoints give a fixed top speed. |
| Humanized camera | off | on, off | Add a slight curve and small timing changes to each turn. For looks only: it does not hide automation from a server. |
| Humanize amount | 40 | 0 to 100 | Percent. Higher means wider curves and longer pauses before a turn. Every turn still ends on its target. |

### Inventory

| Setting | Default | Allowed | What it does |
|---|---|---|---|
| Open inv. wait | 200 - 450 | 0 to 1000 (min, max) | Milliseconds. Wait once after opening an inventory menu, sampled in this range. Inventory speed controls later clicks. Drag either endpoint or type minimum, maximum. |
| Inventory speed | 300 - 900 | 0 to 1000 (min, max) | Milliseconds. Wait between automated inventory actions, sampled in this range. Open inventory wait is not added to it. Server confirmations still apply. |
| Click swaps | off | on, off | Move stacks with left-click pickup, destination click, then return any displaced stack before closing. Turn off to use hotbar-key swaps. |
| Replace tool | on | on, off | When the tool is missing or worn out, switch to another of the same item from your inventory. |
| Tool durability | 10 | 1 to 500 | Treat the tool as used up at or below this many uses left, so it never breaks. |
| Free slots | 1 | 0 to 9 | Needs at least this many empty slots to keep mining. 0 ignores a full inventory. |
| On problem | Pause | Pause, Stop | What to do when the tool is gone or the inventory is full. Pause carries on by itself once you fix it. |

### Food

| Setting | Default | Allowed | What it does |
|---|---|---|---|
| Eat at hunger | 12 | 0 to 19 | Pause mining and eat when hunger is at or below this. 20 is a full bar, 2 is one drumstick. 0 turns it off. |
| Food | Steak | Steak, Golden Carrots | What to eat, always from the hotbar. When it runs out mining pauses, and goes on by itself once you add more. |

### Home

| Setting | Default | Allowed | What it does |
|---|---|---|---|
| Use home | off | on, off | Save safe layer checkpoints for recovery. WARNING: saving deletes and replaces the home in the slot below, without asking. |
| Return with | /home | /home, /tp | /home for servers with homes such as DonutSMP. /tp remembers coordinates instead and needs permission to teleport. |
| Home slot | 3 | 1 to 10 | The home that checkpoints overwrite. |
| Command delay (s) | 1.3 - 2 | 0.5 to 2 (min, max) | Seconds. Random wait for home and tp commands. Saving sends delete, waits, then sets without confirmation. Returning sends the command once and waits. Shop commands use their own 0.5-second gap. |
| Delete home | /delhome %slot% | a / command | Command to send. %slot% becomes the home slot. |
| Set home | /sethome | a / command | Command to send. On DonutSMP this fills the next free slot, so slots below yours must be in use. Elsewhere try /sethome %slot%. |
| Go home | /home %slot% | a / command | Command to send. %slot% becomes the home slot. |
| Teleport | /tp %x% %y% %z% | a / command | Command to send. Used when Return with is /tp. |

### Shop Commands

| Setting | Default | Allowed | What it does |
|---|---|---|---|
| Shop commands | off | on, off | Allow /ah, /shop or /orders when a wanted item runs low. Off means no shop command is ever sent. |
| Wanted items | (empty) | item=amount, comma separated | Items to keep in stock, such as deepslate=64. A purchase is only considered when you carry fewer than this. |
| Buy from | Auction house | Auction house, Shop, Orders | Which command to use. Orders only ever opens the menu, because clicking there can hand over your items. |
| Shop mode | Open menu only | Open menu only, Find listing | Open menu only: you do the buying. Find listing: the mod picks the best listing within the buy limit. |
| Ask before buying | on | on, off | Show the item and price with a Buy button before anything is clicked. Turn off to let the mod spend money on its own. |
| Buy limit | 670000 | 0 to 2000000 | Highest price for one purchase. Listings without a readable price are never bought. |
| Tries per session | 3 | 1 to 20 | Shop commands allowed from Start to Stop, whether or not they succeed. Most you can spend is this times the buy limit. |
| Shop cooldown (s) | 30 | 5 to 600 | Seconds between shop commands. |
| Auction command | /ah %item% | a / command | Command to send. %item% becomes the item name. |
| Shop command | /shop | a / command | Command to send. %item% becomes the item name. |
| Orders command | /orders %item% | a / command | Command to send. %item% becomes the item name. |
| Price pattern | \$\s?(\d[\d,]*(?:\.\d+)?)([KMBkmb])? | regex with 1 or 2 groups | How prices look in item descriptions. Group 1 is the number, group 2 an optional K, M or B. |
| Confirm button | (?i)\b(confirm\|accept)\b | regex | Name of the button in the server's own confirmation menu, if it has one. |

### Alerts

| Setting | Default | Allowed | What it does |
|---|---|---|---|
| Webhook | (empty) | empty or https:// address | Optional Discord webhook that gets a short message when mining stops or something is bought. No name or position is sent. |

### GUI

| Setting | Default | Allowed | What it does |
|---|---|---|---|
| Panel width | 145 | 110 to 240 | Width of each settings panel. |
| Text size | 90 | 70 to 130 | Percent. Size of the text in this menu. |
| Shadows | on | on, off | Draw a shadow behind each panel. |
| Animations | on | on, off | Slide switches instead of flipping them at once. |
| Accent | White | White, Cyan, Green, Purple, Orange | Highlight colour in the menu, status text and outline. |

## Tests

Logic tests (area selection, 3x3 orientation, target choice, cave edge cases, pause rules, settings, prices, purchase limits):

```bash
./gradlew test
```

In-game tests. This opens a real client, builds a test world and plays it, with a stand-in for the server's 3x3 tool, `/ah` and homes:

```bash
./gradlew runClientGameTest
```

If it stops with `Network synchronizer in invalid state`, that is a timing bug in Fabric's test tool, not a failed check. Run it again, or run a part of it by setting `SCENARIO`, for example `SCENARIO=woodenHoeSelects,startNeedsASelection`.

### Check by hand on your server

- [ ] A wooden hoe sets both corners, and the chat shows the size you expect.
- [ ] One hit with your tool clears the 3x3 the mod expects. If blocks outside the area break, stop and set `3x3 plane` by hand.
- [ ] Blocks do not come back after mining. If they do, raise `3x3 update wait`.
- [ ] Pressing any movement key pauses at once.
- [ ] `/sethome` and `/home` use the slot you picked, before you turn on `Use home`.
- [ ] The Buy button shows the right item and price, with `Ask before buying` on.

## License

MIT, see `LICENSE`. No third-party code is included. The Gradle wrapper files come from the Gradle project (Apache 2.0).
