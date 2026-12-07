Bens Villagers — Server Bundle
=============================
Upload BOTH .jar files in this folder to your server's mods/ directory:
  - bens-villagers-1.0.0.jar
  - fabric-api-0.160.6+26.3.jar

STEPS
1. In SFTP, go to the server root. If there is no "mods" folder, create one.
2. Upload both .jar files into mods/.
3. In the server panel, make sure the server type / mod loader is Fabric 26.3
   (if you see a dropdown like "Server Type" or "Software", pick Fabric; if the
   server already runs Fabric, skip this).
4. Restart the server.
5. Watch the console for:
     [WorldMap] BensVillagersServer.onInitialize() called
     [WorldMap] JOIN: sent N villagers, M POIs to <player>
   Those lines confirm the mod loaded and is streaming map data.

CLIENT
Install Fabric Loader 0.20.1+ for 26.3 on your PC, then put the SAME two jars
in your .minecraft/mods/ folder. Press M in-game to open the map.

NOTES
- Custom village/villager/group names persist server-side in
  worldmap_names.properties next to the world save.
- No config needed; works with default server.properties.
