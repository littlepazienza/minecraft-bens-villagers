# Deploying the Bens Villagers mod to a server

> **Status note (2026-12-13):** Wire compatibility is enforced both ways
> (versioned envelope + hello handshake): old clients on a new server get
> no mod payloads instead of disconnects; new clients on an old server
> tolerant-decode legacy payloads. Version skew must never kick a player.
> Canonical requirements: **MAP_REQUIREMENTS_v4.md**.

The mod jar is **universal** (`environment: "*"`) — the SAME jar runs on client and server.
The server entrypoint (`BensVillagersServer`) gathers villager/bed/job/bell data and
streams it to each connected client; the client entrypoint (`BensVillagersMod`) renders
the M-key HUD.

## What the server needs
1. **Fabric Loader** for MC 26.3 (loader 0.20.1+).
2. **Fabric API** 0.160.6+26.3 (the mod depends on it — networking, events, creative tab).
3. **bens-villagers-1.0.0.jar** (this mod) in `mods/`.

The client needs the same three things (Fabric Loader + Fabric API + this mod).

## Install on a dedicated Fabric server
1. Download the Fabric server launcher for 26.3 from https://fabricmc.net/use/server/
   (or use your host's "Fabric 26.3" option).
2. Run it once to generate `eula.txt`, set `eula=true`.
3. Put in the server's `mods/` folder:
   - `fabric-api-0.160.6+26.3.jar`
   - `bens-villagers-1.0.0.jar`
4. Start the server. Look for `[WorldMap] BensVillagersServer.onInitialize() called`
   in the console — that confirms the mod loaded.
5. When a player joins you'll see `[WorldMap] JOIN: sent N villagers, M POIs to <name>`.

## Install on the client
1. Install Fabric Loader 0.20.1+ for 26.3 (https://fabricmc.net/use/installer/).
2. Put in `.minecraft/mods/`:
   - `fabric-api-0.160.6+26.3.jar`
   - `bens-villagers-1.0.0.jar`
3. Launch. Press **M** to open the map; right-click the Town Map block to open it too.

## Notes
- Custom village/villager/group names are stored server-side in
  `worldmap_names.properties` next to the world save (per-world), and shipped to clients.
- The server re-syncs map data every 20 ticks (1s) so newly-loaded villagers appear.
- No extra config needed; works with default server.properties.
- If your host only offers Vanilla, switch the server type to Fabric 26.3 first.

## Build from source
```
set JAVA_HOME=C:\Program Files\Java\jdk-25.0.5.0.3
gradlew build
# jar: build/libs/bens-villagers-1.0.0.jar
```
(Gradle 9.9.3 at safe/tools/gradle-9.9.3; the repo's wrapper jar is corrupted.)