# Minecraft World Map Mod — Requirements (from HTML legacy)

Source of truth: `minecraft_world_map.html` (fullscreen canvas village map), `village_template.html`, `build_map.py`, `scan_villagers.py`.

## Core principle

The mod is a **pausing fullscreen map overlay** (like the HTML), not a small HUD pane. Pressing M opens it; the game pauses; the mouse is visible. The map fills the screen with a canvas-like rendering of chunk terrain, POIs, links, and bell rings. A fixed left sidebar holds navigation.

## Acceptance criteria (each is testable)

### A1. Layout — fixed, cursor-independent
- Map panel/fullscreen canvas covers the entire screen (0,0 → width,height)
- Sidebar is fixed at left: x=12, y=12, width=260, max-height = screen height - 24
- Sidebar **never** moves when cursor moves or window resizes
- `[WorldMap][layout]` log: sidebarX=12 constant, panel covers full screen

### A2. Tabs + search (sidebar)
- Two tabs: "Villages" (active by default) and "Villagers"
- Search input box below tabs ("Filter…")
- Tab switch logged as `[WorldMap][mouse] switched to tab N`
- Search filters list in real time

### A3. Villages tab content
- One button per village cluster: name + "N POIs · B beds · B bells · (x, z)" meta line
- Clicking a village button snaps map center to that cluster's x,z and sets zoom
- Button gets "active" highlight when selected
- Curated villages get ★ prefix

### A4. Villagers tab content
- One card per villager: profession (L level), bed coords, jobsite coords
- Clicking a villager card **selects** that villager:
  - Camera snaps to villager position
  - Villagers NOT near the selected villager's bed or jobsite are dimmed (low alpha)
  - Villagers near the selected villager's bed/job are shown at full opacity
- Selected villager card gets "active" highlight

### A5. Map rendering
- Fullscreen background: chunk terrain (one rect per 16x16 chunk area, colored by top block)
- Grid lines every 20 blocks (when zoomed in enough)
- Bell rings: ~48-block dashed circles around bells
- Links: green (≤32 blocks), yellow dashed (33-48 blocks), drawn behind POIs
- Individual POI dots: always visible, colored by type (bed #5ab0ff, job #c8843c, bell #ffd447/gold, landmark #999)
- Cluster circles when zoomed out, with cluster name labels
- POI labels with coords when zoomed in (>1.5x)
- Player/home marker: white circle at village center
- Drag to pan on map area; scroll to zoom toward cursor (0.25–12x)

### A6. Status panel (matches HTML)
- Groups: "✔ ALL CONNECTED" (green) or "✖ N GROUPS" (red)
- Beds / Jobs / Bells counts
- Dead ends list
- Critical links (red)
- Borderline links 33-48 (yellow)

### A7. Legend
- Link ≤ 32: green #7CFC5A
- Link 33-48 (dashed): yellow #ffd447
- Bed (claimed): blue #5ab0ff
- Job site: orange #c8843c
- Bell (~48 ring): **gold #FFFFD700** — MUST be different from borderline yellow
- Landmark (no link): gray #999
- Player: white #FFFFFF
- Villager: red #FFFF2020
- Legend scrollable if it doesn't fit

### A8. Performance
- FPS ≥ 30 with map open and terrain enabled
- Terrain rendered at **chunk granularity** (one rect per 16x16 chunk), NOT per-block
- Chunk colors cached; cache refreshed every 2 seconds, pruned after 60 seconds
- `[WorldMap][perf]` log every second: fps, chunksInView, pois, villagers, terrainCache

### A9. Networking
- Server gathers villagers + brain memories (HOME/JOB_SITE/MEETING_POINT)
- Sends MapPayload on JOIN + ~1s re-sync
- Client receives payload, updates ClientMapData
- `[WorldMap]` log for all networking

### A10. Logging standard
- `[WorldMap][layout]` — panel/sidebar geometry, ~once/sec
- `[WorldMap][mouse]` — moved/clicked/scrolled/dragged events (~throttled)
- `[WorldMap][key]` — key presses
- `[WorldMap][perf]` — FPS + counts, once/sec
- `[WorldMap]` — networking, payload receipt, screen open/close, terrain errors

## Implementation notes from HTML

- Camera model: centerX/centerZ + zoom scale; worldToScreen = (world - center) * scale + screenCenter
- Zoom toward cursor on scroll; drag to pan changes centerX/centerZ
- Clusters: POIs grouped by proximity (64-block grid cells in HTML); each cluster has name, size, beds, jobs, bells, members
- Villager selection: only villagers within ~1.5 blocks of selected villager's bed/job show at full alpha; others dimmed to 0.22
