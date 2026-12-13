# AutoMiner 1.0.0
Server-side Paper 26.4 automated 3×3 tunnel mining chest minecart for vanilla clients.

Requires Java 25 and Maven. Run `mvn clean package`, or download the AutoMiner artifact from GitHub Actions. Place the jar in `plugins` and restart.

Craft with a diamond pickaxe above a furnace minecart, iron blocks on either side, and a chest below. Place on a straight rail facing the tunnel. Right-click to open storage and load coal/charcoal and rails; sneak-right-click to start or stop. Stay within 48 blocks. Commands: `/autominer give` (OP), `/autominer start`, `/autominer stop`, `/autominer status`, `/autominer dismantle` (empty and paused).

Native 27-slot storage and persistent entity data. One slice every 40 ticks, one fuel per eight slices. No forced chunk loading, no Fortune/Silk Touch or XP. Stops on unsafe blocks, liquids, missing rails or fuel, full storage or canceled protection events. Straight level tunnels only. Test on a backup world with your actual protection plugins before production; synthetic protection events are not universal compatibility. No Folia support.
