# Map HUD — Requirements & Root Causes (v4)

## Requirements (this round)
1. **Block texture**: the Town Map block must have a distinct TOP face (the map/parchment design) and WOODEN sides + bottom like a cartography table — not the same texture on all 6 faces.
2. **Live edit updates**: while the naming overlay is open, the entry's name must update LIVE everywhere (map dot, tab row, header) as you type — not only after ENTER.
3. **Rename button must work**: clicking "Rename" in the villager popup must open editing (currently it did nothing; N key worked).
4. **Village name not tied to one tab**: the "Village: <name>" header + Edit button must be visible on BOTH the Villages and Villagers tabs (currently only on the Villages tab).
5. **Village Edit button must work**: clicking Edit next to the village name must open editing (currently did nothing).
6. **Default village name = biome-based**: in a plains biome it must show e.g. "Plains Village", not "Village -556".
7. **Nearby villages**: multiple villages may show (user likes this); editing a NEARBY village should be possible (new requirement).
8. **Group popup**: selecting a group must show a popup with rename (currently no popup for groups).
9. **Rename button layout**: the popup Rename button must not overlap the "click again to deselect" instruction text.
10. **Logging & testing**: improve logging so these issues are diagnosable from latest.log.

## Root causes found
- **Rename button dead (rbH shadow)**: in renderSelectedVillagerPopup, `int rbW2 = 74, rbH = 12;` declared a LOCAL `rbH` that shadowed the field `rbH`; `rbH = rbH` then assigned local-to-local, leaving the field at 0 → button height 0 → hit-test `mouseY < rbY + rbH` never true → click never matched. (Village Edit used `eh`, so it was not shadowed, but was only drawn on the Villages tab.)
- **Village header only on Villages tab**: header/Edit drawn inside renderVillageTab, which only runs for the Villages tab → invisible/unclickable on the Villagers tab; vilEditVisible kept stale bounds.
- **No live update**: displayed names read from ClientMapData maps (villageNames/clusterNames) which only change on COMMIT (setVillageName/setClusterName). The in-progress nameBuffer is never consulted by the render, so nothing updates until ENTER.
- **Biome name = "Village"**: biomeDefaultName() returned "Village" (lookup failed or toString format unexpected) → villageName() fell back to "Village " + (id+1) = "Village -556". Needs logging of the raw biome key + a more robust match.
- **No group popup**: renderSelectedVillagerPopup only handles villager/POI; selectedClusterIndex (group) never shows a popup, so no rename entry point for groups.
- **Rename button overlap**: button placed at y+h-8 while the instruction line is at y+44; with h=60 the button (y+40..y+52) overlaps the text row.

## Fixes applied (see commit)
- Block model now uses `minecraft:block/cube` with per-face textures: top=town_map (map face), side/bottom=wood.
- Fixed rbH shadow; popup Rename button now hit-tests correctly.
- Moved village header + Edit to renderSidebar top (shown on both tabs); Edit click wired.
- Live update: render paths show nameBuffer for the entry being edited.
- Group popup added (select group → popup with Rename).
- Biome default name: log raw biome key; robust contains-match; fallback "Village".
- Popup Rename button moved to top-right of popup to avoid text overlap.
- Extra logging: [WorldMap][click] for button hits, [WorldMap][biome] raw key, [WorldMap][name] start/commit.

## Session 2026-12-06 — Performance fix + block polish + tests/logging

### Problem observed from latest.log
- Client map FPS 0.8–0.9 (slideshow): `[WorldMap][perf] fps=0.8`, terrain refresh `dt=42–46ms`, 3387 fill-rects replayed every frame.
- Server re-synced the full `MapPayload` to **every player every second** even with the map closed: `[WorldMap] re-sync: sent 47 villagers` + `[WorldMap][biome] village @ 86,153` spam once per second.

### Root causes
1. Server gathered + streamed the full snapshot to all players every 20 ticks regardless of map-open state.
2. `ServerMapGatherer.biomeDefaultName()` re-read world biomes on every sync (per-second log spam + repeated biome reads).
3. Client `ClientMapData.set()` ran a full O(n²) POI-link + connectivity rebuild on every payload, even when only villager positions changed.
4. No test coverage for the sync gating, client fast path, or the new `MapViewPayload` codec.

### Fixes applied
- **`MapViewPayload` (client→server, `boolean open`)**: client tells the server when the map opens/closes (M-key toggle + OpenMapPayload). Registered serverbound in `MapNetworking`; handled in `BensVillagersServer` tracking `openMapPlayers` UUIDs. Logging: `[WorldMap] map view OPEN/CLOSED for <player>` and `[WorldMap] CLIENT map view OPEN/CLOSED`.
- **Server sync gating**: re-sync interval 20→40 ticks (2s) and skipped entirely when `openMapPlayers` is empty; only streams to players with the map open.
- **Biome name cache**: `ServerMapGatherer` takes a `Map<Integer,String> biomeNameCache` (lives on server); biome default names computed once per village id via `computeIfAbsent` — kills per-second biome reads + log spam.
- **Client fast path**: `ClientMapData.set()` skips the O(n²) link/connectivity/counts rebuild when POI structure (type + rounded position, in order) is unchanged vs previous payload; only refreshes villagers, `villagerCommutes`, villager→village assignment, and names. Tracks `structureInitialized` so the first-ever payload always does a full build. Logging: `[WorldMap][client] payload fast-path`.
- **Block polish**: `TownMapBlock` now uses `SoundType.WOOD`, strength(2.0f, 3.0f), and is added to the `minecraft:mineable/axe` tag (axes mine fastest — wood efficiency). Added `data/bens-villagers/loot_table/blocks/town_map.json` so the block drops itself when broken (survives explosion). Regenerated `town_map_side.png`/`town_map_bottom.png` as oak-plank wood texture (horizontal seams + vertical grain + knots) instead of flat plain color.

### Tests added (all pass, 28 total)
- `MapPayloadCodecTest.mapViewPayloadRoundTrip` — open + closed codec round-trip.
- `ClientMapDataTest.firstPayloadFullBuild` — first payload builds poiLinks + villagerCommutes.
- `ClientMapDataTest.fastPathKeepsConnectivity` — only villagers move → connectivity kept, commutes refreshed.
- `ClientMapDataTest.structureChangedFullRebuild` — added POI → full connectivity rebuild.

### Remaining
- User must re-upload the jar to the dedicated server (godlike.host) because network payloads changed (new `MapViewPayload` type). Client auto-installed via standing rule.

## Session 2026-12-06 — FPS fix + per-display UI scaling

### Problem observed from latest.log
- Client map FPS 0.5–0.8: `[WorldMap][perf] fps=0.5`, terrain replaying **5065 fill rects every frame**, terrain refresh `dt≈94ms`, `cellSz=1` at `scale≈2.82`.
- Server side healthy: archive `logs/latest.log` shows no map errors / no TPS warnings — only unrelated "standing on air" spam. So the remaining FPS problem is client rendering, not server sync.

### Root causes
1. `cellSz = ceil(2.5 / scale)` capped at 8 but allowed `cellSz=1` at any zoom >2.5, so a high-zoom view replayed thousands of per-cell fill rects every frame (run-length batching cut cells→runs but cellSz=1 still left ~5000 runs).
2. The fixed map panel + right sidebar were drawn at a hard-coded 828px-wide design regardless of screen size. On narrow/low displays (e.g. a laptop at GUI scale 4, GUI canvas ~640px wide) the sidebar (Villages/Villagers tab panel) overflowed off the right edge and was invisible. Requirement: scale the UI per display dimensions.

### Fixes applied
- **`cellSz` floor raised further**: `cellSz = max(2, min(8, ceil(8.0 / scale)))` (was 6.0, min 1). At scale 3.72 → cellSz=3 (~4x fewer cells/runs vs cellSz=2); min 2 prevents cellSz=1 even at max zoom.
- **Bell-ring drawing**: `drawCircleOutline` now plots single-pixel points around the circle (≤48 fills per ring) instead of `drawLine` segment-by-pixel (~500+ fills per bell ring, the dominant cost). Log line `ringSegs=` now counts ring segments instead of raw fills.
- **`drawLine`**: step every 3 px instead of every 2 px (~1.5x fewer fills for link/POI lines).
- **Texture-cache approach reverted**: the `NativeImage`/`DynamicTexture`/`blitTexture` terrain-cache in `MapScreen`/`MapCanvas`/`GuiGraphicsCanvas`/`HeadlessCanvas` hit RenderPearl API mismatches (NativeImage ctor, GuiGraphicsExtractor.blit signature, DynamicTexture.delete) and was abandoned. Terrain now replays cached fill runs identically in-game and headlessly. Removed fields `terrainImage`/`terrainTexture`/`terrainTextureId`/`terrainTexW/H`/`terrainTextureDirty`, method `ensureTerrainTexture`, and the NativeImage clear/pixel loops. Logging unchanged: `[WorldMap][terrain] refresh ... rects=N ... dt=...ms reason=...`.
- **Per-display UI scaling**: `MapScreen` computes `uiScale = clamp(min(screenW/designW, screenH/designH), 0.3, 1.0)` from a design size of map panel (PAD..PAD+PANEL_W x PAD..PAD+PANEL_H) + sidebar (at panelRight+GAP, width SIDEBAR_W) and scales all panel/sidebar geometry (`uiLeft/uiTop/uiRight/uiBottom/uiCx/uiCy` and `uiSidebarX/uiSidebarRight/uiSidebarY/uiSidebarBottom/uiSidebarW`). Zoom (blocks per pixel) is independent of `uiScale`. Rendering, cursor→world math, zoom/pinch-to-cursor, drag-to-pan hit-tests, sidebar scroll hit-test, and the naming overlay all use the scaled bounds so hit-testing stays consistent on any display size. Logging: `[WorldMap][layout]` line reports screen size + sidebar bounds each ~60 frames.
- Logging: every 1s `[WorldMap][perf]` line now reports `rects` (fill replay count) so the fill-count trend is visible in latest.log.

### Tests added (all pass)
- No new unit test for cellSz (rendering is headless-integration); coverage via existing `ClientMapDataTest` + `MapPayloadCodecTest`. Logging covers the runtime metric.

### Remaining
- Server jar not yet re-uploaded to godlike.host (no local mods dir; remote SFTP). Credentials are intentionally never stored verbatim; the same jar must go on client AND server before cross-play sync works with `MapViewPayload` / `NameChangePayload`.
- The UI scale minimum (0.3) is a starting point; tune if text becomes unreadable at very small scales.

## Session 2026-12-06 — Server name sync + sidebar font scaling

### Problem observed
- Renaming a village/villager/group only changed the local client — names live server-side via `VillageStore`, but there was no client→server name packet, so other players didn't see renames.
- On small/high-scale displays the sidebar font stayed at fixed pixel size while the sidebar box shrank with `uiScale`, so only ~1 list entry fit (GF's display).

### Root causes
1. `ClientMapData.setClusterName/setVillageName/setVillagerName` only updated a local HashMap — there was no client→server name packet, and `MapPayload`/`VillageStore` carried no cluster names at all.
2. Sidebar row heights and font were fixed px; `uiScale` scaled the box but not the text/rows.

### Fixes applied
- **`NameChangePayload` (client→server)**: `kind` (1 village / 2 villager / 3 group) + target (id / uuid / cluster key) + name. Registered serverbound in `MapNetworking`.
- **Server handler** (`BensVillagersServer`): persists the name to `VillageStore`, then re-broadcasts the full `MapPayload` to every player with the map open — so the rename appears on all clients and survives restarts. Logging: `[WorldMap] NAME village/group/villager ... edited by <player>` and `[WorldMap] NAME broadcast: sent N villagers to <player>`.
- **`MapPayload`**: added `Map<String, String> clusterNames` field (server→client). `VillageStore` gained a `clusterNames` map persisted as `cluster.<key>=<name>` in `worldmap_names.properties`.
- **Client**: `ClientMapData.set()` now applies server `clusterNames` (and village/villager names) with `put` (server authoritative) so every player's renames propagate. `MapScreen` sends `NameChangePayload` on naming commit.
- **Sidebar font scaling**: `sidebarText` now shrinks text with per-frame `sidebarTextScale` (=`uiScale`), and row heights (group rows, villager cards, header, tabs, search) scale with `uiScale` so the same entry count fits on any display.

### Tests added (all pass)
- `NameChangePayload.roundTrip` helper added for a `nameChangePayloadRoundTrip` test.
- Existing `ClientMapDataTest` + `MapPayloadCodecTest` still pass (2-arg/6-arg `MapPayload` ctors kept for back-compat).

## Session 2026-12-06 — Offline profiling / test harness

### Goal
Optimize rendering algorithms further WITHOUT launching Minecraft: capture per-frame data from a live run, replay it offline, and sweep parameters (cell-size target, ring cap, batching) to minimize per-frame draw calls — the dominant FPS cost.

### What was built
- **`RenderCostModel`** (pure, no MC deps): single source of truth for `cellSize(scale,targetPx)`, `ringSegments(r)`, `dotFills(r)`, and `terrainRuns(colors,cols,rows)` (horizontal run-length batching). `MapScreen` now calls `RenderCostModel.cellSize`/`ringSegments` so the offline model matches production exactly.
- **`RenderScene`**: a captured frame (terrain colour grid + zoom/panel + bell/dot/link/text counts) with CSV save/load and `totalDrawCalls()` / `totalDrawCallsAt(targetPx)` estimators + `downsample(factor)` for cell-size sweeps.
- **`MapProfiler`**: per-frame metrics sink. `record(...)` (guarded by `-Dworldmap.capture=1`, zero cost otherwise), `dump(path)` → CSV, and `parseLog(path)` → parses existing `[WorldMap][perf]` lines into samples (calibration from real logs).
- **Tests**:
  - `RenderCostModelTest` — run-length correctness, cellSize/ring clamps, and `replayCheckerboard_sweepsTargets` which prints a zoom×targetPx table of total draw calls and reports the best targetPx.
  - `MapProfilerCalibrationTest` — `replayLatestLogIfPresent` parses the real `latest.log` (487 samples replayed) and prints fps vs rects/ringSegs/textCalls; `sceneRoundTripCsv` verifies scene save/load.

### How to use
- Run `gradlew test` — the harness prints the sweep table + calibration to the test report (`build/test-results/test/TEST-*.xml` `<system-out>`).
- To capture a live scene/metrics, launch with `-Dworldmap.capture=1`; `MapProfiler` records samples and can dump CSV.
- To optimize: edit `RenderCostModel` constants (targetPx, ring cap) or the sweep in the test, re-run, compare `total` columns.

### Result (calibration on real log)
`estCalls≈2100 → fps 1.3–2.7`; `estCalls≈1100 → fps 8–19`. Draw-call count is the FPS lever; the harness now quantifies it offline.

---

## Session 2026-12-06 — Remaining UI issues: root causes + fixes

### Q: Edit / Rename buttons not clickable
**Root cause:** The player was running a **stale jar** (built 19:53, while `MapScreen.java` was last edited 19:58). Every fix for this sat in source but was never compiled into the jar they tested against. The stale jar used `getGuiScaledWidth()` for `screenW`, so `uiScale` clamped to 1.0 even on a 286×259 window: the sidebar (x=554) and map panel were entirely off-screen where clicks can't reach them. Additionally the "Edit" header button was laid out with **unscaled** raw offsets (`ew=44, eh=12`, `f.width(vname)` unscaled), so on small displays it landed past the sidebar edge / off-screen even when uiScale shrank the sidebar.
**Fix:** (1) Rebuilt and deployed the current jar to client `mods/` and `dist/server-bundle/` (standing rule). (2) `screenW`/`screenH` now use the canvas width/height passed to `extractRenderState` with the `sidebarFitScale` clamp, so uiScale shrinks everything to fit any display. (3) The village header + Edit button now scale with `uiScale` and the Edit button is clamped to the sidebar's right edge so it's always reachable.

### Q: Cannot type characters in the naming pane
**Root cause:** MC 26.3 does NOT deliver `Screen.charTyped` for this screen (in-game: pressing 'f' produced a `KeyEvent` with keycode=102='f' but zero `CharacterEvent`). Relying on `charTyped` meant typing never appended to `nameBuffer`.
**Fix:** `keyPressed` now decodes the printable ASCII character directly from `event.keycode()` (keys 32–126), appends it to `nameBuffer` (cap 32), and returns `true` so map actions (pan/recenter/close) can't fire while typing. `charTyped` now just swallows during naming (guarding against any stray double-append).

### Q: Villager count shows more than beds
**Expected, not a bug:** `Villagers: N` counts human entities (`data.villagers.size()`); `Beds: N` counts distinct claimed bed **blocks**. Villagers without beds, or sharing, make totals differ. Labels show both metrics distinctly.

### Q: Dead-end jobsite / bed appearing
**Expected, not a bug:** POI dedup (bed/jobsite/bell by `type:x,z`, server-side in `ServerMapGatherer`) collapses multiple villagers claiming one block into one block. With distinct blocks, a bed+jobsite pair that's only near each other forms a 2-node component where each node has degree 1 → both appear in `deadEnds` (verified by `ClientMapDataTest.isolatedBedJobPairAreDeadEnds`). This is correct graph behavior; before dedup, flickering duplicate POIs masked it.

### Q: Naming / Edit accessible only via `N` keybind
**Expected:** the M keybinding was intentionally removed; the Town Map block (right-click) opens the map. `N` triggers `startNamingForSelected()` for the current selection. Once naming is open, typing now works via the `keycode()` fix above. `ClientMapDataTest` gained `isolatedBedJobPairAreDeadEnds` and `villagersCanExceedBedCount` (41 tests total, 0 failures).

## Session 2026-12-10 — Village identity stability (user-reported: names flip on load)

### Requirements confirmed
- **Village radius is COMPUTED, never persisted.** Computed villages carry
  `radius = max POI distance from centroid + 8 (min 24)` recomputed every sync
  from claimed POIs. The stored VillageRecord radius is transient matching
  geography only: it must be RECOMPUTED from the matched computed village on
  every sync (self-healing), never hand-restored and never the source of truth
  for display. (RegionRecord radius IS persisted — regions are user-edited
  geography; villages are derived. Do not confuse the two.)
- **The village shown/edited is anchored to the Town Map BLOCK the player
  right-clicked to open the map**, not to "nearest village center to player".
  Scrolling/panning/zooming must never change which village is current.
  With no block anchor (legacy paths), pin to the village selected at open and
  keep it pinned across payload rebuilds; re-pin only on explicit selection.
- **No stored VillageRecord may be created during ordinary loading/sync** —
  creation requires a computed village that matches NO existing record even
  after radius recomputation. A load that changes names must be impossible.

### Root causes
1. `MapScreen.currentVillage()` = nearest village centroid to the player,
   recomputed every frame; centroids move as villager POI claims churn across
   2s syncs, so the header silently switched villages (observed:
   Savanna Village -> Village 2 -> torta ville with no input).
2. Villages list order came from HashMap iteration (ClientMapData + server
   VillageComputer) — unstable across rebuilds; any index-based selection
   (selectedVillageId, namingTargetIndex) silently re-pointed at other villages.
3. Stored-record radius was fixed at creation and (old save bug) reset to 64 on
   reload, so real villages failed matching and phantom records were created
   on load.

### Fixes applied (2026-12-10, user-reported unload stability)
- **Radius**: `VillageStore.save()` no longer writes `village.<uuid>.radius`
  (loader ignores such lines); regions still persist radius. Gatherer
  RECOMPUTES matched record center+radius from the computed village every
  sync (heal + refresh in one edit, threshold-gated) and matching uses
  max(stored, computed) radius so load order cannot spawn phantoms.
- **Anchoring**: `OpenMapPayload` carries the clicked Town Map block pos;
  client pins the current village by stable id (`pinnedVillageId`),
  resolved via `ClientMapData.resolveCurrentVillage` (pin -> containing
  anchor -> nearest anchor). Scroll/pan/syncs never re-pin; only explicit
  selection or the pinned village vanishing (split/merge) re-pins.
  `MapScreen.currentVillage()` no longer recomputes nearest-to-player
  every frame.
- **Deterministic order**: `VillageComputer` and `ClientMapData` sort
  villages by stable id (then cx, cz). Naming commits resolve by stable
  identity captured at naming start (`namingVillageId` /
  `namingVillagerUuid`), never by list index.
- **Tests** (59 total, all pass): `VillageComputerTest` (computed radius
  formula, order determinism under permutation, unclaimed exclusion),
  `VillageStoreTest.villageRadiusIsComputedNeverPersisted` (village radius
  absent from file, region radius round-trips), `ClientMapDataTest`
  pinning tests (pin survives reorder/drift, containing beats nearest,
  vanished pin re-pins, sorted list).

### Correction (2026-12-10, second load still flipped Village 2 -> torta ville)
Pinning by centroid int id was insufficient: the int id is derived from the
centroid, which DRIFTS while chunks stream in during load (observed pins
720 -> 813 -> 844 -> 968 within 3 s; the physical village was one, its
identity key changed under us). **Village identity must be the durable
stored-record UUID end-to-end** (server matching is already UUID-based).
Client `resolveCurrentVillage` now pins by stored UUID: pin -> pinned
region -> stored record containing/nearest anchor -> computed fallback.
`storedRecordFor()` mirrors server matching (max stored/computed radius).
Pin changes log `uuid=` (not int id) so any future flip is attributable.

### Correction #2 (2026-12-10, third load still flipped)
UUID pinning alone was insufficient: `currentVillage()` RE-PINNED whenever
the resolved village's stored record changed — during load the anchor's
nearest record changes 2-3x as chunks stream (09:54:49 Savanna -> Village 2
-> torta ville), so the pin chased the drift. **The anchor resolution must
LATCH once per map session** (`anchorLatched`): first resolution pins
permanently; only explicit selection or the pinned village vanishing moves
it. Also: gatherer matching must be snapshot-based + exclusive (one record
claimed by one computed village per sync); the previous in-place refresh
let a second load fragment miss its record and spawn a phantom.

### Requirement (2026-12-10, user): never show a wrong village name
- **No wrong name, ever.** The only acceptable intermediate state while
  village identity is not yet trustworthy is an explicit **Loading** state.
- **Nothing village-related may be resolved before the Town Map block is
  clicked** (map open anchors the session; no pre-load resolution).
- Implementation: settle gate in ClientMapData — a signature of the computed
  village set (ids, POI counts, beds/jobs/bells, rounded centroids) must be
  identical across >=2 consecutive syncs AND persist >=4 s before identity
  is SETTLED. Until settled: `currentVillage()` returns null, header shows
  "Loading…" with no Edit button, village dot labels are not drawn.
  (POI dots/links/status counts are raw computation, not identity, and are
  unaffected.) Tests: neverSettlesWhileChanging, settlesAfterStableWindow.

### Requirement (2026-12-12, user): split fragments inherit parent identity
- Killing the neck villager of torta ville split it into west/east halves.
  WRONG observed: west="Savanna Village" (biome archetype), east="Village 3"
  (unrelated record) — geometry matched nearest records; neither inherited
  the parent. RIGHT: fragments are DERIVED from the parent village/region
  identity (see uniqueness correction below), never from biome defaults or
  unrelated records.
- Remerging must restore the parent name with no user action AND leave no
  trace in the props file. Mechanisms: POI lineage votes (each POI remembers
  its village); split loser = TRANSIENT fragment (never persisted); merge
  absorbs smaller record (durable record DELETED from file per
  villager-name-persistence requirement); renaming a fragment promotes it
  to durable.
- File hygiene: records created during partial-load syncs (e.g. phantom
  Savanna at load) poison later matching. New durable records only for
  villages with zero lineage; live-file cleanup requires the game closed.

---

## CONSOLIDATED REQUIREMENTS (2026-12-13) — canonical current state

This section supersedes conflicting detail above. History below is kept for
root-cause archaeology; where it disagrees with this section, THIS wins.

### Identity model
- A **computed village** = connected component of CLAIMED POIs (bed/jobsite/
  bell from villager brains) linked within 48 blocks XZ (LINK_RANGE).
  Center = POI centroid; radius = max center→POI + 8, min 24. **Radius is
  computed every sync and NEVER persisted** (regions are the exception:
  region radius IS persisted — user-edited geography).
- A **stored village record** (UUID) is durable named geography: name +
  center (radius recomputed in memory). Identity = UUID end-to-end.
  The centroid-derived int id is ONLY a legacy rename key.
- **POI lineage is village identity**: each POI remembers its record UUID
  (VillageStore.poiToVillage, in-memory). Split/merge resolution is by
  POI majority vote, never by geometry alone. Geometry (disc overlap) is
  bootstrap-only after restart.
- Server ships the authoritative `recordUuid` per computed village in the
  payload; clients must not re-derive identity geometrically.

### Uniqueness
- **Two villages can never share a name** (case-insensitive). Creates and
  renames are uniquified with " (2)", " (3)" suffixes.
- Split fragments get a UNIQUE directional variant of the parent name
  (fragment center vs parent center → compass): e.g. `torta ville` and
  `torta ville · West`. Directional UNKNOWN case → "Fragment", then uniquified.

### Split / merge
- **Split**: bigger fragment keeps the durable parent record; smaller
  fragment = TRANSIENT record (parent-derived unique name, own UUID),
  NEVER written to the props file. Both display parent-derived names.
- **Merge is irreversible absorption**: bigger village swallows smaller;
  the smaller's EVERY trace is deleted at merge time — UUID record, POI
  lineage, computed-id links, legacy int-keyed names, stale counters.
  A merged-away village can never be restored or resurrect.
- Renaming a transient fragment PROMOTES it to a durable record.
- Remerge after a transient split: parent name restored by lineage, file
  byte-identical to pre-split. This is not "restoring a deleted village" —
  the parent record was never deleted, only unclaimed while split.

### Settle gates (no wrong names, no load-time file damage)
- Client: a village NAME may be shown only when identity is SETTLED —
  computed village-set signature identical across ≥1 sync AND ≥1.5 s
  (efficiency revision; was ≥2 syncs/4 s). Until then: explicit "Loading…"
  header, no Edit button, no village dot labels. Latched identity (same
  block reopened) is trusted instantly — no Loading.
- Server: NO durable create/delete/heal-write until the village set is
  stable (≥2 syncs / ≥3 s). New villages are provisional (transient)
  until settled, then promoted. Absorption deletion also requires settled.
- **Absence NEVER deletes.** Only positive merge evidence (record's POIs
  absorbed by a bigger village, settled) may delete a record. The
  absence-based stale-GC was removed after it deleted torta ville,
  Village 3 and Village 1 during load (2026-12-13 incident).
- Anchor: the current village is pinned by stored UUID to the Town Map
  BLOCK clicked to open the map; resolution LATCHES once per session.
  Scroll/pan/syncs never re-pin. Only explicit selection, or the pinned
  village vanishing (split/merge), moves it.

### Name precedence (display)
1. User custom name (int-keyed, server-confirmed) — wins over records.
2. Stored record name via AUTHORITATIVE server UUID assignment.
3. Biome default name (server-computed, cached per village id).
4. "Village N".
Server ships only CUSTOM names in the int-keyed map (defaults travel in
the VillageRecord payload field) to stop default-name pollution of the
client-local names file.

### Rename semantics
- UI rename updates int-keyed name + matched durable record in ONE save.
- Clearing a name clears both; display falls back to biome default.
- Rename onto a taken name → uniquified suffix (never duplicated).
- Rename is pending until server ack (retry ≤8×/1.5 s); ack failure shows
  "Save FAILED", never silent pretend-success.

### Wire compatibility (resilience is a requirement)
- **Joining and playing must survive ANY mod failure; only the map may
  degrade.** No mod payload may disconnect a player, on either side.
- MapPayload wire format is versioned (magic `BMAP` + version varint;
  v2 current, v1 = legacy). Decoders auto-detect, NEVER throw, and
  ALWAYS drain the buffer completely (unread bytes = framework kick).
- ModHelloPayload handshake on join declares format version; servers
  withhold payloads from pre-handshake clients; clients tolerant-decode
  legacy/future/garbage payloads to empty snapshots.
- All seven payload codecs share this contract (try/catch + drain +
  safe defaults).

### Props file (`worldmap_names.properties`, single owner VillageStore)
- Keys: `village.<int>=` (legacy UI rename), `village.<uuid>.name|cx|cz`
  (durable village; NO radius line), `villager.<uuid>=`,
  `region.<uuid>.name|cx|cz|radius`.
- Saves: atomic (temp → .bak copy → rename), sorted deterministic output,
  names newline-sanitized. Load: per-line tolerance, incomplete records
  skipped+logged (never phantom-at-0,0), .bak fallback, failed load
  blocks saves (no partial-state clobber).
- Live-file edits only while the game is closed; the running server's
  in-memory store overwrites hand edits on next save. Deferred cleanup
  scripts (cleanup-stale-villages.py, restore-villages.py) wait for
  javaw exit, back up first, and are idempotent.

### Performance / sync
- Server gathers brain memories, streams MapPayload on join + every 2 s
  ONLY to players with the map open (MapViewPayload gating).
- Client fast path skips connectivity rebuild when POI structure is
  unchanged; full rebuild on structure change or first payload.
- Terrain: vanilla MapColor per top block, chunk granularity, cached
  draw commands; see MAP_REQUIREMENTS.md acceptance criteria (A1–A10)
  for layout/render/perf requirements, still in force where not
  superseded above.

### Testing
- 75 unit tests (see test inventory below in git history): VillageComputer
  determinism/radius, VillageStore hardening/lineage/uniqueness/stale
  counter, ClientMapData pinning/settle/precedence, MapPayload codec +
  compat (legacy/garbage/future/trailing-bytes), payload round-trips,
  terrain color, render cost model, profiler calibration.
- In-game verification owed by user (cannot be automated here):
  split naming, remerge cleanliness, rename persistence across restart,
  settle/Loading behavior, MP join resilience vs old server.

### Deployment
- Same universal jar on client + server (`.minecraft/mods/` and
  `dist/server-bundle/` kept byte-identical, md5-verified per deploy).
- Godlike dedicated server upload is credential-gated (never stored);
  bundle jar is staged ready. Until uploaded, MP map data there is
  legacy-degraded but connections are safe.
- Commit every change (repo: safe/fabric_mod, branch master).

### ADDENDUM (2026-12-13, evening) — village scope + split test passed

- **Split naming VERIFIED in-game** (user test): neck-kill split yields parent
  name + directional transient fragment; remerge restores parent. Two bugs
  found by that test round and fixed: order-dependent fragment resolution
  (loser processed first stole the durable parent) and load-time record steal
  (healed "Village 3" into "torta ville (2)"). Props repair applied via
  deferred watcher; Village 3 record restored.
- **VILLAGE SCOPE requirement (new, implemented, awaiting human test):** a map
  opened from a Town Map block shows ONLY that village's contents. Nearby
  villages remain visible as dots + name labels (context), but their POIs,
  links, bell rings, villager dots, and groups (regions) are invisible and
  uneditable at EVERY zoom. A region belongs to a village when a majority of
  its member POIs are that village's POIs. Group create/move are refused
  outside the current village's disc. Selections/naming/move-arms are cleared
  when the scope village changes. Panning/scrolling never changes scope.
- **Props hand-edit scope (user directive 2026-12-13):** hand repairs are
  limited to the TEST world's `worldmap_names.properties` only — never any
  other world's file. Repairs run only after the game closes (deferred
  watcher + timestamped backup); `audit-namesdb.py` is the read-only checker.
  Test-world file audited clean 2026-12-13: 3 complete village records, no
  phantom/split residue, no persisted village radii, 7 regions intact.
- **No group labels on the map (user, 2026-12-13):** "showing the group names
  for torta ville west is kinda ugly" — at village zoom just a central dot +
  village name. Removed the mid-zoom group-label block entirely; no group
  names are drawn on the map at any zoom. Groups remain listed/editable in
  the Areas tab sidebar only.
- **Scope-cache bug (found by user question, fixed 2026-12-13):** `rebuildRegions`
  cache hash ignored scope changes, so the Areas list went stale on
  split/merge/pin. Scope village id is now folded into the hash. Intended
  behavior: split halves list their own groups immediately; merge dynamically
  restores the full group list without reload.
- **1.0.0 UX direction (user, 2026-12-13):** professionalize the map UI —
  central theme, reusable widget archetypes (button/text box/panel/list row)
  behind interfaces, icons, logo, consistent typography; OOP/SOLID
  decomposition of the MapScreen monolith. Phased: toolkit+theme first
  (behavior-identical), then restyle, then decomposition.
- **1.0.0 UI phase 1 (2026-12-13):** new `bensvillagers.ui` package —
  `UiTheme` (warm parchment/ink tokens, vanilla-grounded metrics),
  `UiWidget` interface, `UiPanel`/`UiButton`/`UiTextField`/`UiListRow`
  archetypes drawn via `MapCanvas` (headless-tested, `UiWidgetsTest`, 84
  tests total). Selection popup + naming overlay rewired onto archetypes
  with identical hit geometry; sidebar still legacy-styled (phase 2:
  sidebar/tabs/list rows + icons + logo mark).
- **UX interaction batch (2026-12-14, user: "more thought into UX than colors"):**
  1. Sidebar search was dead UI (displayed, never typed/filtered) — now a
     focused text field (click, type, Esc clears, Enter unfocuses) filtering
     villagers (name/profession) and groups (name); list/selection indices
     stay canonical so popup/picking can't drift.
  2. Group Delete got a 3s two-click confirm ("Sure? Delete") — previously one
     misclick deleted permanently and silently.
  3. Create/move/delete now flash feedback ("Group deleted", "Area N created…");
     out-of-scope placement/move refusals explain themselves instead of
     failing silently in the log.
  4. "+ New area" is now placement mode: click where it goes (Esc cancels),
     instead of silently spawning at the current pan center.
  5. First-run hint card (pan/zoom/select/rename keys), auto-hides on first
     selection, H toggles.
  6. Status counts scoped to "This village —" (were world-wide totals).
- **1.0.0 UI phase 2 (2026-12-14):** sidebar fully on the toolkit — parchment
  `UiSidebarPanel` with brand band (procedural bell glyph via `UiIcons` +
  wordmark), `UiTab` switcher, Edit/"+ New area" as `UiButton`, group rows
  and villager cards as scale-aware `UiListRow`, status/legend in theme ink.
  Geometry, hit indices, and behavior unchanged. 88 tests.
- **1.0.0 UI phase 3a (2026-12-14):** village-scope logic extracted from
  MapScreen into pure-logic `VillageScope` (POI membership, strict-majority
  region rule, admitted-region tracking), unit-tested headlessly
  (`VillageScopeTest`). MapScreen delegates; behavior unchanged. Further
  extraction (sidebar/popup renderers) deferred — risk/benefit drops once
  widgets+theme+scope are out of the monolith.
- **Crash fix (2026-12-14, user-reported):** opening a map block crashed with
  `UnsupportedOperationException` at `VillageScope.clearRegions` — the
  Phase-3a extraction put admitted-region tracking on the immutable
  `VillageScope.EMPTY` singleton (`Set.of()`), and `rebuildRegions` cleared
  it during Loading. Fixed by moving the admitted set back to a screen-owned
  mutable HashSet; VillageScope keeps only membership logic. Lesson: immutable
  singletons must expose no mutators.
- **Fix round (2026-12-14, user-reported):** (1) `UiListRow` short-row overlap —
  14px group rows stacked meta onto the name; short rows now inline the
  secondary text right of the primary. (2) Search click used a hand-computed
  Y band that missed the box after header/tab offsets — render now records
  exact bounds (`searchBoxX/Y/W/H`) and clicks use them; filter verified
  end-to-end (focus→type→lists narrow, canonical indices). (3) Selection
  popup was screen-centered and could slide under the sidebar/legend on
  narrow displays — now clamped inside the map panel (`uiLeft..uiRight`)
  at every uiScale. (4) Group labels restored at MID zoom only (in-scope
  regions, name-only); far zoom keeps clean village dot + name.
  (5) Map-plane UX: north arrow + scale bar furniture, hover tooltip for
  in-scope POIs, click-empty deselects.
- **1.0.0 foundation (2026-12-14, user direction):** `UX_DESIGN.md` is now the
  UX/design-system source of truth (principles, user stories, UX cards,
  accessibility matrix, display contract, honest debt list). Shipped with it:
  `ModSettings` (persisted client settings: hints/groupLabels/hoverTooltips/
  highContrast/largeText, tolerant load, auto-save) + in-game Settings panel
  (gear button in brand band; UiTheme contrast accessors; large-text scale
  factor wired into sidebar text). 95 tests.
- **UI revamp (2026-12-14, user: "perfect UI", mundane before):** composition
  change, not repaint — (a) village NAMEPLATE floats over the map top-left
  (bell glyph, name, villagers/counts subtitle; sidebar header unchanged);
  (b) scoped village TERRITORY wash + dashed boundary baked into overlay;
  (c) selection popup is now a bottom DOCK centered in the map panel with
  inline Rename·Move·Delete row and ✕ in the top-right corner — structurally
  incapable of sliding under sidebar/legend at any uiScale; (d) compass ring
  + scale bar relocated to corners clear of axis labels (scale bar was
  overlapping Z labels); (e) pulsing selection ring; (f) hover crosshair;
  (g) status counts as bed/hammer/bell icon chips; (h) search magnifier
  glyph. Bug fixes: filter Esc = clear+unfocus in ONE press (WASD restored
  immediately); hints card lifted clear of the scale bar.
- **Village card consolidation (2026-12-14):** the map nameplate IS the
  village card now — bell glyph, name/Loading, villagers+POI subtitle, and
  the Edit button (same veX/veY hit fields, same naming flow). Sidebar's
  duplicate village header removed. Telescope barrel: near-black surround,
  brass bezel rings + screws + glass highlight around the lens. Dock text
  de-conflicted from buttons (short hints, tighter lines); scale bar lifts
  above the dock while a selection is open. Icons are procedural rect-drawn
  glyphs in vanilla style — NOT Minecraft assets (documented honestly).
- **Telescope integrity (2026-12-15, user):** the lens is now honest —
  (1) terrain chord-clipped per row so glass is 100% terrain edge-to-edge
  (old center-test left rim slivers); (2) MIN_ZOOM 0.25→0.5 so the lens
  diameter is always coverable by rendered cells (lower zooms ran out);
  (3) ALL map elements lens-gated via `insideLens` (links need both ends,
  bell rings must fit whole, dots/labels/dashes/selection rings clipped) —
  nothing renders outside the glass; (4) map pane gets the parchment
  frame + corner rivets matching the sidebar panel, top/bottom aligned by
  shared uiTop/uiBottom. 96 tests (lens geometry unit-tested).
- **Telescope fill fixes (2026-12-15, user: both missed):** (1) Bezel was
  DOTTED — `drawCircleOutline` caps at 48 plotted points (perf guard for bell
  rings), so r≈200 "rings" were sparse dots. Bezel is now baked annulus
  scanlines (`drawAnnulus`) in the overlay texture: solid brass at any
  radius, zero per-frame cost. Per-frame dotted bezel removed. (2) Terrain
  was placeholder-gray across most of the glass — the village-bounds gate
  skipped reads beyond village radius+64 without touching the world. Gate
  removed: client reads never generate chunks; unloaded cells keep the dark
  placeholder, loaded terrain renders everywhere in the lens.
- **Perf + navigation (2026-12-15, fan noise reported):** root causes —
  (1) 2s safety tick forced full terrain rebuilds forever while idle;
  (2) territory wash went through per-pixel blendRect (~1M px/bake);
  (3) ungated reads at min zoom. Fixes: rebuilds only on change (60s cache
  eviction kept, decoupled); territory tint composited opaquely in the
  terrain pass (integer mix); view center CLAMPED to NAV_RADIUS=320 blocks
  of the map-block anchor so the lens never shows unrendered terrain while
  navigating (re-anchors when a different block opens). Barrel widened to a
  wooden telescope body: shadow falloff + walnut bands + grain ticks +
  brass inlay, all baked.
- **Measured terrain coverage (2026-12-15, user: gray areas persist in SP+MP):**
  Honest answer recorded: nothing pre-loads terrain around the map; client
  reads only see already-loaded chunks (~view-distance around the player).
  Fixed by MEASUREMENT: on open, probe loaded extent in 8 directions from
  the anchor; dynMinZoom = lensRpx/loadedRadius (zoom can never outrun real
  data) and nav cap = 45% of loaded radius. Fixed 0.5/320 constants replaced.
  Unloaded cells now render as dark "uncharted" checker, never flat gray void.
- **MP terrain "click 3x" bug (2026-12-15, user):** root causes —
  (1) null (unloaded) cells were CACHED as placeholder, pinning gray cells
  until eviction; a fresh MapScreen per click created a fresh cache, which
  masqueraded as the fix. Placeholders are now never cached.
  (2) Loaded-radius probe ran once at open (MP chunks still streaming) and
  locked tight zoom/pan limits. Now re-probes every 2s while radius < 400,
  relaxing limits live and dirtying terrain on growth.
  (3) No loading affordance: added "Loading terrain… NN%" chip driven by
  measured lens coverage (real/lens cells from the last rebuild).
  Server side unchanged (immediate snapshot on MapView open already existed).
- **Nav cap zoom bug (2026-12-15, user):** fixed-block pan radius froze
  high-zoom viewing near the anchor (at 12x you could see LESS village than
  at 0.5x).invariant restated in screen space: lens disc must stay within
  measured loaded terrain => center may stray
  `loadedRadius - lensRPx/zoom` blocks from anchor. At min zoom that is ~0
  (lens fills the data); at 12x it frees nearly the whole loaded disc.
- **Unified loading experience (2026-12-15, user):** opening the map had three
  unrelated stalls with two ad-hoc indicators (nameplate "Loading…" + bottom
  terrain chip). Now ONE centered parchment loading card over a dimmed map:
  bobbing bell mark, animated ellipsis, staged checklist (village data /
  terrain % / identity confirmation with drawn status squares), and a
  MONOTONIC progress bar (weighted 15/45/40, never retreats when the settle
  signature resets). Bottom chip removed. `ClientMapData.settleProgress()`
  exposes the settle window fraction; nameplate still never shows a guessed
  name. 97 tests.
- **Village-centric view (2026-12-15, user):** anchor split by role — the map
  BLOCK still owns identity (which village), but the VIEW centers on the
  scoped village's computed centroid on the first settled frame, and the nav
  anchor + loaded-terrain probe re-base there. Pan cap remains
  screen-space (loadedRadius - lensBlocks(zoom)) around the village center.
  One-shot per open; user panning/selection recentering respected after.
- **Deploy race (2026-12-15, user-reported SP load failure):** overwriting
  `mods/bens-villagers-1.0.0.jar` with `cp` WHILE the game runs truncates the
  file mid-flight; the running JVM's lazy data-pack reads then fail with
  `ZipException: invalid LOC header` and registry loading aborts the world
  load. The file is intact once the copy completes (md5 + zip test verified).
  RULE: deploy via temp-file + atomic rename only, and prefer deploying when
  javaw is not running; verify md5 AND zip integrity before declaring done.
- **HUD overhaul (2026-12-15, user):** crafting-GUI composition — map pane
  CENTERED on screen, sized by vanilla GUI-scale factor (hudScale =
  physical/gui ratio ÷1.333, fit-clamped), sidebar = toggleable right panel
  (recipe-book style) with chunky chevron tab handle on the pane edge; when
  closed the pane re-centers and sidebar clicks are consumed (no stale
  buttons). Furniture (nameplate/scale/coords) now drawn LAST over terrain
  (was under the baked blit — invisible). Fixed bottom pane deleted:
  cursor coords + zoom merged into the scale-bar chip. Legend toggle chip
  (persisted `legend` setting, same pattern as Settings). Gear glyph
  redrawn as cog (hub+teeth+hole). Hints default OFF (persisted setting;
  H toggles). 97 tests.
- **Vanilla GUI overhaul (2026-12-15, user: follow crafting/cartography
  suite):** chrome now uses MINECRAFT'S OWN assets — `VanillaPanel` nine-slice
  tiles `textures/gui/container/cartography_table.png`; `VanillaButton`
  nine-slices the real `widget/button` sprite (200x20, border 3; hover =
  button_highlighted; danger stays red-filled as no red sprite exists).
  `MapCanvas.blitSub` added (adapter verified against the working blit).
  **GUI-scale rebase:** design constants re-based to GUI px (pane 390x300,
  sidebar 195) so MC's GUI Scale setting sizes the whole HUD like every
  container screen (previous hudScale derivation canceled itself: GUI
  scale moved only text — user-verified). uiScale is now fit-only <=1;
  sidebar bottom shares the pane bottom row. 99 tests.
- **Anvil-model window (2026-12-15, user):** previous GUI-px rebase still
  oversized (390x300 pane vs crafting's 176x166) and went funky at GUI
  scale 5-6 (600px composite vs ~480px gui-scaled screen). Now: ONE fixed
  176x166 GUI-px vanilla window centered (anvil/crafting dimensions), lens
  inset 7px inside as content; parchment interactive chrome (sidebar 176x300
  top-aligned toggleable panel, nameplate, dock, chips) OUTSIDE the window.
  uiScale fit-only <=1 in GUI px — at GUI scale 6 the window simply renders
  physically larger like every container screen. 99 tests.
- **GUI-scale-3 squish (2026-12-15, user):** (1) sidebarFontScale was 0.85 —
  all sidebar/popup text permanently shrunk vs vanilla; now 1.0 (largeText
  setting scales above). (2) Dock was capped to the 176px window width,
  physically too narrow for 3 vanilla buttons + text; dock now spans
  window+sidebar (288 GUI px preferred), always relative. (3) Every popup
  text offset was a raw pixel constant; all lines now uiScale-scaled with
  scaled glyphs. Deferred deploy watcher verified live (21:15:29 swap).
- **Panel height = window height (2026-12-15, user):** sidebar was 300 GUI px
  vs 166px window — recipe-book panels never exceed their window. Sidebar now
  SIDEBAR_H=PANEL_H (166), top-aligned; overflow handled vanilla-style:
  status condensed to one header line + chips, legend capped at 4 visible
  lines (existing scroll), list keeps its scroll. Tabs/list/chips scale with
  uiScale like everything else (all-relative system).
