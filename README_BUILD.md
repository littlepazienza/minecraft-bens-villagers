# Bens Villagers — Fabric Mod (26.3)

> **Status note (2026-12-13):** Original build/run guide, partly superseded:
> the map opens by right-clicking the Town Map block (no M keybind), packets
> are versioned (MapPayload v2 + hello handshake), sync is every 2 s only
> while the map is open. Canonical requirements: **MAP_REQUIREMENTS_v4.md**
> (consolidated section).

Press **M** for an in-game top-down world map: villagers, claimed beds, jobsites,
bells, and the bed→jobsite commute line. Works in **single-player and multiplayer**
because a **server component** reads the claim data from JVM memory and ships it
to clients over a custom packet (vanilla never sends bed/jobsite claims to clients).

---

## Architecture

```
Server (JVM memory)                     Client (in-game HUD)
─────────────────────                   ─────────────────────
VillagerEntity                          MapHudRenderer
  └─ getVillagerData()  ─── profession ─┐
  └─ getBrain()                          │   MapPayload
       ├─ HOME memory  ─── bed pos ──────┼──▶  (server→client packet)
       ├─ JOB_SITE      ─── job pos ─────┤   ClientMapData.set(payload)
       └─ MEETING_POINT ─── bell pos ────┘   ↓
                                             draws dots + commute lines
                                             on the HUD when M is pressed
```

- `MapPayload` — the packet record (villagers + POIs) with a `PacketCodec`
- `MapNetworking` — registers the payload type for S2C
- `BensVillagersServer` — on player join, gathers and sends the snapshot
- `ServerMapGatherer` — reads villager brain memories + builds the payload
- `BensVillagersMod` — client init: keybind M, packet receiver, HUD register
- `ClientMapData` — client-side cache of the last snapshot
- `MapHudRenderer` — draws the map overlay

---

## Setup

### 1. Prerequisites
- **Java 21** (Minecraft 26.3 requires it).
  ```bash
  java -version   # must show 21.x
  ```
- **Git** (for the template) — or just use an IDE's "new Fabric project" option.

### 2. Create a Fabric mod project

Easiest: use the official Fabric example mod template and copy our `src/` over it.

```bash
git clone https://github.com/FabricMC/fabric-example-mod.git bens-villagers
cd bens-villagers
```

Then **replace**:
- `src/main/java/` with the files in this folder's `src/main/java/bensvillagers/`
- `src/main/resources/fabric.mod.json` with our `fabric.mod.json`
- `build.gradle` — either keep the template's `build.gradle` and just add our
  dependencies, or use ours (you may need to adjust `minecraft`, `mappings`,
  and `fabric-loader` versions to match your exact 26.3 install).

### 3. Match your versions

In `build.gradle`, the key lines are:
```groovy
minecraft 'com.mojang:minecraft:26.3'
mappings 'net.fabricmc:yarn:26.3+build.1:v2'
modImplementation 'net.fabricmc:fabric-loader:0.169.0'
modImplementation 'net.fabricmc.fabric-api:fabric-api:0.160.6+26.3'
```
If your 26.3 install uses different exact versions, update these to match
(check https://fabricmc.net/develop for the current Yarn/Loader/API numbers).

### 4. Build

```bash
./gradlew build
```

The JAR lands in `build/libs/bens-villagers-1.0.0.jar`.

### 5. Run a dev client (recommended for testing)

The Gradle template gives you run configs:
```bash
./gradlew runClient    # launches a Fabric client logged into a dev world
./gradlew runServer    # launches a dev server (for MP testing)
```

- **Single player:** `./gradlew runClient`, make a world, press **M**.
- **Multiplayer:** run `./gradlew runServer` in one terminal, `./gradlew runClient`
  in another, connect to `localhost`.

### 6. Install into your real game (optional)

Drop `build/libs/bens-villagers-1.0.0.jar` **and** `fabric-api-0.160.6+26.3.jar`
into `.minecraft/mods/`.

---

## The iteration loop (how we get it compiling)

I wrote this Java **without a Minecraft compiler here**, so expect a round of
compile errors from API-name differences in 26.3. That's normal. To converge fast:

1. Run `./gradlew build`.
2. Copy the **full error output** and paste it back to me.
3. I fix the specific API calls (imports, method names, signatures).
4. Repeat until it builds.
5. Then `./gradlew runClient` and press **M** — paste any runtime exceptions.

Likely spots that may need a tweak for 26.3 mappings:
- `Brain.getOptionalMemory(...)` return type / method name
- `MemoryModuleType.HOME / JOB_SITE / MEETING_POINT`
- `ServerPlayNetworking.send(player, id, payload)` signature
- `PayloadTypeRegistry.playS2C().register(...)`
- `context.client().execute(...)` in the client receiver
- `ctx.drawBorder(...)` / `DrawContext` drawing helpers
- `VillagerData.getProfession().getName()` shape

None of these are architectural — they're just naming/version fixes we can bang
out in one or two compile rounds.

---

## Current feature set (v1)

- [x] M key toggles an in-game HUD map
- [x] Server gathers villager profession/level/position + claimed bed/jobsite/bell
- [x] Server → client custom packet sync on join
- [x] HUD draws villagers, beds (blue), jobsites (orange), bells (gold), commute lines
- [x] Furthest commuter highlighted red on the HUD
- [ ] Real-time periodic re-sync (villagers moving) — next
- [ ] Full unclaimed POI scan via PointOfInterestStorage — next
- [ ] Pan/zoom inside the HUD — next
- [ ] Click villager to focus + detail panel — next
