# AutoMiner
Server-side Paper 26.4 automated 3×3 tunnel mining barrel for vanilla clients.

Requires Java 25 and Maven. Run `mvn clean package`, or download the AutoMiner artifact from GitHub Actions. Place the jar in `plugins` and restart.

Craft with a diamond pickaxe above a barrel, iron blocks on either side, and a furnace below. Or use `/autominer give` (OP). Place the barrel on dry solid ground while facing your intended tunnel direction. Right-click to open its 36-slot menu: 27 real barrel storage slots and a separate control row. Load coal or charcoal, then click the green Start mining button; the menu closes automatically. Open the menu and click the red Stop mining button to pause. Sneak-right-click still toggles mining. Left/right clicks and shift-click transfers are supported; dragging into the storage area, hotbar swaps and double-click collection are disabled. Stay within 48 blocks.

The barrel moves one block forward per cycle, cuts a 3×3×1 tunnel and stores drops internally. No minecart or rails required. Default: one slice per 40 ticks, one fuel per eight slices. No forced chunk loading, Fortune/Silk Touch or XP. Players and mobs no longer stop the mining cycle. Stops on unsafe blocks, liquids, missing floor/fuel, full storage or canceled protection events. Straight level tunnels only.

Commands: `/autominer start`, `/autominer stop`, `/autominer status`, `/autominer dismantle` (paused and empty), `/autominer upgrade` (hold an old miner item to convert it). For an already placed legacy minecart, right-click to empty its contents and dismantle it while no barrel miner is nearby.

Test on a backup world with your actual protection plugins before production; synthetic protection events are not universal compatibility. No Folia support.
