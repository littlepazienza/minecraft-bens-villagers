# Bens Villagers — UX Design System & Product Requirements

Status: living document, owner = mod team. Companion: `MAP_REQUIREMENTS_v4.md`
(functional requirements & verified state). This file governs *how the UI is
built and why*, so 100k-download quality doesn't depend on any one session's
taste. Vanilla-grounded, warm parchment/ink direction (user-approved
2026-12-13).

## 1. Design principles

1. **Minecraft first.** Component proportions follow vanilla (20px buttons,
   18px fields, 9px font, inset wells). Players should never have to learn a
   foreign UI language to use a Town Map block.
2. **One instrument, many surfaces.** Every surface (sidebar, popup, naming,
   settings) is assembled from the same widget archetypes + `UiTheme` tokens.
   No literal colors at call sites; no hand-rolled buttons.
3. **Never show a wrong village.** Identity is settled-or-Loading (existing
   requirement). Uncertainty is labeled, never guessed.
4. **Destructive actions confirm; everything else confirms itself with
   feedback.** Flash pill on create/move/delete/refusal/rename acks.
5. **Scope is sacred.** A map opened in village A shows A; neighbors are
   context (dots/labels), never editable. Enforced in `VillageScope`.
6. **Settings are the player's, stored on their device.** Display prefs in
   `config/bens-villagers/settings.properties` (`ModSettings`), hand-editable,
   tolerant load, never crash. Server policy (if ever needed) is a separate
   file and must never override accessibility settings.
7. **Every display size is a first-class citizen.** `uiScale` contract: all
   geometry scales; hit bounds are recorded from render, never hand-computed;
   popups clamp inside the map panel. New components must state their
   small-display behavior.
8. **Components behave independently or not at all.** Widgets draw through
   `MapCanvas` + `UiTheme` only, hold no game state, and are headless-tested
   (`UiWidgetsTest`, `VillageScopeTest`, `ModSettingsTest`).

## 2. User stories

- **First-time player (POI-poor):** opens a map block → sees Loading briefly →
  own village named, hint card explains pan/zoom/select/rename → clicks a
  villager → popup identifies them and their bed → done, no wiki needed.
- **Village owner (split/merge):** kills the neck villager → halves named
  uniquely ("torta ville" / "torta ville · West") → edits only the scoped
  half's groups → remerges → parent name restored, file clean.
- **Returning player:** right-clicks block → instant correct village
  (latched), settings remembered (hints off, large text on, etc.).
- **Low-vision player:** enables Large text + High contrast in Settings →
  sidebar/popup text scales 1.3×, panels go near-white with black borders —
  persists across restarts, no server permission needed.
- **Small-display laptop player:** high GUI scale → uiScale shrinks the whole
  instrument; tabs/list/legend/popup all stay on-screen and clickable
  (verified contract, §7).
- **Server admin:** installs one universal jar; players with old clients are
  never kicked (hello handshake + tolerant decoders); names persist in the
  world file. [Future: server policy file — see §8.]

## 3. UX cards (flows → design)

| Card | Flow | Design commitments |
|---|---|---|
| Open | Right-click Town Map block | Loading… until settled; never a guessed name; latch per block pos |
| Identify | Zoom out/in, hover | Village dot+name far; group names mid-zoom (toggleable); POI labels near; hover tooltip (toggleable); north arrow + scale bar |
| Select | Click villager/POI/group, G cycles | Scope-filtered picking; empty click deselects; popup clamped in panel |
| Edit safely | Rename (N/Edit), Move, Delete, Create | Naming overlay w/ counter+pre-filled name; Delete = 2-click confirm; placement mode (click-to-place, Esc cancels); every outcome flashes |
| Find | Sidebar tabs + filter | Search field focuses on click, filters live, canonical indices; tabs are widgets |
| Configure | Gear button → Settings | 5 toggles now (hints, group labels, tooltips, high contrast, large text), persisted, Esc closes |

## 4. Component inventory (`bensvillagers.ui`)

`UiWidget` interface · `UiTheme` (tokens + contrast accessors) · `UiPanel` ·
`UiSidebarPanel` · `UiButton` (incl. danger) · `UiTab` · `UiTextField` ·
`UiListRow` (short-row inline meta) · `UiIcons` (pin/bell/bed/hammer,
procedural rects). Rules: widgets take hover/state as parameters, never read
game state; new archetypes ship with a headless test in `UiWidgetsTest`.

## 5. Settings catalog (client, `ModSettings`)

`hints`, `groupLabels`, `hoverTooltips`, `highContrast`, `largeText` — all
booleans, defaults on/on/on/off/off, toggled in the Settings panel or by
editing the properties file. Planned additions: map label density, sidebar
side (left/right mirror), reduced-motion (disable flash animations),
per-tab memory.

## 6. Accessibility matrix

| Need | Mechanism | Status |
|---|---|---|
| Low vision | Large text (1.3×), High contrast theme | ✅ shipped |
| Small screens | uiScale contract + render-recorded hit bounds | ✅ shipped (contract) |
| Color-vision deficiency | Bed=blue/job=tan/bell=gold + text labels everywhere (never color-only) | ✅ by design; audit shapes next |
| Keyboard-only | Esc closes layers hierarchically; G cycles; N renames | ✅ partial (placement/filter reachable by mouse) |
| Cognitive load | Hint card, confirm-on-delete, scope=one village | ✅ shipped |

## 7. Display adaptation contract

`uiScale` derives from window size so panel+sidebar always fit; zoom (world
scale) is independent. Any new component must: (a) scale all geometry by
uiScale, (b) record hit bounds during render, (c) clamp inside its parent
rect, (d) be tested at uiScale 0.6 and 1.4 by reasoning + the existing
headless tests. Known soft spot: per-frame recorded bounds are stale for one
frame after a resize — acceptable, self-heals next frame.

## 8. Roadmap / debt (honest)

- [ ] Extract sidebar/popup renderers from MapScreen (~2,900 lines) — widgets
      and scope are out; render fusion remains. Do when a feature forces it.
- [ ] Server policy settings (map enabled, hint defaults) — needs a wire
      story; design only, not built.
- [ ] Localization: all strings hardcoded English. Needs a lang-key pass.
- [ ] Screenshot/golden tests for layout at multiple uiScales.
- [ ] Icon set is 4 glyphs; extend to states (loading spinner, check/warn).
- [ ] Settings: sidebar side, label density, reduced motion.

## 9. Definition of done for UI changes

Behavioral change + headless test where logic is pure; manual in-game check
list in the commit/requirements doc; docs updated (`MAP_REQUIREMENTS_v4.md`
addendum); jar deployed client + server bundle with matching md5.

## 10. Revamp (2026-12-14)

Composition pass on top of the toolkit: map-first hierarchy (nameplate over
terrain, territory wash + dashed boundary for the scoped village), bottom
dock popup (panel-clamped by construction), corner furniture (compass,
scale bar clear of axis labels), pulsing selection, hover crosshair +
tooltip, icon-chip status. Layout geometry of sidebar/tabs unchanged (user
liked that surface); the map plane and popup were rebuilt.

## 11. HUD overhaul (2026-12-15)

Crafting-GUI composition: centered map pane sized from the player's vanilla
GUI-scale preference; toggleable side panel with edge tab handle (recipe-book
pattern); all furniture drawn above terrain; coords/zoom/scale in one chip;
legend toggleable like other settings. Hints default OFF.

## 12. Vanilla-native chrome + GUI-pixel sizing (2026-12-15)

Panels/buttons render from Minecraft's own textures (cartography_table.png
sheet; widget/button sprite nine-slice) via MapCanvas.blitSub — same material
as every crafting-family GUI. Layout constants are GUI pixels; the player's
MC GUI Scale setting sizes the entire HUD exactly like container screens.

## 13. Headless layout harness (2026-12-15)

Alignment is verified without launching the game. Vanilla ground truth was
read from the 26.3 named jar bytecode: `AbstractContainerScreen` window =
176x166; `RecipeBookComponent` panel = 177 wide, 166 tall (clamped to window
height, `widthTooNarrow` squeeze when the viewport is too small).

Layout arithmetic lives in pure classes consumed by the renderer:
`MapLayout` (window/lens/sidebar/dock rects) and `SidebarLayout`
(brand/tabs/search/list/status/legend vertical stack). Tests:
`MapLayoutTest` (viewport sweeps at GUI scales 1-6 + extremes, invariants,
golden-rect snapshots), `SidebarLayoutTest` (density/no-overlap stress),
`UiListRowGeometryTest` (two-line stack geometry). Run: `./gradlew test`.

Bugs this harness found on its first day: 1px composite spill past the
right screen edge; lens inset lagging one frame behind uiScale; dock
close-button escaping a clamped dock; STATUS block reserved 20px but drew
42px so it never rendered; row meta-line overlapping the name line at
minimum card height. All fixed + locked by regression tests.

Rules going forward: any new chrome geometry goes through MapLayout /
SidebarLayout (never raw arithmetic in render code); text glyphs never
scale with fit (only the Large Text factor); row heights derive from
glyph math; if a golden rect moves, update it deliberately.

## 14. Show, don't tell (vanilla interaction model, 2026-12-15)

Vanilla container UIs never explain themselves: the result slot lights up
when the recipe matches, clicking a recipe fills the grid (ghost preview),
invalid states are simply dimmed, and tooltips carry names on hover.
Chrome followed vanilla first (sprites, sizing); this section makes the
*interaction* follow too. Instructions become affordances:

- **Placement/move** = a ghost disc at the cursor (`PlacementGhost`):
  accent when the spot is inside the current village, danger when refused,
  chord-clipped to the lens. Replaces the "click map to place · Esc
  cancels" hint bar and the arming flash.
- **Delete confirm** = the danger button pulses; no "Sure?" text.
- **Search clear** = creative-inventory ✕ appears only when the filter is
  non-empty; no "Esc clears" caption.
- **Selection dock** = name + facts only; eyebrow labels ("VILLAGER
  SELECTED") and "click again to clear" captions removed.
- **Armed buttons stay lit** (highlighted sprite) while their mode is on.
- **Loading card** = bell, stage squares, bar. No prose subtitle.

Still text by design (not instructions): outcome flashes ("Area created" —
feedback, not guidance), hover tooltips naming things (vanilla pattern),
the opt-in Hints setting (default OFF), settings labels. If a future
feature needs explaining in a sentence, find the affordance instead.

## 15. Slim chrome / density pass (2026-12-15)

User feedback: buttons bulky at every GUI scale, delete reused the close
glyph, dock ~half the screen, nameplate ~a quarter, list showed ~3
entries. Fixes, with the honest math: at vanilla glyph size a 166px
window yields ~57px of list after chrome, so density comes from
single-line rows + chrome reclaim, not smaller text and not extra
screens (vanilla has none either — the recipe book scrolls).

- **SlimIconButton**: 18px slot-style tiles (14px floor, hitPad +3),
  glyph ~70% fill, active = accent underline. Replaces 24x20 icon
  VanillaButtons in dock/nameplate; gear is a bare cog; sidebar toggle
  is a bare chevron tab.
- **Trash glyph** distinct from close X (delete destroys, close dismisses).
- **Dock** 288x60 -> 232x40, single text line, inline meta.
- **Nameplate** two lines -> one line (name + muted counts, slim pencil).
- **Rows**: villagers two-line 26px cards -> single-line ~15px
  (name + inline meta, ellipsized); areas 14px rows. SidebarLayout
  reclaims: 13px brand band, title-less one-line status, adaptive
  legend (3->2->1 lines, floors at 1 so entries stay reachable).
  Full-size window now shows 4+ entries (was ~3 with two-line cards).
- **Terrain smear bug**: cached terrain rects are screen-space; a
  sidebar toggle slid the lens but nothing forced a rebuild, so the
  bake smeared terrain outside the telescope. `terrainGeometryChanged`
  predicate joins the refresh decision (regression-tested).

## 16. Three-pane layout + 20% size ceiling (2026-12-16)

User feedback: GUI too small at comfortable GUI Scale 3; compass/scale/nameplate cluttered the telescope; sidebar tab content squished (~3 entries); buttons bulky.

Layout (creative-inventory style, three vertical panes):
- LEFT pane (72px design): village badge (bell + name + Edit pencil), compass ring, scale bar + cursor coords. Full screen height. Nothing overlaps the telescope.
- CENTER: vanilla 176x166 telescope window, lens inside, centered on screen. Shows terrain + overlays only.
- RIGHT pane (177px design): full-height sidebar (tabs, search, list, status, legend). List now shows all entries (was ~3 squished); tabs full height; legend yields lines to the list (adaptive, floor 1 line).
- Dock (selection popup) below the window, centered on it; flips above on short screens. Close button clamped inside the dock.

Scaling: uiScale ceiling raised 1.0 -> 1.2 (+20% over vanilla default). At GUI Scale 3 on a 1080p display (640x360 gui space) everything reads ~20% larger; on narrow screens it still fit-shrinks so nothing runs off-screen. Glyphs still don't scale with layout (Large Text factor only).

Layout arithmetic is pure MapLayout + headless-tested (MapLayoutTest: 122 tests, pane ordering/gaps, lens inset, dock containment, golden rects for 1920x1080/640x360/427x240).

## 17. Crafting-table layout (2026-12-16)

Pivot from the three-pane model back to faithful vanilla crafting-table UX:

- **Default: map centered.** The telescope window (176x166) sits center screen.
  Nothing overlaps the lens — badge/compass/scale bar are small corner chips
  inside the window frame but outside the circular glass (top-left badge,
  top-right compass, bottom-left scale bar + coords).
- **Tabs slide out right (recipe-book style).** Opening the tabs shifts the
  window left and reveals a 177-wide tab panel to its right, exactly like the
  crafting grid when the recipe book opens. The whole composite stays centered.
- **Tabs = crafting recipe-book style.** Vanilla `button.png` nine-slice
  buttons; active tab reads as "pressed on" (highlighted sprite).
- **Legend OFF this view.** The crafting recipe book has no legend; it's
  removed from the sidebar entirely. Sidebar = tabs + search + list + one-line
  status chip.
- **Search reuses the recipe-book pattern:** inset text field with a ✕ clear
  glyph that appears only when non-empty (creative-inventory pattern).
- uiScale ceiling stays 1.2 (+20% over vanilla default); fit-shrinks on narrow
  screens.

Layout arithmetic is pure MapLayout + headless-tested (MapLayoutTest: window
centering when closed, shift-left + tabs-right when open, lens inset, dock
containment below the window, golden rects for 1920x1080). 121 tests green.

## 18. Left strip tabs with real item icons (2026-12-16)

Pivot from text tabs on the right sidebar to vanilla creative-menu style:

- **Tabs on left strip** (vertical, inside the window frame's left edge), not
  text buttons on the right sidebar. Matches the creative inventory / crafting
  table pattern exactly.
- **Item icons, no text, no tooltips**: Areas = map block icon (ModBlocks.TOWN_MAP,
  the block that creates areas), Villagers = villager spawn egg icon
  (Items.VILLAGER_SPAWN_EGG). Users learn by using — no tooltip babysitting.
- Active tab reads as "pressed on" (accent top bevel), inactive = plain parchment
  slot face. Hitbox expanded +4px for easy clicking.
- Map stays center screen; right content panel (filter + list + status) unchanged.
- Canvas gained `item(ItemStack, x, y)` (GuiGraphicsExtractor.item under the hood,
  no-op in headless canvases).
- Background opacity fixed: telescope barrel `0xFF17120E` (fully opaque) ->
  `0x8017120E` (semi-transparent), so the world shows through around the lens
  like vanilla container screens.
