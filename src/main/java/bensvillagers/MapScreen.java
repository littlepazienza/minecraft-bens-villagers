package bensvillagers;

import bensvillagers.ui.SlimIconButton;
import bensvillagers.ui.VanillaButton;
import bensvillagers.ui.VanillaPanel;
import bensvillagers.ui.UiIcons;
import bensvillagers.ui.UiListRow;
import bensvillagers.ui.UiTab;
import bensvillagers.ui.UiTextField;
import bensvillagers.ui.UiTheme;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToDoubleFunction;
import java.util.UUID;

/**
 * Pausing map overlay mirroring the HTML village map (bens-villagers.html).
 *
 * Opens when the player right-clicks the Town Map block (M keybinding removed);
 * the world keeps running (non-pausing, crafting-style) and the mouse is visible.
 * The map fills the screen; a fixed left sidebar holds Areas/Villagers tabs
 * with a search filter. Layout is fully deterministic — nothing moves with the
 * cursor or window size.
 *
 * Rendering is O(n): terrain is one rect per 16x16 chunk (cached), POIs/links
 * are pre-computed in {@link ClientMapData}.
 */
public class MapScreen extends Screen {

    // ---- Fixed geometry (pixels) ----
    private static final int PAD = 10; // GUI px (0.75x of old design units)
    // Window/sidebar geometry lives in MapLayout (pure + headless-testable);
    // vanilla 26.3: AbstractContainerScreen 176x166, RecipeBookComponent 177x166.
    private static final int PANEL_W = MapLayout.PANEL_W;
    private static final int PANEL_H = MapLayout.PANEL_H;
    private static final int GAP = MapLayout.GAP;
    private static final int SIDEBAR_X = 12;
    private static final int SIDEBAR_Y = 9; // GUI px
    private static final int SIDEBAR_W = MapLayout.SIDEBAR_W; // 177, vanilla recipe-book width
    private static final int SIDEBAR_H = MapLayout.SIDEBAR_H; // panel never taller than its window
    private static final int SIDEBAR_GAP = 10; // gap between sidebar and map content edge

    // ---- Map detail LOD thresholds (non-linear spread so details don't turn on while
    // still squished). RegionView groupings stay until 4.9x; individual POI labels appear
    // at 4.9x; x,z coords only once zoomed well in at 6.0. Villagers follow the same. ----
    // ZOOM_CLUSTERS retired 2026-12-13: no group labels on the map at any zoom.
    private static final double ZOOM_LABELS = 4.9;
    private static final double ZOOM_COORDS = 6.0;
    // Village aggregation: at/below this zoom, individual POIs/regionsView give way to one
    // dot per village; at/below the super zoom, nearby villages merge into one dot.
    private static final double VILLAGE_AGG_ZOOM = 1.0;
    private static final double VILLAGE_SUPER_ZOOM = 0.45;

    // ---- Sidebar tabs ----
    private static final int TAB_AREAS = 0;
    private static final int TAB_VILLAGERS = 1;

    // View state (camera model: matches HTML)
    private double centerX = 0, centerZ = 0;
    /** Lowest zoom: at this scale the lens diameter (2*lensR px) spans at most
     *  ~380 blocks — every pixel inside the glass has terrain (user requirement
     *  2026-12-15: telescope always 100% terrain-filled; lower zooms ran out
     *  of rendered cells near the rim). */
    private static final double MIN_ZOOM = 0.5;
    private double zoom = 1.4; // HTML default zoom
    private boolean initialized = false;
    private int selectedPoiIndex = -1;
    private int selectedVillagerIndex = -1; // -1 = none
    private int selectedRegionIndex = -1; // selected group row in the Villages tab
    // ---- Village scope (2026-12-13 requirement) ----
    // The map is opened from a Town Map block in ONE village. Nearby villages
    // stay VISIBLE as dots/labels (context), but their POIs, villagers and
    // groups (regions) are invisible and uneditable at every zoom: only the
    // current (pinned/anchored) village's contents can be seen or edited.
    // A region belongs to a village when a majority of its member POIs are
    // that village's POIs. Logic lives in VillageScope (Phase 3 extraction).
    private VillageScope scope = VillageScope.EMPTY;
    /** Cached scoped Village object for the terrain tint (refreshed with scope). */
    private ClientMapData.Village scopeVillageCached = null;
    /** Region ids admitted by the last rebuildRegions pass (move-guard check). */
    private final java.util.Set<java.util.UUID> scopeRegionIds = new java.util.HashSet<>();
    private long lastGTime = 0; // debounce G so key-repeat can't spam terrain rebuilds

    // ---- In-game naming input ----
    // N key names the selected village (preferred) or villager. Names persist to
    // config/bens-villagers/names.properties via ClientMapData.
    private boolean namingMode = false;
    private int namingTargetKind = 0; // 0 none, 1 village, 2 villager, 3 region/group
    private int namingTargetIndex = -1;
    // Stable identities captured at naming start. List indices are NOT stable
    // across payload rebuilds (villages/villagers lists are rebuilt every sync),
    // so commits and live-update checks must resolve by these, never by index.
    private int namingVillageId = Integer.MIN_VALUE;
    private java.util.UUID namingVillagerUuid = null;
    private java.util.UUID namingRegionId = null; // region id when kind==3
    // Region move (recenter) mode: set by the group popup "Move" button; the next
    // left-click on the map recenters that region to the clicked world position.
    private java.util.UUID editingRegionId = null;
    private long editRegionHintUntil = 0;
    private String nameBuffer = "";
    // Select-all-on-open (Windows F2 style): the first typed char replaces the pre-filled name;
    // set true when naming opens, cleared on the first keystroke / backspace / navigation.
    private boolean nameSelectAll = false;
    // Brief one-line flash feedback shown over the map after a rename commit / cancel.
    private String flashMsg = "";
    private long flashUntil = 0;
    private int poiTab = TAB_AREAS;
    private String searchFilter = "";
    // UX batch 2026-12-14: search focus, delete confirm, placement mode, hints.
    private boolean searchFocused = false;
    // Exact search-box bounds recorded during render (click focus uses these —
    // a hand-computed Y band missed the box after header/tab offsets stacked up).
    private int searchBoxX = -1, searchBoxY = -1, searchBoxW = 0, searchBoxH = 0;
    private int searchClearX = -1, searchClearY = -1, searchClearW = 0, searchClearH = 0;
    /** Sidebar visibility (crafting-guide style toggle, HUD overhaul 2026-12-15). */
    private boolean sidebarOpen = ModSettings.get().sidebarOpen();
    /** Vanilla window frame rect (anvil-model layout), set during layout. */
    private int winX = 0, winY = 0, winWpx = 0, winHpx = 0;
    private MapLayout.Computed layout; // this frame's pure layout (MapLayout.compute)
    private final List<PoiButton> sidebarToggleButtons = new ArrayList<>();
    private int legendBtnX = -1, legendBtnY = -1, legendBtnW = 0, legendBtnH = 0;
    private long deleteArmUntil = 0;
    private java.util.UUID deleteArmId = null;
    private boolean placingNewArea = false;
    private boolean hintsDismissed = false;
    // Settings panel (1.0.0 foundation): gear button + modal toggles.
    private boolean settingsOpen = false;
    private int settingsBtnX = -1, settingsBtnY = -1, settingsBtnW = 0, settingsBtnH = 0;
    private final List<PoiButton> settingsRowButtons = new ArrayList<>();
    private static final String[] SETTING_KEYS = {"hints", "groupLabels", "hoverTooltips", "highContrast", "largeText", "legend"};
    private static final String[] SETTING_LABELS = {
            "Hints card", "Group labels on map", "Hover tooltips", "High contrast", "Large text", "Legend"};

    // Sidebar bounds for the current frame (computed in extractRenderState, read by input handlers).
    // The sidebar sits to the right of the fixed panel at panelRight + GAP.
    private int sidebarX;

    // GUI-scaled screen dimensions for this frame — used to pin fixed UI (bottom pane,
    // sidebar bottom clamp) to the visible canvas, not raw window pixels.
    private int screenW, screenH;

    // ---- Display-scaled UI geometry ----
    // The fixed map panel + right sidebar have a design size (≈828x428 px). On
    // smaller displays (e.g. a laptop with a high GUI scale) that design exceeds
    // the visible canvas, which pushed the sidebar (the Villages/Villagers tab
    // panel) off-screen. uiScale shrinks/grows the on-screen geometry so the
    // panel + sidebar always fit the display. Zoom (blocks per pixel) is
    // unaffected by uiScale.
    private float uiScale = 1f;
    // Fixed map panel bounds (scaled).
    private int uiLeft, uiTop, uiRight, uiBottom;
    private int uiCx, uiCy;          // panel center (for cursor->world math)
    // Sidebar bounds (scaled).
    private int uiSidebarX, uiSidebarRight, uiSidebarY, uiSidebarBottom;
    private int uiSidebarW;         // = uiSidebarRight - uiSidebarX

    // Drag state
    private boolean dragging = false;
    private boolean mouseDown = false; // left button currently held (set on press, cleared on release)
    private int lastMouseX = 0, lastMouseY = 0;
    private int dragStartX = 0, dragStartY = 0;
    private boolean dragMoved = false;

    // Mouse hover position (screen px) — used for the fixed bottom coords readout (world pos under cursor).
    private int hoverMouseX = 0, hoverMouseY = 0;

    // Sidebar button layouts (recomputed each render)
    private final List<PoiButton> tabButtons = new ArrayList<>();
    private final List<PoiButton> listButtons = new ArrayList<>();
    private int hoveredButton = -1;

    // "Rename" button in the selection popup — bounds recomputed each frame.
    private boolean renameBtnVisible = false;
    private int rbX, rbY, rbW, rbH;
    // What the popup rename button targets (1 village / 2 villager / 3 group).
    private int renameBtnKind = 0;
    private int renameBtnIndex = -1;
    // Popup close (×) button bounds — clears the current selection.
    private int cbX, cbY, cbW, cbH;
    // "Move" button in the region popup — recenter target stored in editingRegionId.
    private int mbX, mbY, mbW, mbH;
    // "Delete" button in the region popup — removes the region (group/area) entirely.
    private int dbX, dbY, dbW, dbH;

    // "Edit" button next to the village name header in the Villages tab.
    private boolean vilEditVisible = false;
    private int veX, veY, veW, veH;
    private int veVillageIdx = -1;

    // Legend scroll offset (entries)
    private int legendScroll = 0;
    // List scroll offset (index) for the village / villager lists — lets you scroll past the visible window.
    private int listStartIndex = 0;

    // Exact vertical bounds of the rendered list / legend for this frame — mouseScrolled uses
    // these (not recomputed guesses) so the wheel scrolls exactly what is on screen.
    private int lastListStartY = 0, lastListBottomY = 0, lastLegendTopY = 0, lastLegendMaxScroll = 0;
    private int lastListMaxStart = 0;

    // Terrain cache: packed (chunkX << 32) | (chunkZ & 0xFFFFFFFF) -> int color
    private final Map<Long, Integer> terrainCache = new HashMap<>();
    private long lastTerrainRefreshTime = 0;
    private double lastRenderCenterX = 0, lastRenderCenterZ = 0;
    // Last terrain bake geometry {mapL,mapT,mapR,mapB,uiCx,uiCy}: the cached
    // terrain rects are SCREEN-space, so any geometry change (sidebar toggle
    // slides the window!) must force a rebuild — otherwise the texture bake
    // subtracts the new map origin from old rects and terrain smears outside
    // the lens (user screenshot 2026-12-15).
    private final int[] lastTerrainGeom = {Integer.MIN_VALUE, 0, 0, 0, 0, 0};

    /** True (and updates {@code last}) when bake geometry changed since last bake. */
    static boolean terrainGeometryChanged(int[] last, int mapLeft, int mapTop,
                                          int mapRight, int mapBottom, int uiCx, int uiCy) {
        boolean changed = last[0] != mapLeft || last[1] != mapTop || last[2] != mapRight
                || last[3] != mapBottom || last[4] != uiCx || last[5] != uiCy;
        if (changed) {
            last[0] = mapLeft; last[1] = mapTop; last[2] = mapRight;
            last[3] = mapBottom; last[4] = uiCx; last[5] = uiCy;
        }
        return changed;
    }
    private double lastTerrainScale = -1;
    private int lastTerrainCellSz = -1;

    // Cached terrain fill commands: [sx0, sz0, sx1, sz1, color] per run.
    // Rebuilt only when terrain changes (center/zoom/cellSz), not every frame —
    // replaying these is pure canvas.fill with no world reads or hashmap lookups.
    private final List<int[]> terrainDrawCache = new ArrayList<>();

    // Terrain texture cache: terrain is drawn ONCE into a NativeImage (per rebuild)
    // and blitted as a SINGLE textured quad every frame — replacing hundreds/thousands
    // of per-cell fill() calls with one draw call. This is the real FPS fix: fine
    // detail preserved, per-frame cost O(1). Null until first rebuild (headless has
    // no texture, falls back to fill replay).
    private com.mojang.blaze3d.platform.NativeImage terrainImage;
    private net.minecraft.client.renderer.texture.DynamicTexture terrainTexture;
    private net.minecraft.resources.Identifier terrainTextureId;
    private int terrainTexW, terrainTexH;

    // Map-overlay geometry baked INTO the terrain texture at rebuild time so each
    // steady-state frame draws ONE blit instead of hundreds of per-frame fill()
    // calls (bell rings up to 240 segment fills, POI/village dots, links). Filled
    // with alpha blending so rings/dots composite over terrain exactly like the
    // old per-frame canvas.draw path.
    private final List<int[]> terrainOverlayCache = new ArrayList<>();
    // True when the last successful bake put fresh overlay geometry into the
    // terrain texture; then steady-state frames draw labels only.
    private boolean overlayBaked;
    // Values baked into the last texture; any change forces a rebake (selection
    // highlights move, village/POI data updates via network).
    private int bakedSelV = Integer.MIN_VALUE, bakedSelP = Integer.MIN_VALUE, bakedSelC = Integer.MIN_VALUE;
    private ClientMapData bakedData;
    // Records overlay fills (map-relative) so drawMapOverlays() can emit into
    // terrainOverlayCache at rebuild time instead of the live canvas.
    private final OverlayRecorder overlayRecorder = new OverlayRecorder();

    // Screen-space rects already occupied by a label this frame — used to prevent
    // labels from overlapping each other (village/cluster names stay readable).
    private final List<int[]> labelRects = new ArrayList<>();
    private boolean terrainDrawDirty = true;

    // Per-frame draw-call instrumentation — logged once per second in the [WorldMap][perf]
    // line so we can see what's costing FPS (rings, bordered text, etc.).
    private int ringSegmentsThisFrame = 0;
    private int textCallsThisFrame = 0;

    // Performance monitoring
    private long lastPerfLogTime = 0;
    private int framesSincePerfLog = 0;
    private int frameCount = 0;
    private int chunksRenderedThisFrame = 0;
    private double lastTerrainMs = 0;
    // Frame-by-frame layout logging (every 10 frames while map is open)
    private int lastLayoutLogFrame = -10;

    // Pre-computed region views (server-owned regions + member POIs, rebuilt when
    // the payload's regionRecords change). Regions are the durable replacement for
    // the old client-recomputed regionsView: keyed by UUID, centered + radiused by the
    // server, never drifting on every payload.
    private List<RegionView> regionsView = new ArrayList<>();
    private long regionsViewDataHash = 0;

    public MapScreen() {
        super(Component.literal("Bens Villagers"));
    }

    @Override
    public boolean isPauseScreen() {
        // Crafting-style: world keeps running while the map is open (players move,
        // chat stays live, nothing pauses). Opened by right-clicking the Town Map
        // block; M keybinding removed.
        return false;
    }

    @Override
    public void onClose() {
        BensVillagersMod.mapOpen = false;
        // Free native terrain texture memory.
        if (terrainImage != null) {
            try { terrainImage.close(); } catch (Throwable t) {}
            terrainImage = null;
        }
        if (terrainTexture != null) {
            try { terrainTexture.close(); } catch (Throwable t) {}
            terrainTexture = null;
        }
        terrainTextureId = null;
        // Reset terrain state so the next open always rebuilds from scratch. Without
        // this, overlayBaked stays true from the previous session and the terrain
        // texture is never rebaked — on reopen the chunks may not be loaded yet (or
        // the panel size changed), leaving partial/gray terrain until a pan/zoom.
        overlayBaked = false;
        terrainDrawDirty = true;
        lastRenderCenterX = 0;
        lastRenderCenterZ = 0;
        lastTerrainScale = -1;
        lastTerrainCellSz = -1;
        super.onClose();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor ctx, int width, int height, float tickDelta) {
        if (!initialized) {
            Minecraft client = Minecraft.getInstance();
            if (client.player != null) {
                centerX = client.player.getX();
                centerZ = client.player.getZ();
            }
            initialized = true;
        }
        Minecraft client = Minecraft.getInstance();
        if (client.player == null) return;
        render(new GuiGraphicsCanvas(ctx), width, height, tickDelta);
    }

    /** Full render, decoupled from Minecraft's concrete GuiGraphicsExtractor so it can run headlessly. */
    private void render(MapCanvas canvas, int width, int height, float tickDelta) {
        this.canvas2 = canvas;
        Minecraft client = Minecraft.getInstance();
        labelRects.clear(); // reset per-frame label occupancy for overlap avoidance
        double px = client.player.getX();
        double pz = client.player.getZ();

        // ---- Stable screen dimensions. Use the window's gui-scaled size: it is
        // mouse-independent (only changes on window resize) and matches the
        // coordinate space that mouse events are delivered in. Do NOT use the
        // width/height params passed to extractRenderState — in MC 26.3 they vary
        // with mouse position, which made the whole HUD rescale as the mouse moved.
        // The sidebarFitScale clamp below guarantees panel + gap + sidebar fit
        // within screenW, so the sidebar/Edit/Rename buttons stay on-screen.
        screenW = client.getWindow().getGuiScaledWidth();
        screenH = client.getWindow().getGuiScaledHeight();

        // ---- Display-scaled layout ----
        // Design size of the fixed map panel + right sidebar (panel + GAP + sidebar +
        // margins). On narrow/low screens this exceeds the viewport, so uiScale
        // shrinks the geometry so the sidebar always fits.
        // Anvil-model layout (2026-12-15): ONE vanilla-sized window (176x166 GUI
        // px, like every container screen) centered on screen; the telescope
        // lens lives INSIDE it as content; parchment interactive chrome (sidebar,
        // dock, nameplate) sits OUTSIDE the window. uiScale is fit-only in GUI
        // px: at GUI Scale 5-6 the gui-scaled screen is small, but a 176px
        // window still fits — the old 600px-wide composite overflowed and went
        // funky. Vanilla screens never scale up past 1.
        // Pure layout (MapLayout, headless-tested): one centered vanilla
        // window, lens inset as content, recipe-book sidebar beside it.
        // Fit by WIDTH only — height-fit squished the UI at GUI 5-6.
        layout = MapLayout.compute(screenW, screenH, sidebarOpen);
        uiScale = layout.uiScale();
        int winLeft = layout.window().x(), winTop = layout.window().y();
        uiLeft = layout.lens().x();
        uiTop = layout.lens().y();
        uiRight = layout.lens().right();
        uiBottom = layout.lens().bottom();
        uiCx = uiLeft + (uiRight - uiLeft) / 2;
        uiCy = uiTop + (uiBottom - uiTop) / 2;
        uiSidebarX = layout.sidebar().x();
        uiSidebarRight = layout.sidebar().right();
        uiSidebarW = layout.sidebar().w();
        uiSidebarY = layout.sidebar().y(); // top-aligned with the window
        uiSidebarBottom = layout.sidebar().bottom();
        // Window frame geometry for the frame render below.
        winX = winLeft; winY = winTop; winWpx = layout.window().w(); winHpx = layout.window().h();
        // Vanilla rule: glyphs NEVER scale with layout. sidebarTextScale is
        // only the player's Large Text preference (1.0 or 1.3); boxes measure
        // text with this same factor so nothing overflows at any GUI scale.
        sidebarTextScale = ModSettings.get().textScaleFactor();
        // Map panel bounds (scaled).
        int mapLeft = uiLeft;
        int mapTop = uiTop;
        int mapRight = uiRight;
        int mapBottom = uiBottom;
        // Sidebar: fixed beside the panel at panelRight + GAP.
        int sidebarX = uiSidebarX;
        int sidebarRight = uiSidebarRight;
        this.sidebarX = sidebarX;

        // EVIDENCE: log layout once per ~60 frames.
        frameCount++;
        framesSincePerfLog++;
        long now = System.currentTimeMillis();
        // Apply any rename ack from the server (Saved / Save FAILED) as a transient flash,
        // and retry any pending edit whose ack hasn't arrived yet.
        if (BensVillagersMod.ackMsg != null && now < BensVillagersMod.ackUntil) {
            flashMsg = BensVillagersMod.ackMsg;
            flashUntil = BensVillagersMod.ackUntil;
            BensVillagersMod.ackMsg = null; // one-shot
        }
        BensVillagersMod.tickPendingRenames();
        if (frameCount % 60 == 0) {
            Log.d("[WorldMap][layout] screen=" + width + "x" + height
                    + " sidebar=[" + sidebarX + "," + uiSidebarY + " -> " + sidebarRight + "," + uiSidebarBottom + "]"
                    + " map=(" + mapLeft + "," + mapTop + " -> " + mapRight + "," + mapBottom + ") zoom=" + String.format("%.2f", zoom)
                    + " center=(" + centerX + "," + centerZ + ")");
        }
        if (now - lastPerfLogTime >= 1000) {
            double fps = framesSincePerfLog * 1000.0 / (now - lastPerfLogTime);
            ClientMapData data = BensVillagersMod.CLIENT_DATA;
            Log.d("[WorldMap][perf] fps=" + String.format("%.1f", fps)
                    + " chunksInView=" + chunksRenderedThisFrame
                    + " ringSegs=" + (ringSegmentsThisFrame / Math.max(1, framesSincePerfLog))
                    + " textCalls=" + (textCallsThisFrame / Math.max(1, framesSincePerfLog))
                    + " pois=" + data.uniquePois.size()
                    + " villagers=" + data.villagers.size()
                    + " regionsView=" + regionsView.size()
                    + " terrainCache=" + terrainCache.size());
            MapProfiler.record(fps, chunksRenderedThisFrame,
                    ringSegmentsThisFrame / Math.max(1, framesSincePerfLog),
                    textCallsThisFrame / Math.max(1, framesSincePerfLog), lastTerrainMs);
            MapProfiler.maybeTrim();
            framesSincePerfLog = 0;
            lastPerfLogTime = now;
            chunksRenderedThisFrame = 0;
            ringSegmentsThisFrame = 0;
            textCallsThisFrame = 0;
        }
        // Frame-by-frame layout logging — catch any movement immediately.
        if (frameCount - lastLayoutLogFrame >= 10) {
            Log.d("[WorldMap][layout] frame=" + frameCount
                    + " sidebarX=" + sidebarX + " sidebarRight=" + sidebarRight
                    + " map=(" + mapLeft + "," + mapTop + " -> " + mapRight + "," + mapBottom + ")"
                    + " zoom=" + String.format("%.2f", zoom)
                    + " center=(" + String.format("%.1f", centerX) + "," + String.format("%.1f", centerZ) + ")");
            lastLayoutLogFrame = frameCount;
        }

        double scale = zoom; // blocks -> screen pixels (1 block = zoom pixels at zoom 1)
        // Center the world view on the fixed panel center (not the screen center),
        // so the map renders inside the fixed 520x400 panel regardless of window size.
        int cx = uiCx;
        int cy = uiCy;

        // world block -> screen pixel
        ToDoubleFunction<Double> wx = w -> cx + (w - centerX) * scale;
        ToDoubleFunction<Double> wz = w -> cy + (w - centerZ) * scale;

        // ---- Dim nothing: fullscreen map (HTML does not dim) ----

        // ================= TERRAIN (adaptive: chunk cells zoomed out, 4x4-block cells zoomed in) =================
        // Gray panel background (the whole map area) — terrain is then drawn only inside
        // the circular lens below, giving the telescope effect: real terrain in a circle,
        // gray background on the edges.
        // Village scope first: terrain overlays and sidebar both filter by it.
        refreshVillageScope(BensVillagersMod.CLIENT_DATA);
        clampNavigation(BensVillagersMod.CLIENT_DATA);
        // Vanilla window frame (anvil/crafting chrome): the map lens lives
        // INSIDE this window as content; parchment chrome stays outside it.
        {
            int fx = winX, fy = winY, fw = winWpx, fh = winHpx;
            new VanillaPanel(fx, fy, fw, fh).render(canvas, clientFont(), false);
            // Corner rivets.
            int rv = Math.max(2, Math.round(3 * uiScale));
            drawFilledCircle(canvas, fx + 4, fy + 4, rv, UiTheme.PANEL_BORDER_DARK);
            drawFilledCircle(canvas, fx + fw - 5, fy + 4, rv, UiTheme.PANEL_BORDER_DARK);
            drawFilledCircle(canvas, fx + 4, fy + fh - 5, rv, UiTheme.PANEL_BORDER_DARK);
            drawFilledCircle(canvas, fx + fw - 5, fy + fh - 5, rv, UiTheme.PANEL_BORDER_DARK);
        }
        canvas.fill(mapLeft, mapTop, mapRight, mapBottom, 0xFF17120E); // telescope barrel darkness
        renderTerrain(canvas, mapLeft, mapTop, mapRight, mapBottom, wx, wz, scale, client);

        // ================= GRID LINES + X/Z AXIS LABELS =================
        renderGrid(canvas, mapLeft, mapTop, mapRight, mapBottom, wx, wz, scale, client);

        ClientMapData data = BensVillagersMod.CLIENT_DATA;

        // Rebuild regionsView if data changed
        rebuildRegions(data);

        // ================= MAP OVERLAYS (baked into the terrain texture) =================
        // Overlay geometry (links, bell rings, village/POI/villager dots, home marker)
        // is baked into the terrain texture at rebuild time so steady-state frames draw
        // ONE blit instead of hundreds of per-frame fill() calls (bell rings alone were
        // up to 240 segment fills/frame). Text labels stay per-frame — they can't be
        // baked without the font atlas.
        boolean villageAgg = zoom <= Math.max(VILLAGE_AGG_ZOOM, effectiveMinZoom());
        boolean selectionChanged = selectedVillagerIndex != bakedSelV
                || selectedPoiIndex != bakedSelP || selectedRegionIndex != bakedSelC;
        if (!overlayBaked || selectionChanged || data != bakedData) {
            terrainOverlayCache.clear();
            overlayRecorder.bLeft = mapLeft; overlayRecorder.bTop = mapTop;
            overlayRecorder.bRight = mapRight; overlayRecorder.bBottom = mapBottom;
            try {
                drawMapOverlays(overlayRecorder, data, regionsView, wx, wz, scale,
                        mapLeft, mapTop, mapRight, mapBottom, villageAgg,
                        selectedVillagerIndex, selectedPoiIndex, selectedRegionIndex,
                        true, false);
                rebuildTerrainTexture(mapLeft, mapTop, mapRight, mapBottom);
                overlayBaked = terrainTextureId != null;
                bakedSelV = selectedVillagerIndex;
                bakedSelP = selectedPoiIndex;
                bakedSelC = selectedRegionIndex;
                bakedData = data;
            } catch (Throwable t) {
                terrainOverlayCache.clear();
                overlayBaked = false;
                Log.d("[WorldMap][terrain] overlay bake failed: " + t);
            }
        }

        // Present terrain: one blit when the texture is ready (in-game), otherwise
        // replay the cached fills (headless tests / texture unavailable).
        boolean blitted = false;
        if (terrainTextureId != null) {
            try {
                // blit takes corners as (left, top, right, bottom) — GuiGraphicsExtractor.blit
                // swaps the middle two args before innerBlit (bytecode-verified). Passing
                // (left, right, top, bottom) drew a degenerate rect (right=mapTop < left=mapLeft)
                // and produced a gray screen; this order is correct.
                canvas.blit(terrainTextureId, mapLeft, mapTop, mapRight, mapBottom);
                chunksRenderedThisFrame = 1;
                blitted = true;
            } catch (Throwable t) {
                // Texture went stale/disposed — drop it and fall back to fills.
                Log.d("[WorldMap][terrain] blit failed, falling back to fills: " + t);
                terrainTextureId = null;
                overlayBaked = false;
            }
        }
        if (!blitted) {
            for (int[] cmd : terrainDrawCache) {
                canvas.fill(cmd[0], cmd[1], cmd[2], cmd[3], cmd[4] | 0xFF000000);
            }
            chunksRenderedThisFrame = terrainDrawCache.size();
        }

        // Overlay labels (per-frame text). Geometry is already in the texture when
        // baked; when the texture path is unavailable we draw geometry + labels.
        drawMapOverlays(canvas, data, regionsView, wx, wz, scale,
                mapLeft, mapTop, mapRight, mapBottom, villageAgg,
                selectedVillagerIndex, selectedPoiIndex, selectedRegionIndex,
                !blitted, true);
        renderHoverTooltip(canvas, data, mapLeft, mapTop, mapRight, mapBottom);
        renderPlacementGhost(canvas, data, mapLeft, mapTop, mapRight, mapBottom);
        // Furniture LAST among map layers (user 2026-12-15: nameplate/scale bar
        // were UNDER the baked terrain blit — invisible). Above terrain+glass.
        renderMapFurniture(canvas, mapLeft, mapTop, mapRight, mapBottom);
        renderLoadingOverlay(canvas, data, mapLeft, mapTop, mapRight, mapBottom);

        // ================= SELECTION POPUP (HTML-style: shows selected villager info) =================
        // Show the popup when a villager, POI, OR group (cluster) is selected.
        if (selectedVillagerIndex >= 0 || selectedPoiIndex >= 0 || selectedRegionIndex >= 0) {
            renderSelectedVillagerPopup(canvas, data, screenW, screenH);
        }

        // ================= SIDEBAR (toggleable, crafting-guide style) =================
        sidebarToggleButtons.clear();
        if (sidebarOpen) {
            renderSidebar(canvas, width, height, data, sidebarX, uiSidebarY, uiSidebarW);
        }
        // Chunky tab handle on the pane's right edge (always visible/clickable).
        {
            int hw = Math.max(10, Math.round(12 * uiScale));
            int hh = Math.max(24, Math.round(40 * uiScale));
            int hx = uiRight + 2, hy = uiTop + (uiBottom - uiTop - hh) / 2;
            boolean hov = hoverMouseX >= hx && hoverMouseX < hx + hw
                    && hoverMouseY >= hy && hoverMouseY < hy + hh;
            // Bare tab (recipe-book style): parchment chip, no button face.
            canvas.fill(hx, hy, hx + hw, hy + hh, hov ? UiTheme.ROW_FILL_HOVER : UiTheme.ROW_FILL);
            canvas.outline(hx, hy, hx + hw, hy + hh, UiTheme.PANEL_BORDER);
            // Chevron: points left (close) when open, right (open) when closed.
            int cxm = hx + hw / 2, cym = hy + hh / 2, cs2 = Math.max(3, Math.round(5 * uiScale));
            int dir = sidebarOpen ? -1 : 1;
            for (int i = -cs2; i <= cs2; i++) {
                canvas.fill(cxm + dir * (cs2 - Math.abs(i)) - 1, cym + i, cxm + dir * (cs2 - Math.abs(i)) + 1, cym + i + 1,
                        UiTheme.TEXT_ON_BUTTON);
            }
            sidebarToggleButtons.add(new PoiButton(hx, hy, hx + hw, hy + hh, -6000, null));
        }

        // ================= NAMING INPUT OVERLAY (drawn on top) =================
        // A small modal form: title, inset text field (with select-all highlight on open),
        // placeholder, character counter and a key-hint line. All geometry scales with uiScale.
        if (namingMode) {
            String title = namingTargetKind == 1 ? "RENAME VILLAGE"
                    : (namingTargetKind == 2 ? "RENAME VILLAGER" : "RENAME GROUP");
            int bw = Math.round(340 * uiScale), bh = Math.round(54 * uiScale);
            int bx = uiLeft + Math.max(0, (uiRight - uiLeft - bw) / 2);
            int by = uiTop + Math.round(10 * uiScale);
            int pad = Math.round(8 * uiScale);
            // Panel + drop shadow (parchment archetype, 1.0.0 warm theme)
            canvas.fill(bx + 2, by + 2, bx + bw + 2, by + bh + 2, 0x66000000);
            new VanillaPanel(bx, by, bw, bh).render(canvas, clientFont(), false);
            // Title
            sidebarText(canvas, title, bx + pad, by + Math.round(5 * uiScale), UiTheme.TEXT_MUTED, false);
            // Inset text field archetype. Select-all-on-open: first keystroke
            // replaces the pre-filled name (no selection box drawn).
            int inX = bx + pad, inY = by + Math.round(17 * uiScale);
            int inW = bw - pad * 2, inH = Math.round(18 * uiScale);
            new UiTextField(inX, inY, inW, inH, nameBuffer, "type a name…",
                    !nameSelectAll).render(canvas, clientFont(), false);
            // Key hint + character counter
            int hintY = by + Math.round(39 * uiScale);
            sidebarText(canvas, "Enter save · Esc cancel · Backspace delete",
                    bx + pad, hintY, UiTheme.TEXT_MUTED, false);
            String cc = nameBuffer.length() + "/32";
            int ccW = Math.round(clientFont().width(cc) * uiScale);
            sidebarText(canvas, cc, bx + bw - pad - ccW, hintY, UiTheme.TEXT_MUTED, false);
        }

        // ================= SETTINGS PANEL (modal, topmost) =================
        if (settingsOpen) renderSettingsPanel(canvas);

        // ================= FLASH FEEDBACK (rename saved / canceled) =================
        long nowMs = System.currentTimeMillis();
        if (nowMs < flashUntil && !flashMsg.isEmpty()) {
            int fw = clientFont().width(flashMsg);
            int fx = uiLeft + (uiRight - uiLeft - fw) / 2;
            int fy = uiTop + Math.round(4 * uiScale);
            canvas.fill(fx - 5, fy - 3, fx + fw + 5, fy + 10, 0xCC000000);
            canvas.text(clientFont(), flashMsg, fx, fy, 0xFF7CFC00, false);
        }
        // First-run hints: shown until the first successful selection or H press.
        if (ModSettings.get().hints() && !namingMode && !placingNewArea
                && selectedVillagerIndex < 0 && selectedPoiIndex < 0 && selectedRegionIndex < 0) {
            String[] hints = {
                    "Drag to pan · Scroll to zoom",
                    "Click a villager, bed, or group for details",
                    "N renames · G cycles selection · H hides hints"
            };
            int hx = uiLeft + Math.round(8 * uiScale);
            int hy = uiBottom - Math.round(96 * uiScale);
            int widest = 0;
            for (String s : hints) widest = Math.max(widest, clientFont().width(s));
            canvas.fill(hx - 6, hy - 4, hx + widest + 8, hy + hints.length * 11 + 2, 0xB02A2118);
            canvas.outline(hx - 6, hy - 4, hx + widest + 8, hy + hints.length * 11 + 2, UiTheme.ACCENT_DARK);
            for (int i = 0; i < hints.length; i++) {
                canvas.text(clientFont(), hints[i], hx, hy + i * 11, UiTheme.TEXT_ON_BUTTON, false);
            }
        }
        // Placement affordance is the ghost disc at the cursor (vanilla
        // style: show, don't tell) — the old text hint bar lived here.
    }

    // ---- Terrain rendering (adaptive granularity for perf) ----

    private void renderTerrain(MapCanvas canvas,
                               int mapLeft, int mapTop, int mapRight, int mapBottom,
                               ToDoubleFunction<Double> wx, ToDoubleFunction<Double> wz,
                               double scale, Minecraft client) {
        ClientLevel level = client.level;
        if (level == null) return;
        WorldReader world = new ClientLevelWorldReader(level);

        // Cell size: fine detail (small cells) for quality. The per-frame cost is now
        // a single texture blit (see renderTerrain), so cell count only affects the
        // occasional rebuild, not steady-state FPS. Keep cells small for crisp terrain.
        int cellSz = Math.max(1, Math.min(8, (int) Math.ceil(3.0 / scale)));

        int worldLeft = (int) (centerX - (double) (uiCx - mapLeft) / scale);
        int worldRight = (int) (centerX + (double) (mapRight - uiCx) / scale);
        int worldTop = (int) (centerZ - (double) (uiCy - mapTop) / scale);
        int worldBottom = (int) (centerZ + (double) (mapBottom - uiCy) / scale);

        long now = System.currentTimeMillis();
        // Rebuild the terrain screen-rect cache on zoom/cellSz change (immediate, so
        // zooming is reactive), on center moves throttled to ~50ms (smooth panning
        // without rebuilding every frame), or on a slow 2s safety tick. World reads
        // only happen for cells not already in terrainCache.
        double dx = centerX - lastRenderCenterX, dz = centerZ - lastRenderCenterZ;
        boolean centerMoved = Math.abs(dx) > 1 || Math.abs(dz) > 1;
        boolean zoomChanged = scale != lastTerrainScale;
        boolean cellSzChanged = cellSz != lastTerrainCellSz;
        long sinceRefresh = now - lastTerrainRefreshTime;
        // NOTE: the old 2s safety tick forced a full rebuild forever even when
        // idle — opening the map pinned a CPU core (fan noise reported
        // 2026-12-15). Rebuild only on actual change; the 60s cache eviction
        // below still runs off the same clock without forcing a rebuild.
        boolean geomChanged = terrainGeometryChanged(lastTerrainGeom,
                mapLeft, mapTop, mapRight, mapBottom, uiCx, uiCy);
        boolean refreshTerrain = terrainDrawDirty || zoomChanged || cellSzChanged || geomChanged
                || (centerMoved && sinceRefresh >= 50);

        // Evict distant cache entries once a minute, based on distance from the map
        // center (not the player) so terrain under the current view is never evicted
        // just because the player is far away.
        if (now - lastTerrainRefreshTime > 60000) {
            terrainCache.entrySet().removeIf(e -> {
                long key = e.getKey();
                int bxCell = (int) ((key >> 32) & 0xFFFFL);
                int bzCell = (int) (key & 0xFFFFFFFFL);
                int cellCx = bxCell + cellSz / 2;
                int cellCz = bzCell + cellSz / 2;
                return Math.abs(cellCx - centerX) > 1024 || Math.abs(cellCz - centerZ) > 1024;
            });
            lastTerrainRefreshTime = now;
        }

        if (refreshTerrain) {
            long t0 = System.nanoTime();
            terrainDrawCache.clear();
            int rectsRendered = 0;
            int cellsRead = 0;
            int cellLeft = Math.floorDiv(worldLeft, cellSz);
            int cellRight = Math.floorDiv(worldRight, cellSz);
            int cellTop = Math.floorDiv(worldTop, cellSz);
            int cellBottom = Math.floorDiv(worldBottom, cellSz);
            // Horizontal run-length batching: adjacent same-color cells in a row merge
            // into one fill rect, so steady-state replay is far fewer draw calls than
            // one rect per cell (the main FPS cost at high zoom where cellSz=1).
            int lensCellsTotal = 0, lensCellsReal = 0;
            for (int cz = cellTop; cz <= cellBottom; cz++) {
                int runSx0 = 0, runSz0 = 0, runSx1 = 0, runSz1 = 0, runColor = 0;
                boolean inRun = false;
                for (int cx2 = cellLeft; cx2 <= cellRight; cx2++) {
                    int bxCell = cx2 * cellSz;
                    int bzCell = cz * cellSz;
                    // Fixed-screen-radius telescope lens: the circle stays the same size
                    // on screen at every zoom, so zooming out reveals MORE blocks inside
                    // the same lens instead of shrinking the lens. Centered on the map
                    // panel, gray background fills everything outside the lens.
                    int lensCx = (mapLeft + mapRight) / 2;
                    int lensCy = (mapTop + mapBottom) / 2;
                    int lensR = Math.min(mapRight - mapLeft, mapBottom - mapTop) / 2 - 6;
                    int scx = (int) apply(wx, (double) bxCell + cellSz / 2.0);
                    int scy = (int) apply(wz, (double) bzCell + cellSz / 2.0);
                    double ddx = scx - lensCx, ddy = scy - lensCy;
                    if (ddx * ddx + ddy * ddy > lensR * lensR) {
                        if (inRun) {
                            terrainRun(runSx0, runSz0, runSx1, runSz1, runColor);
                            rectsRendered++;
                            inRun = false;
                        }
                        continue;
                    }
                    long key = ((long) cellSz << 48) | ((long) (bxCell & 0xFFFF) << 32) | (bzCell & 0xFFFFFFFFL);
                    // Read terrain everywhere inside the lens (user 2026-12-15:
                    // telescope 100% filled). The old village-bounds gate left
                    // most of the glass placeholder-gray at zoom-out. ClientLevel
                    // reads never generate chunks (unloaded -> null -> placeholder).
                    Integer color = terrainCache.get(key);
                    boolean realCell = true;
                    if (color == null) {
                        color = readCellColor(world, cx2, cz, cellSz);
                        if (color == null) {
                            // Unloaded: placeholder this rebuild but NEVER cache it —
                            // caching nulls pinned gray cells forever (MP chunks
                            // arrive seconds later; re-clicks created a fresh cache,
                            // which is why "click 3x" appeared to fix terrain).
                            color = ((cx2 + cz) & 1) == 0 ? 0xFF2A2118 : 0xFF241B12;
                            realCell = false;
                        } else {
                            terrainCache.put(key, color);
                        }
                    }
                    cellsRead++;
                    lensCellsTotal++;
                    if (realCell) lensCellsReal++;
                    // Territory tint (opaque, zero-blend): cells within the scoped
                    // village's computed radius are warmed toward parchment so the
                    // village reads as a place. Pure integer mix, no per-pixel work.
                    if (scope.hasVillage()) {
                        var sv = scopeVillageCached;
                        if (sv != null) {
                            double ddx2 = (double) cx2 * cellSz + cellSz / 2.0 - sv.cx();
                            double ddz2 = (double) cz * cellSz + cellSz / 2.0 - sv.cz();
                            if (ddx2 * ddx2 + ddz2 * ddz2 <= sv.radius() * sv.radius()) {
                                int c0 = color;
                                int rC = ((c0 >> 16) & 0xFF), gC = ((c0 >> 8) & 0xFF), bC = (c0 & 0xFF);
                                rC = (rC * 7 + 234 * 1) / 8;
                                gC = (gC * 7 + 217 * 1) / 8;
                                bC = (bC * 7 + 184 * 1) / 8;
                                color = 0xFF000000 | (rC << 16) | (gC << 8) | bC;
                            }
                        }
                    }

                    int sx0 = (int) apply(wx, (double) (cx2 * cellSz));
                    int sz0 = (int) apply(wz, (double) (cz * cellSz));
                    int sx1 = (int) apply(wx, (double) ((cx2 + 1) * cellSz));
                    int sz1 = (int) apply(wz, (double) ((cz + 1) * cellSz));
                    if (sx1 < mapLeft || sx0 > mapRight || sz1 < mapTop || sz0 > mapBottom) {
                        if (inRun) {
                            terrainRun(runSx0, runSz0, runSx1, runSz1, runColor);
                            rectsRendered++;
                            inRun = false;
                        }
                        continue;
                    }
                    sx0 = Math.max(sx0, mapLeft); sz0 = Math.max(sz0, mapTop);
                    sx1 = Math.min(sx1, mapRight); sz1 = Math.min(sz1, mapBottom);
                    // Chord-clip to the lens: at this row's vertical center, the
                    // glass spans [lensCx-half, lensCx+half]; clip the cell run
                    // so terrain fills the glass edge-to-edge (the old center
                    // test left gray slivers at the rim).
                    {
                        int rowCy = (sz0 + sz1) / 2;
                        double dyv = rowCy - lensCy;
                        double half = Math.sqrt(Math.max(0.0, (double) lensR * lensR - dyv * dyv));
                        int lx2 = (int) Math.floor(lensCx - half), rx2 = (int) Math.ceil(lensCx + half);
                        int csx0 = Math.max(sx0, lx2), csx1 = Math.min(sx1, rx2);
                        if (csx1 <= csx0) {
                            if (inRun) {
                                terrainRun(runSx0, runSz0, runSx1, runSz1, runColor);
                                rectsRendered++;
                                inRun = false;
                            }
                            continue;
                        }
                        sx0 = csx0; sx1 = csx1;
                    }
                    if (!inRun || color.intValue() != runColor || sx0 != runSx1 || sz0 != runSz0 || sz1 != runSz1) {
                        if (inRun) {
                            terrainRun(runSx0, runSz0, runSx1, runSz1, runColor);
                            rectsRendered++;
                        }
                        runSx0 = sx0; runSz0 = sz0; runSx1 = sx1; runSz1 = sz1; runColor = color.intValue(); inRun = true;
                    } else {
                        runSx1 = sx1; runSz1 = sz1;
                    }
                }
                if (inRun) {
                    terrainRun(runSx0, runSz0, runSx1, runSz1, runColor);
                    rectsRendered++;
                }
            }
            terrainCoverage = lensCellsTotal > 0 ? (double) lensCellsReal / lensCellsTotal : 1.0;
            long dtMs = (System.nanoTime() - t0) / 1_000_000L;
            lastTerrainMs = dtMs;
            String reason = terrainDrawDirty ? "initial"
                    : (centerMoved ? "center-moved"
                    : (zoomChanged ? "zoom-changed"
                    : (cellSzChanged ? "cell-changed" : "timer")));
            Log.d("[WorldMap][terrain] refresh cellSz=" + cellSz + " scale=" + String.format("%.2f", scale)
                    + " cellsRead=" + cellsRead + " rects=" + rectsRendered + " cache=" + terrainCache.size()
                    + " dt=" + dtMs + "ms reason=" + reason);
            chunksRenderedThisFrame = rectsRendered;
            lastTerrainRefreshTime = now;
            lastRenderCenterX = centerX;
            lastRenderCenterZ = centerZ;
            lastTerrainScale = scale;
            lastTerrainCellSz = cellSz;
            terrainDrawDirty = false;
            // Terrain runs changed: the texture (terrain + baked overlay) is rebuilt
            // and re-uploaded in render() once overlay geometry is recorded. Mark it
            // dirty so render() bakes on this frame (terrain + overlay must stay in
            // sync since both live in one texture).
            overlayBaked = false;
        }
    }

    /** Fill the NativeImage from the cached runs and upload it (once per rebuild). */
    private void rebuildTerrainTexture(int mapLeft, int mapTop, int mapRight, int mapBottom) {
        int w = mapRight - mapLeft, h = mapBottom - mapTop;
        if (!ensureTerrainTexture(w, h)) return;
        try {
            // Clear to transparent so cells outside the telescope lens show panel background.
            terrainImage.fillRect(0, 0, w, h, 0x00000000);
            // Terrain cells: opaque runs from the run-length cache.
            for (int[] cmd : terrainDrawCache) {
                int x0 = cmd[0] - mapLeft, y0 = cmd[1] - mapTop;
                int x1 = cmd[2] - mapLeft, y1 = cmd[3] - mapTop;
                terrainImage.fillRect(x0, y0, x1 - x0, y1 - y0, cmd[4] | 0xFF000000);
            }
            // Overlay geometry (bell rings, POI/village dots, links) recorded map-relative:
            // alpha-blend onto terrain so rings/dots composite over terrain exactly like
            // the old per-frame canvas.draw path did. Direct fillRect would draw over the
            // panel background instead — visibly different over terrain.
            for (int[] cmd : terrainOverlayCache) {
                blendRect(terrainImage, cmd[0], cmd[1], cmd[2], cmd[3], cmd[4]);
            }
            terrainTexture.upload();
        } catch (Throwable t) {
            // Never crash the render thread — fall back to fill replay.
            Log.d("[WorldMap][terrain] texture update failed, falling back to fills: " + t);
            terrainTextureId = null;
        }
    }

    /** Alpha-blend one solid rect onto dstImage so it composites over existing pixels
     *  (terrain underneath). Opaque src writes straight through; translucent src (rings,
     *  dots, cluster circles) blends per-pixel. Drawn at rebuild time so steady state
     *  costs zero per-frame draw calls. */
    private static void blendRect(com.mojang.blaze3d.platform.NativeImage img,
                                  int x0, int y0, int x1, int y1, int color) {
        int sx = color >>> 24;           // src alpha
        int sr = (color >> 16) & 0xFF, sg = (color >> 8) & 0xFF, sb = color & 0xFF;
        if (sx == 0) return;
        int w = img.getWidth(), h = img.getHeight();
        x0 = Math.max(0, x0); y0 = Math.max(0, y0);
        x1 = Math.min(w, x1); y1 = Math.min(h, y1);
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                int dst = img.getPixel(x, y);
                int da = dst >>> 24;
                int oa = sx + da * (255 - sx) / 255;
                if (oa == 0) continue;
                int dr = (dst >> 16) & 0xFF, dg = (dst >> 8) & 0xFF, db = dst & 0xFF;
                int or = (sr * sx + dr * da * (255 - sx) / 255) / oa;
                int og = (sg * sx + dg * da * (255 - sx) / 255) / oa;
                int ob = (sb * sx + db * da * (255 - sx) / 255) / oa;
                img.setPixel(x, y, (oa << 24) | (or << 16) | (og << 8) | ob);
            }
        }
    }

    /** Create/reuse the DynamicTexture for this panel size. Returns false if unavailable. */
    private boolean ensureTerrainTexture(int width, int height) {
        if (width <= 0 || height <= 0) return false;
        if (terrainImage != null && terrainTexW == width && terrainTexH == height
                && terrainTextureId != null && !terrainImage.isClosed()) {
            return true;
        }
        // Size changed (or first build): free the old texture (it owns/closes its image).
        terrainTextureId = null;
        if (terrainTexture != null) { try { terrainTexture.close(); } catch (Throwable t) {} terrainTexture = null; }
        terrainImage = null;
        try {
            // alpha=true so cells outside the telescope lens (cleared to 0x00000000)
            // stay transparent and the gray panel background shows through.
            terrainImage = new com.mojang.blaze3d.platform.NativeImage(width, height, true);
            // Share OUR image with the texture (canonical pattern: DynamicTexture keeps
            // the passed image as its pixel store; we fill + upload() it each rebuild).
            terrainTexture = new net.minecraft.client.renderer.texture.DynamicTexture(
                    () -> "worldmap_terrain", terrainImage);
            terrainTextureId = net.minecraft.resources.Identifier.fromNamespaceAndPath(
                    BensVillagersMod.MOD_ID, "terrain_cache");
            Minecraft.getInstance().getTextureManager().register(terrainTextureId, terrainTexture);
        } catch (Throwable t) {
            Log.d("[WorldMap][terrain] texture init failed (falling back to fills): " + t);
            terrainImage = null; terrainTexture = null; terrainTextureId = null;
            return false;
        }
        terrainTexW = width; terrainTexH = height;
        return true;
    }

    private void terrainRun(int sx0, int sz0, int sx1, int sz1, int color) {
        terrainDrawCache.add(new int[]{sx0, sz0, sx1, sz1, color});
    }

    static Integer readCellColor(WorldReader world, int cellX, int cellZ, int cellSz) {
        // Center-only sample (matches SeedSight: one sample per block column).
        // Every block turns into its vanilla MapColor — no speckle beyond terrain
        // reality, no special-casing of any block type.
        int cx = cellX * cellSz + cellSz / 2;
        int cz = cellZ * cellSz + cellSz / 2;
        return readTopBlockColor(world, cx, cz);
    }

    /** Top block vanilla map color at (wx, wz) via bird's-eye heightmap lookup; null if air/void. */
    static Integer readTopBlockColor(WorldReader world, int wx, int wz) {
        try {
            // Level.getHeight(MOTION_BLOCKING) lands at/above the first air block; its exact
            // offset varies by MC version. Rather than guess the offset, scan DOWN a few
            // blocks from it and return the first non-air block — that is the true surface.
            int topY = world.getHeight(wx, wz);
            if (topY < 0) return null;
            for (int y = topY; y >= topY - 4 && y >= -64; y--) {
                Integer color = world.getBlockColor(wx, y, wz);
                if (color != null) return color;
            }
            return null;
        } catch (Throwable t) {
            Log.d("[WorldMap][terrain] error reading " + wx + "," + wz + ": " + t);
            return null;
        }
    }

    // ---- Grid lines with X/Z axis labels (world coordinates) ----

    private void renderGrid(MapCanvas canvas,
                            int mapLeft, int mapTop, int mapRight, int mapBottom,
                            ToDoubleFunction<Double> wx, ToDoubleFunction<Double> wz,
                            double scale, Minecraft client) {
        int cx = uiCx;
        int cy = uiCy;
        int worldLeft = (int) (centerX - (cx - mapLeft) / scale);
        int worldRight = (int) (centerX + (mapRight - cx) / scale);
        int worldTop = (int) (centerZ - (cy - mapTop) / scale);
        int worldBottom = (int) (centerZ + (mapBottom - cy) / scale);

        // Cell size matches terrain so grid cells align with color cells.
        int cellSz = Math.max(1, Math.min(8, (int) Math.ceil(2.5 / scale)));

        // Spacing adapts to zoom so lines stay ~60-120 screen px apart.
        int spacing = Math.max(cellSz, (int) Math.ceil(60.0 / scale));

        Font f = clientFont();
        int gx0 = (worldLeft / spacing) * spacing;
        int gx1 = ((worldRight + spacing - 1) / spacing) * spacing;
        int gz0 = (worldTop / spacing) * spacing;
        int gz1 = ((worldBottom + spacing - 1) / spacing) * spacing;

        // Vertical grid lines (constant world X) + X axis labels along bottom inside edge.
        for (int gx = gx0; gx <= gx1; gx += spacing) {
            int sx = apply(wx, (double) gx);
            if (sx < mapLeft || sx > mapRight) continue;
            canvas.fill(sx, mapTop, sx + 1, mapBottom, 0x22000000);
            String label = String.valueOf(gx);
            int lw = f.width(label);
            int lx = sx - lw / 2;
            int ly = mapBottom - 9;
            canvas.fill(lx - 2, ly - 1, lx + lw + 2, ly + 9, 0x92000000);
            canvas.text(f, label, lx, ly, 0xFFCCCCCC, false);
        }
        // Horizontal grid lines (constant world Z) + Z axis labels along left inside edge.
        for (int gz = gz0; gz <= gz1; gz += spacing) {
            int sz = apply(wz, (double) gz);
            if (sz < mapTop || sz > mapBottom) continue;
            canvas.fill(mapLeft, sz, mapRight, sz + 1, 0x22000000);
            String label = String.valueOf(gz);
            int lw = f.width(label);
            int lx = mapLeft + 3;
            int ly = sz - 3;
            canvas.fill(lx - 2, ly - 1, lx + lw + 2, ly + 9, 0x92000000);
            canvas.text(f, label, lx, ly, 0xFFCCCCCC, false);
        }
    }

    private static int applyAlpha(int color, double alpha) {
        if (alpha >= 1.0) return color;
        int a = (int) (((color >>> 24) & 0xFF) * alpha);
        int rgb = color & 0xFFFFFF;
        return (a << 24) | rgb;
    }

    // ---- Regions (server-owned groups) ----

    /**
     * Recompute the in-scope village (the pinned current village) and its POI /
     * region membership. Called every frame before terrain/sidebar rendering;
     * cheap when the current village id is unchanged. On a scope CHANGE any
     * selection, naming edit, or region-move targeting the old village is
     * dropped — nothing outside the current village may be edited.
     */
    /** Navigation limits derived from MEASURED loaded terrain around the
     *  anchor (probed on open): the lens can never extend past real data, so
     *  no placeholder-gray inside the glass while navigating (user
     *  requirement 2026-12-15). dynMinZoom/NAV_RADIUS update on re-anchor. */
    private double navAnchorX = Double.NaN, navAnchorZ = Double.NaN;
    private boolean navAnchorFromBlock = false;
    private double loadedRadius = 192.0;   // conservative default until probed
    private double dynMinZoom = MIN_ZOOM;  // raised by probe when data is nearer
    private boolean loadProbed = false;
    private long lastProbeMs = 0;
    /** Monotonic loading progress 0..1 (never retreats within a session). */
    private double loadProgressShown = 0.0;
    /** Fraction of lens cells with real terrain in the last rebuild (loading card). */
    private double terrainCoverage = 0.0;

    private double effectiveMinZoom() { return dynMinZoom; }

    /** Pan freedom in WORLD blocks, derived from the screen-space invariant:
     *  the lens disc (radius lensRPx/zoom blocks around the view center) must
     *  stay within measured loaded terrain around the anchor. So the center
     *  may stray loadedRadius - lensRadiusBlocks from the anchor — at high
     *  zoom the lens is tiny in blocks, freeing almost the whole loaded disc;
     *  at min zoom the lens fills the data and the center barely moves.
     *  (Fixed-block cap froze high-zoom panning near the anchor — user bug
     *  report 2026-12-15.) */
    private double navRadius() {
        int lensRPx = Math.min(uiRight - uiLeft, uiBottom - uiTop) / 2 - 6;
        double lensBlocks = lensRPx / Math.max(0.05, zoom);
        return Math.max(0.0, loadedRadius - lensBlocks);
    }

    /** Probe loaded-chunk extent from the anchor (8 directions, 16-block steps).
     *  Client reads never generate chunks — null top-block means unloaded. */
    private void probeLoadedRadius() {
        var level = Minecraft.getInstance().level;
        if (level == null || Double.isNaN(navAnchorX)) return;
        var reader = new ClientLevelWorldReader(level);
        double minExtent = 512;
        double[] dirs = {0, Math.PI/4, Math.PI/2, 3*Math.PI/4, Math.PI, 5*Math.PI/4, 3*Math.PI/2, 7*Math.PI/4};
        for (double a : dirs) {
            double extent = 512;
            for (int d = 32; d <= 512; d += 16) {
                int wx = (int) Math.round(navAnchorX + Math.cos(a) * d);
                int wz = (int) Math.round(navAnchorZ + Math.sin(a) * d);
                if (readTopBlockColor(reader, wx, wz) == null) { extent = d - 16; break; }
            }
            minExtent = Math.min(minExtent, extent);
        }
        loadedRadius = Math.max(48, minExtent);
        // Lens radius in px at current panel size -> blocks at zoom z is lensR/z.
        // Floor zoom so lens radius <= loadedRadius: z >= lensRPx / loadedRadius.
        int lensRPx = Math.min(uiRight - uiLeft, uiBottom - uiTop) / 2 - 6;
        dynMinZoom = Math.max(MIN_ZOOM, Math.min(2.0, lensRPx / loadedRadius));
        loadProbed = true;
        lastProbeMs = System.currentTimeMillis();
        Log.event("[WorldMap][nav] loaded radius probed=" + (int) loadedRadius
                + " dynMinZoom=" + String.format("%.2f", dynMinZoom)
                + " navRadius=" + (int) navRadius());
    }

    /** Clamp the view center to NAV_RADIUS of the anchor. Anchor is set on
     *  first refresh per open (block pos via openAnchor, else player pos). */
    /** True once the view has been centered on the scoped village centroid. */
    private boolean viewCenteredOnVillage = false;

    private void clampNavigation(ClientMapData data) {
        // Village-centric view (user 2026-12-15): the map block decides WHICH
        // village (identity), but the VIEW centers on that village's computed
        // centroid — the natural center of the place being mapped — and the
        // pan cap + terrain probe measure from there. One-shot per open: the
        // first settled frame recenters; user panning is respected after.
        if (!viewCenteredOnVillage && scopeVillageCached != null) {
            centerX = scopeVillageCached.cx();
            centerZ = scopeVillageCached.cz();
            navAnchorX = centerX; navAnchorZ = centerZ; navAnchorFromBlock = false;
            viewCenteredOnVillage = true;
            loadProbed = false; dynMinZoom = MIN_ZOOM; loadedRadius = 192.0;
            probeLoadedRadius();
            terrainDrawDirty = true;
            Log.event("[WorldMap][nav] view centered on village " + Math.round(centerX) + ","
                    + Math.round(centerZ) + " (radius " + Math.round(scopeVillageCached.radius()) + ")");
        }
        // Re-anchor when a different block opens the map (session change).
        if (data.hasOpenAnchor && !Double.isNaN(navAnchorX)
                && (Math.abs(data.openAnchorX - navAnchorX) > 0.5 || Math.abs(data.openAnchorZ - navAnchorZ) > 0.5)
                && navAnchorFromBlock) {
            navAnchorX = Double.NaN;
        }
        if (Double.isNaN(navAnchorX)) {
            if (data.hasOpenAnchor) { navAnchorX = data.openAnchorX; navAnchorZ = data.openAnchorZ; navAnchorFromBlock = true; }
            else {
                var pl = Minecraft.getInstance().player;
                if (pl == null) return;
                navAnchorX = pl.getX(); navAnchorZ = pl.getZ(); navAnchorFromBlock = false;
            }
            loadProbed = false; dynMinZoom = MIN_ZOOM; loadedRadius = 192.0;
            probeLoadedRadius();
            Log.event("[WorldMap][nav] anchor set " + Math.round(navAnchorX) + "," + Math.round(navAnchorZ)
                    + " loaded=" + (int) loadedRadius + " dynMinZoom=" + String.format("%.2f", dynMinZoom));
        }
        double dx = centerX - navAnchorX, dz = centerZ - navAnchorZ;
        // Re-probe while chunks may still be arriving (MP login/open): the
        // first probe underestimates, locking zoom/pan tight until re-click.
        // Growth relaxes limits live and dirties terrain so filled cells show.
        if (loadProbed && loadedRadius < 400 && System.currentTimeMillis() - lastProbeMs > 2000) {
            double before = loadedRadius;
            probeLoadedRadius();
            if (loadedRadius > before + 16) terrainDrawDirty = true;
        }
        double navR = navRadius();
        double d2 = dx * dx + dz * dz;
        if (d2 > navR * navR) {
            double d = Math.sqrt(d2);
            centerX = navAnchorX + dx / d * navR;
            centerZ = navAnchorZ + dz / d * navR;
        }
        // Zoom floor from measured data (applied here so every frame respects it).
        if (zoom < effectiveMinZoom()) zoom = effectiveMinZoom();
        // Re-clamp after any zoom correction above shrank the lens.
        double navR2 = navRadius();
        double dx2 = centerX - navAnchorX, dz2 = centerZ - navAnchorZ;
        double d22 = dx2 * dx2 + dz2 * dz2;
        if (d22 > navR2 * navR2 && d22 > 0) {
            double d = Math.sqrt(d22);
            centerX = navAnchorX + dx2 / d * navR2;
            centerZ = navAnchorZ + dz2 / d * navR2;
        }
    }

    private void refreshVillageScope(ClientMapData data) {
        ClientMapData.Village cur = currentVillage(data);
        int id = cur != null ? cur.id() : VillageScope.NO_VILLAGE;
        if (id == scope.villageId() && (cur == null || scope.poiCount() == cur.pois().size())) return;
        // Region membership needs members; regionsView is rebuilt below,
        // so membership is (re)derived there via regionInScope().
        scope = cur == null ? VillageScope.EMPTY : VillageScope.of(id, cur.pois());
        scopeVillageCached = cur;
        selectedPoiIndex = -1;
        selectedVillagerIndex = -1;
        selectedRegionIndex = -1;
        if (namingMode) { namingMode = false; nameBuffer = ""; nameSelectAll = false; }
        editingRegionId = null;
        overlayBaked = false; // force overlay rebake under the new scope
        Log.event("[WorldMap][scope] village scope -> id=" + id
                + " pois=" + scope.poiCount());
    }

    /** True when this POI belongs to the current (in-scope) village. */
    private boolean poiInScope(MapPayload.PoiRecord poi) {
        return scope.containsPoi(poi);
    }

    /** True when a majority of the region's member POIs are in-scope. */
    private boolean regionInScope(RegionView rv) {
        return scope.regionInScope(rv.members);
    }

    private void rebuildRegions(ClientMapData data) {
        // Hash the region set (ids + centers + radii) so we only rebuild views when
        // the server's regions actually change, not on every villager-position tick.
        // The scope village id is folded in: group MEMBERSHIP depends on the
        // current village's POIs, which change on split/merge/pin without any
        // region record changing — omitting it left the Areas list stale after
        // a split (groups not shown for the new half) and a merge (groups not
        // dynamically restored). Found 2026-12-13 by user question.
        long hash = 1469598103934665603L ^ (scope.villageId() * 1099511628211L);
        for (RegionRecord r : data.regionRecords.values()) {
            hash = hash * 1099511628211L
                    ^ r.id().hashCode()
                    ^ Double.hashCode(r.centerX())
                    ^ Double.hashCode(r.centerZ())
                    ^ Double.hashCode(r.radius());
        }
        if (hash == regionsViewDataHash && !regionsView.isEmpty()) return;
        regionsViewDataHash = hash;
        regionsView.clear();
        scopeRegionIds.clear();

        // Order regions deterministically (by name then center) so the Villages tab
        // and index-based selection stay consistent across payloads.
        List<RegionRecord> sorted = new ArrayList<>(data.regionRecords.values());
        sorted.sort(java.util.Comparator
                .comparing((RegionRecord r) -> r.name() == null ? "" : r.name())
                .thenComparingDouble(RegionRecord::centerX)
                .thenComparingDouble(RegionRecord::centerZ));

        for (RegionRecord reg : sorted) {
            List<MapPayload.PoiRecord> members = new ArrayList<>();
            int beds = 0, jobs = 0, bells = 0;
            double r2 = reg.radius() * reg.radius();
            for (var p : data.uniquePois) {
                double dx = p.x() - reg.centerX();
                double dz = p.z() - reg.centerZ();
                if (dx * dx + dz * dz <= r2) {
                    members.add(p);
                    if (p.type().startsWith("bed")) beds++;
                    else if (p.type().startsWith("job")) jobs++;
                    else if (p.type().startsWith("bell")) bells++;
                }
            }
            RegionView rv = new RegionView(reg, members, beds, jobs, bells);
            if (regionInScope(rv)) {
                regionsView.add(rv);
                scopeRegionIds.add(reg.id());
            }
        }
    }

    /** Find the RegionView for a given region UUID, or null if not in the current view. */
    private RegionView regionForId(UUID id) {
        for (RegionView rv : regionsView) {
            if (rv.region().id().equals(id)) return rv;
        }
        return null;
    }

    // ---- Sidebar rendering ----

    private void renderSidebar(MapCanvas canvas, int width, int height,
                               ClientMapData data, int sidebarX, int sidebarY, int sidebarW) {
        tabButtons.clear();
        listButtons.clear();
        int sy = sidebarY;
        int sidebarBottom = Math.min(uiSidebarBottom, screenH - 24);
        // Pure vertical layout (SidebarLayout, headless-tested): one source
        // of truth for brand/tabs/search/list/status/legend positions.
        String legendToggleLabel = ModSettings.get().legend() ? "hide" : "show";
        SidebarLayout.Computed sl = SidebarLayout.compute(sidebarW, uiSidebarBottom - uiSidebarY,
                uiScale, sidebarBottom - sidebarY, MapScreen::textW,
                ModSettings.get().legend(), legendToggleLabel, !data.deadEnds.isEmpty(), rowPitch());
        // Sidebar backdrop: parchment panel archetype (1.0.0 warm theme).
        new VanillaPanel(sidebarX - 2, sidebarY - 2, sidebarW + 4, sidebarBottom - sidebarY + 4)
                .render(canvas, clientFont(), false);

        // Brand header: bell glyph + wordmark on the darker band.
        int brandIcon = Math.max(10, Math.round(12 * uiScale));
        UiIcons.drawBell(canvas, sidebarX + 6, sy + 1, brandIcon, UiTheme.ACCENT_DARK);
        sidebarText(canvas, "Bens Villagers", sidebarX + 6 + brandIcon + 4, sy, UiTheme.TEXT_ON_PANEL, false);
        // Settings gear (drawn sliders glyph on a UiButton face).
        settingsBtnW = sl.settingsBtnW();
        settingsBtnH = sl.settingsBtnH();
        settingsBtnX = sidebarX + sidebarW - settingsBtnW - 6;
        settingsBtnY = sy;
        boolean gearHover = hoverMouseX >= settingsBtnX && hoverMouseX < settingsBtnX + settingsBtnW
                && hoverMouseY >= settingsBtnY && hoverMouseY < settingsBtnY + settingsBtnH;
        // Bare cog glyph (no button face — the slim brand band can't afford
        // one); hover draws a slot tint behind it. Tooltip names it.
        if (gearHover) {
            canvas.fill(settingsBtnX - 1, settingsBtnY - 1,
                    settingsBtnX + settingsBtnW + 1, settingsBtnY + settingsBtnH + 1, UiTheme.ROW_FILL_HOVER);
            drawHoverTip("Settings");
        }
        {
            int ccx = settingsBtnX + settingsBtnW / 2, ccy = settingsBtnY + settingsBtnH / 2;
            int cr2 = Math.max(3, settingsBtnH / 4);
            int ink = gearHover ? UiTheme.ACCENT_DARK : UiTheme.PANEL_BORDER_DARK;
            for (int i = 0; i < 6; i++) {
                double a = i * Math.PI / 3;
                int tx2 = ccx + (int) Math.round(Math.cos(a) * cr2);
                int ty2 = ccy + (int) Math.round(Math.sin(a) * cr2);
                canvas.fill(tx2 - 1, ty2 - 1, tx2 + 2, ty2 + 2, ink);
            }
            drawFilledCircle(canvas, ccx, ccy, cr2, ink);
            drawFilledCircle(canvas, ccx, ccy, Math.max(1, cr2 / 2), UiTheme.PANEL_FILL_SOLID);
        }
        sy += sl.brandH();

        // Village identity lives on the map nameplate (top-left village card,
        // with the Edit button) — the sidebar no longer duplicates it
        // (consolidated 2026-12-14 per user: one village card, one place).

        // ---- Tabs ----
        int tabH = sl.tabH();
        int tabGap = sl.tabGap();
        int tabW = sl.tabW();
        String[] tabLabels = {"Areas", "Villagers"};
        for (int t = 0; t < 2; t++) {
            int tx = sidebarX + 6 + t * (tabW + tabGap);
            boolean active = poiTab == t;
            // Hover state for inactive tabs
            boolean thover = !active && hoverMouseX >= tx && hoverMouseX < tx + tabW
                    && hoverMouseY >= sy && hoverMouseY < sy + tabH;
            // Vanilla buttons (was parchment UiTab — mixed style). Active tab
            // uses the highlighted sprite so it reads as "pressed on".
            new VanillaButton(tx, sy, tabW, tabH, tabLabels[t]).render(canvas, clientFont(), thover || active);
            tabButtons.add(new PoiButton(tx, sy, tx + tabW, sy + tabH, -100 - t, null));
        }
        sy += tabH + tabGap + Math.max(1, Math.round(3 * uiScale));

        // ---- Search ----
        int searchH = sl.searchH();
        int searchOff = Math.max(2, Math.round(4 * uiScale));
        boolean searchHover = hoverMouseX >= sidebarX + 6 && hoverMouseX < sidebarX + 6 + sidebarW - 12
                && hoverMouseY >= sy && hoverMouseY < sy + searchH;
        int searchW = sidebarW - 12;
        searchBoxX = sidebarX + 6; searchBoxY = sy; searchBoxW = searchW; searchBoxH = searchH;
        new UiTextField(sidebarX + 6, sy, searchW, searchH, searchFilter,
                "Filter…", searchFocused).render(canvas, clientFont(), searchHover);
        if (searchFilter.isEmpty() && !searchFocused) {
            drawCircleOutline(canvas, sidebarX + 13, sy + searchH / 2 - 1, 3, UiTheme.TEXT_PLACEHOLDER);
            canvas.fill(sidebarX + 15, sy + searchH / 2 + 2, sidebarX + 18, sy + searchH / 2 + 4, UiTheme.TEXT_PLACEHOLDER);
        }
        if (searchFocused) {
            canvas.outline(sidebarX + 5, sy - 1, sidebarX + 6 + searchW + 1, sy + searchH + 1, UiTheme.ACCENT_DARK);
        }
        // Clear affordance (creative-inventory search box pattern): ✕ appears
        // only when there's something to clear; clicking it clears + unfocuses.
        searchClearX = sidebarX + 6 + searchW - Math.max(12, Math.round(14 * uiScale));
        searchClearY = sy + (searchH - Math.max(10, Math.round(12 * uiScale))) / 2;
        searchClearW = Math.max(12, Math.round(14 * uiScale));
        searchClearH = Math.max(10, Math.round(12 * uiScale));
        if (!searchFilter.isEmpty()) {
            boolean clearHover = hoverMouseX >= searchClearX && hoverMouseX < searchClearX + searchClearW
                    && hoverMouseY >= searchClearY && hoverMouseY < searchClearY + searchClearH;
            int g = Math.min(searchClearW, searchClearH) - 3;
            UiIcons.drawClose(canvas, searchClearX + (searchClearW - g) / 2,
                    searchClearY + (searchClearH - g) / 2, g,
                    clearHover ? UiTheme.DANGER : UiTheme.TEXT_MUTED);
            if (clearHover) drawHoverTip("Clear filter");
        }
        sy += searchH + Math.max(3, Math.round(4 * uiScale));

        // ---- List area ----
        // The legend is pinned to the sidebar bottom so it is ALWAYS visible; the list gets
        // whatever vertical space remains above the compact status + legend blocks. All
        // vertical measurements scale with uiScale so the same content fits on small
        // displays (e.g. a laptop at high GUI scale where the sidebar previously ran
        // off-screen).
        int legendLineH = sl.legendLineH();
        int legendTitleH = sl.legendTitleH();
        int legendVisibleLines = sl.legendVisibleLines();
        int statusTitleH = Math.max(8, Math.round(10 * uiScale));
        int statusLineH = sl.statusLineH();
        int legendTop = sidebarY + sl.legendTop();
        int listBottom = sidebarY + sl.listTop() + sl.listHeight();
        int remaining = listBottom - sy;
        lastListStartY = sy;
        lastListBottomY = listBottom;
        lastLegendTopY = legendTop;
        if (poiTab == TAB_AREAS) {
            renderVillageTab(canvas, data, sidebarX, sy, sidebarW, remaining);
        } else {
            renderVillagerList(canvas, data, sidebarX, sy, sidebarW, remaining, filteredVillagers(data));
        }
        sy = listBottom; // status/legend start below the list

        // ---- Status panel (bottom of sidebar) ----
        boolean drawStatus = sl.statusVisible();
        sy = sidebarY + sl.statusTop();
        if (drawStatus) {
        // Condensed ONE line (density pass 2026-12-15): connectivity chip
        // color carries the whole status (green = all connected).
        String groupStatus = data.numGroups == 1 ? "ALL CONNECTED" : data.numGroups + " GROUPS";
        sidebarText(canvas, groupStatus, sidebarX + 6, sy,
                data.numGroups == 1 ? 0xFF3E7A1E : UiTheme.DANGER, false);
        sy += statusLineH;
        // Villager count: only the current village (the one the map is centered on),
        // not a server-wide total that spans villages the player isn't looking at.
        ClientMapData.Village curV = currentVillage(data);
        int curVilCount = curV != null ? curV.villagers().size() : data.villagers.size();
        int[] scopedCounts = curV != null ? new int[]{curV.beds(), curV.jobs(), curV.bells()}
                : new int[]{data.totalBeds, data.totalJobs, data.totalBells};
        // Icon chips (revamp): bed/hammer/bell glyph + scoped count per chip.
        {
            int chipW = Math.max(34, Math.round(52 * uiScale));
            int chipH = Math.max(10, Math.round(12 * uiScale));
            int cx0 = sidebarX + 6;
            int[][] kinds = {
                    {scopedCounts[0], 0}, {scopedCounts[1], 1}, {scopedCounts[2], 2}};
            for (int[] k : kinds) {
                canvas.fill(cx0, sy, cx0 + chipW, sy + chipH, UiTheme.ROW_FILL_HOVER);
                canvas.outline(cx0, sy, cx0 + chipW, sy + chipH, UiTheme.PANEL_BORDER);
                int isz = Math.max(8, chipH - 4);
                if (k[1] == 0) UiIcons.drawBed(canvas, cx0 + 3, sy + 2, isz, UiTheme.PANEL_BORDER_DARK);
                else if (k[1] == 1) UiIcons.drawHammer(canvas, cx0 + 3, sy + 2, isz, UiTheme.PANEL_BORDER_DARK);
                else UiIcons.drawBell(canvas, cx0 + 3, sy + 2, isz, UiTheme.PANEL_BORDER_DARK);
                sidebarText(canvas, String.valueOf(k[0]), cx0 + 4 + isz, sy + 2, UiTheme.TEXT_ON_PANEL, false);
                cx0 += chipW + Math.round(4 * uiScale);
            }
            // Villager count as trailing text after the chips.
            sidebarText(canvas, "Villagers: " + curVilCount, cx0 + 2, sy + 2, UiTheme.TEXT_ON_PANEL, false);
        }
        sy += statusLineH + Math.round(2 * uiScale);
        if (!data.deadEnds.isEmpty()) {
            String de = "Dead ends: " + String.join(", ", data.deadEnds);
            sidebarText(canvas, de, sidebarX + 6, sy, UiTheme.DANGER, false);
            sy += statusLineH;
        }
        }
        // NOTE: CRITICAL LINKS / BORDERLINE (33-48) sections are omitted from the sidebar:
        // with the legend now pinned to the bottom, no vertical space remains between the
        // status block and the legend, and unguarded draws made them overlap the legend.

        // ---- Legend (pinned to the sidebar bottom so it is always visible) ----
        // legendLineH already declared above (scales with uiScale).
        List<LegendEntry> legendEntries = List.of(
                new LegendEntry(0xFF7CFC5A, "Link ≤ 32"),
                new LegendEntry(0xFFffd447, "Link 33-48 (dashed)"),
                new LegendEntry(0xFF5AB0FF, "Bed (claimed)"),
                new LegendEntry(0xFFE0A860, "Job site"),
                new LegendEntry(0xFFFFD700, "Bell (~48 ring)"),
                new LegendEntry(0xFF999999, "Landmark (no link)"),
                new LegendEntry(0xFFFFFFFF, "Player"),
                new LegendEntry(0xFF00FF00, "Villager (red = farthest)")
        );
        // legendTop was computed earlier as sidebarBottom - legendTotal; draw the legend
        // inside that pinned zone: title line at legendTop, entries from legendTop+10.
        int ly = legendTop;
        sidebarText(canvas, "LEGEND", sidebarX + 6, ly, UiTheme.ACCENT_DARK, false);
        // Legend toggle chip (same affordance as Settings): click to hide/show.
        {
            String lt2 = legendToggleLabel;
            legendBtnW = sl.legendBtnW();
            legendBtnH = sl.legendBtnH();
            legendBtnX = sidebarX + sidebarW - legendBtnW - 4;
            legendBtnY = ly - 1;
            boolean lhov = hoverMouseX >= legendBtnX && hoverMouseX < legendBtnX + legendBtnW
                    && hoverMouseY >= legendBtnY && hoverMouseY < legendBtnY + legendBtnH;
            new VanillaButton(legendBtnX, legendBtnY, legendBtnW, legendBtnH, lt2)
                    .render(canvas, clientFont(), lhov);
        }
        if (!ModSettings.get().legend()) {
            lastLegendMaxScroll = 0;
            return;
        }
        ly += legendLineH;
        // Lines come from SidebarLayout (adaptive: yields to the list).
        int maxLegendLines = Math.max(0, Math.min(sl.legendVisibleLines(), (sidebarBottom - ly) / legendLineH));
        int maxLegendScroll = Math.max(0, legendEntries.size() - maxLegendLines);
        lastLegendMaxScroll = maxLegendScroll;
        legendScroll = Math.max(0, Math.min(maxLegendScroll, legendScroll));
        for (int i = 0; i < legendEntries.size(); i++) {
            int displayIdx = i - legendScroll;
            if (displayIdx < 0 || displayIdx >= maxLegendLines) continue;
            LegendEntry e = legendEntries.get(i);
            int lyy = ly + displayIdx * legendLineH;
            if (lyy > sidebarBottom - 4) break;
            if (e.label().contains("ring")) {
                // Bell entry: gold fill swatch plus a small ring outline so the legend
                // actually shows what the ~48-block bell ring looks like.
                drawLegendSwatch(canvas, sidebarX + 6, lyy, e.color());
                drawCircleOutline(canvas, sidebarX + 10, lyy + 4, 3, 0xB0FFD447);
            } else {
                drawLegendSwatch(canvas, sidebarX + 6, lyy, e.color());
            }
            sidebarText(canvas, e.label(), sidebarX + 20, lyy + 3, UiTheme.TEXT_ON_PANEL, false);
        }
        if (legendEntries.size() > maxLegendLines) {
            sidebarText(canvas, "↓ scroll (" + (legendEntries.size() - maxLegendLines) + " more)",
                    sidebarX + 6, sidebarBottom - 4, UiTheme.TEXT_MUTED, false);
        }
    }

    // Helper to get font (Screen.client is private in some versions, use Minecraft.getInstance())
    private static Font clientFont() {
        return Minecraft.getInstance().font;
    }

    // Sidebar-scaled text: same call as text(), but shrunk with sidebarTextScale so
    // labels stay readable (and fit inside the shrunken sidebar boxes) on small displays.
    // sidebarTextScale is refreshed each frame from uiScale before renderSidebar runs.
    private static float sidebarTextScale = 1f;
    // Sidebar text multiplier on top of uiScale — keeps entries compact on small windows.
    private static final float sidebarFontScale = 1.0f; // vanilla text size; only the largeText setting scales above 1

    /** Truncate with an ellipsis so text fits maxW at the current text factor. */
    private static String ellipsize(String s, int maxW) {
        if (s == null || textW(s) <= maxW) return s == null ? "" : s;
        String dots = "…";
        int base = textW(dots);
        int end = s.length();
        while (end > 0 && textW(s.substring(0, end)) + base > maxW) end--;
        return s.substring(0, end) + dots;
    }

    /** Scaled text width — the ONLY way widths are measured for layout. */
    private static int textW(String s) {
        return Math.round(clientFont().width(s) * sidebarTextScale);
    }

    private static void sidebarText(MapCanvas canvas, String text, int x, int y, int color, boolean shadow) {
        canvas.textScaled(clientFont(), text, x, y, color, shadow, sidebarTextScale);
    }

    // Draw text with a black outline (1px offsets) so white text stays readable
    // over arbitrary terrain on the map. Drawn at full size (no textScaled) so the
    // 1px border stays perfectly aligned around the glyphs — scaling the passes made
    // the border asymmetric/misaligned.
    private void textWithBorder(MapCanvas canvas, Font font, String text, int x, int y, int color) {
        canvas.text(font, text, x - 1, y, 0xFF000000, false);
        canvas.text(font, text, x + 1, y, 0xFF000000, false);
        canvas.text(font, text, x, y - 1, 0xFF000000, false);
        canvas.text(font, text, x, y + 1, 0xFF000000, false);
        canvas.text(font, text, x, y, color, false);
        textCallsThisFrame += 5;
    }

    // True if a label rect at (x,y,w,h) would overlap an already-drawn label this frame.
    private boolean labelFits(int x, int y, int w, int h) {
        int right = x + w, bottom = y + h;
        for (int[] r : labelRects) {
            if (x < r[2] && right > r[0] && y < r[3] && bottom > r[1]) return false;
        }
        return true;
    }

    // Mark a label rect as occupied so subsequent labels won't overlap it.
    private void registerLabel(int x, int y, int w, int h) {
        labelRects.add(new int[]{x, y, x + w, y + h});
    }

    // Workaround: Java doesn't allow passing int by reference. Recompute sy after list.
    private int renderVillageTab(MapCanvas canvas, ClientMapData data,
                                  int sidebarX, int syStart, int sidebarW, int remaining) {
        int sy = syStart;
        // Row heights scale with uiScale so the same number of entries fit regardless
        // of display size (the sidebar box itself is scaled by uiScale).
        int btnH = Math.max(12, Math.round(13 * uiScale));
        int btnGap = Math.max(1, Math.round(1 * uiScale));
        int textOff1 = Math.max(2, Math.round(4 * uiScale));
        int textOff2 = Math.max(6, Math.round(11 * uiScale));
        int btnMaxW = sidebarW - 14;
        // The Areas tab shows ONLY the current village's groups (regionsView is
        // scope-filtered in rebuildRegions): another village's groups are
        // invisible and uneditable from this map block (2026-12-13 requirement).
        // "+ New area here" is likewise suppressed outside the current village.
        int inRadiusCount = filteredRegions(data).size();
        int maxVisibleBySpace = Math.max(1, remaining / (btnH + btnGap));
        int visible = Math.max(1, Math.min(maxVisibleBySpace, inRadiusCount));
        int maxStart = Math.max(0, inRadiusCount - visible);
        lastListMaxStart = maxStart;
        listStartIndex = Math.max(0, Math.min(maxStart, listStartIndex));
        // Guard: if regionsView were recomputed and selectedRegionIndex is now stale,
        // clear it so we don't index into the wrong cluster.
        if (selectedRegionIndex >= regionsView.size()) {
            selectedRegionIndex = -1;
        }
        // "Add area here" button — creates a new named region at the current map center.
        int addBtnX = sidebarX + 6;
        int addBtnY = sy;
        int addBtnW = btnMaxW;
        boolean addHover = hoverMouseX >= addBtnX && hoverMouseX < addBtnX + addBtnW
                && hoverMouseY >= addBtnY && hoverMouseY < addBtnY + btnH;
        new VanillaButton(addBtnX, addBtnY, addBtnW, btnH,
                "+ New area here")
                .render(canvas, clientFont(), addHover || placingNewArea);
        listButtons.add(new PoiButton(addBtnX, addBtnY, addBtnX + addBtnW, addBtnY + btnH, -30000, null));
        sy += btnH + btnGap;
        int rendered = 0;
        for (int ci0 = 0; ci0 < regionsView.size() && rendered < visible; ci0++) {
            RegionView c = regionsView.get(ci0);
            // Search filter: non-matching groups are skipped (not counted as rendered);
            // ci stays the CANONICAL regionsView index used by buttons/selection/popup.
            String nm = data.regionName(c.region().id(), c.region().name());
            if (!matchesSearch(nm, searchFilter) && !matchesSearch(c.region().name(), searchFilter)) continue;
            int ci = ci0;
            if (rendered < listStartIndex) { rendered++; continue; }
            // Group label: custom override if the user renamed this region, else the
            // computed region label (dominant POI type, e.g. "Bed", "Job Site").
            UUID ckey = c.region().id();
            String name = data.regionName(ckey, c.region().name());
            if (name == null || name.isEmpty()) name = "Group " + (ci + 1);
            String meta = " · " + c.size() + " POI · " + c.beds() + "b " + c.jobs() + "j " + c.bells() + "bell";
            int w = Math.min(btnMaxW, 6 + textW(name + meta) + 6);
            int bx = sidebarX + 6;
            int by = sy;
            boolean hover = hoveredButton == ci;
            boolean selected = selectedRegionIndex == ci;
            new UiListRow(bx, by, w, btnH, name, meta, selected, sidebarTextScale).render(canvas, clientFont(), hover);
            // Group buttons use index offset -20000 (distinct from POI ≥0 and villager -1000-i).
            // The index is ci — an index into regionsView — so click handling stays consistent.
            listButtons.add(new PoiButton(bx, by, bx + w, by + btnH, -20000 - ci, null));
            rendered++;
            sy += btnH + btnGap;
        }
        if (inRadiusCount == 0) {
            sidebarText(canvas, searchFilter.isEmpty() ? "No groups in this village yet."
                            : "No groups match \"" + searchFilter + "\"",
                    sidebarX + 6, sy + 2, UiTheme.TEXT_MUTED, false);
        }
        // Scroll bar: thin track on the right edge of the list area, thumb shows scroll position.
        if (inRadiusCount > visible) {
            int trackX = sidebarX + sidebarW - 3;
            int trackTop = (int) syStart;
            int trackBottom = sy - 2;
            int trackHeight = trackBottom - trackTop;
            int thumbHeight = Math.max(6, trackHeight * visible / Math.max(1, inRadiusCount));
            int thumbTop = trackTop + (int) ((trackHeight - thumbHeight) * ((double) listStartIndex / Math.max(1, inRadiusCount - visible)));
            canvas.fill(trackX, trackTop, trackX + 2, trackBottom, UiTheme.ROW_FILL); // track
            canvas.fill(trackX, thumbTop, trackX + 2, thumbTop + thumbHeight, UiTheme.ACCENT_DARK); // thumb
        }
        return sy;
    }

    private int renderVillagerList(MapCanvas canvas, ClientMapData data,
                                    int sidebarX, int syStart, int sidebarW, int remaining,
                                    List<MapPayload.VillagerRecord> villagersToShow) {
        int sy = syStart;
        // Card height scales with uiScale so the same number of entries fit on any display.
        // SINGLE-LINE rows (density pass 2026-12-15): name + inline meta on
        // one baseline. Two-line 26px cards showed only ~3 entries in the
        // 166px window; 13-15px rows show 5+. Height stays >= glyph+pad.
        int glyph = Math.round(9 * sidebarTextScale);
        int cardH = Math.max(glyph + 5, Math.round(15 * uiScale));
        int cardGap = Math.max(1, Math.round(2 * uiScale));
        int textOff1 = Math.max(2, Math.round(5 * uiScale));
        int textOff2 = Math.max(8, Math.round(15 * uiScale));
        int maxW = sidebarW - 14;
        // Clamp visible count to what fits vertically in the remaining screen space.
        int maxVisibleBySpace = Math.max(1, remaining / (cardH + cardGap));
        int visible = Math.min(maxVisibleBySpace, villagersToShow.size());
        int maxStart = Math.max(0, villagersToShow.size() - visible);
        lastListMaxStart = maxStart;
        listStartIndex = Math.max(0, Math.min(maxStart, listStartIndex));
        for (int i = listStartIndex; i < listStartIndex + visible && i < villagersToShow.size(); i++) {
            MapPayload.VillagerRecord v = villagersToShow.get(i);
            boolean selected = selectedVillagerIndex >= 0
                    && data.villagers.get(selectedVillagerIndex) == v;
            // Show the custom villager name if set, else the profession.
            String name = data.villagerName(v);
            if (name == null || name.isEmpty()) name = v.profession();
            name = name.substring(0, Math.min(14, name.length()));
            int lineW = textW(name) + 4;
            // Villagers always have a HOME memory in MC, so bedX() is never null — check
            // for an actual claimed BED/JOB POI instead so "no bed"/"no jobsite" shows correctly.
            boolean hasBed = villagerHasClaimedPoi(data, v, "bed");
            boolean hasJob = villagerHasClaimedPoi(data, v, "job");
            String bedStr = hasBed ? "bed" : "no bed";
            String jobStr = hasJob ? "job" : "no job";
            int cardW = Math.min(maxW, lineW + 60);
            int bx = sidebarX + 6;
            int by = sy;
            // Hover/selection box is tight to the text content width (+ padding), not
            // the full card width — keeps the box close to the text size.
            String text1 = name;
            String text2 = "L" + v.level() + " · " + bedStr + " · " + jobStr;
            int contentW = textW(text1) + 8 + textW(text2) + 10;
            int hoverW = Math.min(cardW, contentW);
            boolean hover = !selected && hoverMouseX >= bx && hoverMouseX < bx + hoverW
                    && hoverMouseY >= by && hoverMouseY < by + cardH;
            // Inline meta truncates with ellipsis instead of overflowing.
            String shown2 = text2;
            int avail2 = hoverW - 12 - textW(text1) - 8;
            if (avail2 < textW(text2)) shown2 = ellipsize(text2, Math.max(10, avail2));
            new UiListRow(bx, by, hoverW, cardH, text1, shown2, selected, sidebarTextScale)
                    .render(canvas, clientFont(), hover);
            listButtons.add(new PoiButton(bx, by, bx + hoverW, by + cardH, -1000 - i, null));
            sy += cardH + cardGap;
        }
        // Scroll bar: thin track on the right edge of the list area, thumb shows scroll position.
        int totalVills = villagersToShow.size();
        if (totalVills > visible) {
            int trackX = sidebarX + sidebarW - 3;
            int trackTop = (int) syStart;
            int trackBottom = sy - 2;
            int trackHeight = trackBottom - trackTop;
            int thumbHeight = Math.max(6, trackHeight * visible / Math.max(1, totalVills));
            int thumbTop = trackTop + (int) ((trackHeight - thumbHeight) * ((double) listStartIndex / Math.max(1, totalVills - visible)));
            canvas.fill(trackX, trackTop, trackX + 2, trackBottom, UiTheme.ROW_FILL); // track
            canvas.fill(trackX, thumbTop, trackX + 2, thumbTop + thumbHeight, UiTheme.ACCENT_DARK); // thumb
        }
        return sy;
    }

    // ---- Low-zoom village abstraction: whole groups (regionsView) as single dots ----
    // The dots on the map use the same cluster list + cluster names as the Villages
    // tab, so a group renamed in the tab shows the same name on the map dot.

    /** Draws map-overlay geometry (links, bell rings, village/POI/villager dots, home
     *  marker) and/or labels. When {@code geometry} is true the shapes are emitted to
     *  the canvas — at rebuild time this canvas is the {@link OverlayRecorder}, baking
     *  the shapes into the terrain texture; when the texture path is unavailable it is
     *  the real canvas (drawn per-frame). When {@code text} is true the labels are
     *  drawn per-frame (text can't be baked without the font atlas). */
    /** Telescope containment (user 2026-12-15): true when the point (with margin)
     *  lies inside the circular lens. Map elements must not render outside the
     *  glass — a telescope shows only what is in the field of view. */
    static boolean insideLens(int mapLeft, int mapTop, int mapRight, int mapBottom,
                                      int x, int y, int margin) {
        int cx = (mapLeft + mapRight) / 2, cy = (mapTop + mapBottom) / 2;
        int r = Math.min(mapRight - mapLeft, mapBottom - mapTop) / 2 - 6 - margin;
        if (r < 0) return false;
        double dx = x - cx, dy = y - cy;
        return dx * dx + dy * dy <= (double) r * r;
    }

    private void drawMapOverlays(MapCanvas canvas, ClientMapData data, List<RegionView> regionsView,
                                 ToDoubleFunction<Double> wx, ToDoubleFunction<Double> wz,
                                 double scale, int mapLeft, int mapTop, int mapRight, int mapBottom,
                                 boolean villageAgg,
                                 int selV, int selP, int selC,
                                 boolean geometry, boolean text) {
        // Focus mode: when a villager or POI is selected, show ONLY that entity and its
        // connections (villager → bed, villager → jobsite), hiding the rest of the map
        // so the user can drill into a single villager/POI. Deselecting restores the full map.
        boolean focusMode = (selV >= 0 && selV < data.villagers.size())
                || (selP >= 0 && selP < data.uniquePois.size());

        if (geometry) {
            // ================= TELESCOPE BEZEL (baked annulus) =================
            // Dense scanline bands (the per-frame drawRing path caps at 48 points
            // and read as dotted — user-reported "border not filled" 2026-12-15).
            // Baked into the terrain texture: zero per-frame cost.
            {
                int lcx = (mapLeft + mapRight) / 2, lcy = (mapTop + mapBottom) / 2;
                int lr = Math.min(mapRight - mapLeft, mapBottom - mapTop) / 2 - 6;
                // Wide wooden barrel (eye-to-telescope feel): outer shadow falloff,
                // then wood bands — dark walnut, warm mid, brass inlay near glass.
                drawAnnulus(canvas, lcx, lcy, lr + 30, lr + 44, 0x30000000);
                drawAnnulus(canvas, lcx, lcy, lr + 20, lr + 30, 0x52000000);
                drawAnnulus(canvas, lcx, lcy, lr + 13, lr + 20, 0xFF4A3220);  // dark walnut outer
                drawAnnulus(canvas, lcx, lcy, lr + 7, lr + 13, 0xFF6B4F2A);   // walnut mid
                drawAnnulus(canvas, lcx, lcy, lr + 4, lr + 7, 0xFF8A6D3B);    // warm inner wood
                drawAnnulus(canvas, lcx, lcy, lr + 1, lr + 4, 0xFFC9A86A);    // brass inlay
                drawAnnulus(canvas, lcx, lcy, lr - 2, lr + 1, 0x26FFFFFF);    // glass highlight
                // Wood-grain ticks around the walnut band.
                for (int i = 0; i < 72; i++) {
                    if (i % 3 == 0) continue;
                    double a = i * Math.PI / 36.0;
                    int gx1 = lcx + (int) Math.round(Math.cos(a) * (lr + 8));
                    int gy1 = lcy + (int) Math.round(Math.sin(a) * (lr + 8));
                    int gx2 = lcx + (int) Math.round(Math.cos(a) * (lr + 18));
                    int gy2 = lcy + (int) Math.round(Math.sin(a) * (lr + 18));
                    int steps = Math.max(2, (lr + 18 - (lr + 8)) / 2);
                    for (int st = 0; st <= steps; st++) {
                        int px2 = gx1 + (gx2 - gx1) * st / steps;
                        int py2 = gy1 + (gy2 - gy1) * st / steps;
                        canvas.fill(px2, py2, px2 + 1, py2 + 1, 0xFF3E2C14);
                    }
                }
                for (int i = 0; i < 8; i++) {
                    double a = i * Math.PI / 4 + Math.PI / 8;
                    int sxp = lcx + (int) Math.round(Math.cos(a) * (lr + 5));
                    int syp = lcy + (int) Math.round(Math.sin(a) * (lr + 5));
                    drawFilledCircle(canvas, sxp, syp, 2, 0xFF6B4F2A);
                    canvas.fill(sxp - 1, syp - 1, sxp + 1, syp, 0xFFE8D5AE);
                }
            }
        }
        if (geometry && !focusMode) {
            // ================= TERRITORY (scoped village extent) =================
            // A faint wash + dashed boundary at the current village's radius, so
            // "your village" reads as a place, not just a dot cluster. Drawn
            // behind links/nodes; baked into the overlay texture.
            ClientMapData.Village scopeVil = scope.hasVillage()
                    ? data.villages.stream().filter(v -> v.id() == scope.villageId()).findFirst().orElse(null)
                    : null;
            if (scopeVil != null) {
                int tx = apply(wx, scopeVil.cx()), ty = apply(wz, scopeVil.cz());
                int tr = Math.max(4, (int) Math.round(scopeVil.radius() * scale));
                // (Wash itself is composited in the terrain pass — see
                // renderTerrain — to avoid a ~1M-pixel blendRect per bake.)
                // Dashed boundary: short arc segments with gaps.
                int segs = 48;
                for (int i = 0; i < segs; i += 2) {
                    double a0 = (2 * Math.PI * i) / segs, a1 = (2 * Math.PI * (i + 1)) / segs;
                    int steps = 3;
                    for (int st = 0; st < steps; st++) {
                        double a = a0 + (a1 - a0) * st / steps;
                        int dxp = tx + (int) Math.round(Math.cos(a) * tr);
                        int dyp = ty + (int) Math.round(Math.sin(a) * tr);
                        if (!insideLens(mapLeft, mapTop, mapRight, mapBottom, dxp, dyp, 2)) continue;
                        canvas.fill(dxp - 1, dyp - 1, dxp + 2, dyp + 2, 0xD9C9A86A);
                    }
                }
            }
            // ================= LINKS (drawn first, behind nodes) =================
            // Drawn at every zoom for full connectivity detail.
            for (ClientMapData.PoiLink link : data.poiLinks) {
                // Village scope: links touching another village's POIs are hidden.
                if (!poiInScope(link.a()) || !poiInScope(link.b())) continue;
                int ax = apply(wx, link.a().x()), ay = apply(wz, link.a().z());
                int bx = apply(wx, link.b().x()), by = apply(wz, link.b().z());
                if (!insideLens(mapLeft, mapTop, mapRight, mapBottom, ax, ay, 2)
                        || !insideLens(mapLeft, mapTop, mapRight, mapBottom, bx, by, 2)) continue;
                if (Math.min(ax, bx) < mapLeft - 50 || Math.max(ax, bx) > mapRight + 50) continue;
                if (Math.min(ay, by) < mapTop - 50 || Math.max(ay, by) > mapBottom + 50) continue;
                int color = link.dist() <= 32 ? 0xFF7CFC5A : 0xFFffd447;
                drawLine(canvas, ax, ay, bx, by, color);
                if (link.dist() > 32) drawLine(canvas, ax, ay, bx, by, 0x30ffd447);
            }
            // ================= BELL RINGS =================
            // 48-block radius ring around EACH individual bell (not the cluster
            // centroid). Segment count capped at 48/ring in RenderCostModel.
            for (RegionView cl : regionsView) {
                if (cl.bells() <= 0) continue;
                for (MapPayload.PoiRecord m : cl.members) {
                    if (!m.type().startsWith("bell")) continue;
                    int sx = apply(wx, m.x()), sy = apply(wz, m.z());
                    int r = (int) (48 * scale);
                    if (!insideLens(mapLeft, mapTop, mapRight, mapBottom, sx, sy, r)) continue;
                    drawRing(canvas, sx, sy, r, 0xD0FFD447);
                }
            }
        }

        // ================= VILLAGE AGGREGATION (zoomed out) =================
        if (villageAgg && !focusMode) {
            renderVillageDots(canvas, data, mapLeft, mapTop, mapRight, mapBottom,
                    wx, wz, scale, geometry, text);
        }

        // ================= INDIVIDUAL POI DOTS (only when not village-aggregated) =================
        if (!villageAgg && !focusMode) {
            boolean showIndividualLabels = zoom > ZOOM_LABELS;
            for (RegionView cl : regionsView) {
                for (MapPayload.PoiRecord m : cl.members) {
                    int sx = apply(wx, m.x()), sy = apply(wz, m.z());
                    if (!insideLens(mapLeft, mapTop, mapRight, mapBottom, sx, sy, 4)) continue;
                    int dotR = 3;
                    if (geometry) {
                        int mcol = poiColor(m);
                        double ga = 1.0;
                        if (selV >= 0 && selV < data.villagers.size()) {
                            MapPayload.VillagerRecord sv = data.villagers.get(selV);
                            boolean nearBed = sv.bedX() != null
                                    && Math.abs(sv.bedX() - m.x()) < 1.5 && Math.abs(sv.bedZ() - m.z()) < 1.5;
                            boolean nearJob = sv.jobX() != null
                                    && Math.abs(sv.jobX() - m.x()) < 1.5 && Math.abs(sv.jobZ() - m.z()) < 1.5;
                            if (!nearBed && !nearJob) ga = 0.22;
                        }
                        // Fixed dot size at every zoom: radius 2 fill + black border.
                        drawFilledCircle(canvas, sx, sy, dotR, applyAlpha(mcol, ga));
                        drawCircleOutline(canvas, sx, sy, dotR, applyAlpha(0xFF000000, ga));
                    }
                    if (text && showIndividualLabels) {
                        String label = labelShort(m, claimantFor(data, m));
                        textWithBorder(canvas, clientFont(), label, sx + dotR + 7, sy - 1, 0xFFFFFFFF);
                    }
                }
            }
        }

        // ================= GROUP LABELS (mid-zoom only, in-scope village) =================
        // Far zoom-out (villageAgg) keeps the clean dot + village name only.
        // At mid zoom the scoped village's group names return — name only,
        // subtle, centered on each group (user 2026-12-14: names missing).
        // regionsView is scope-filtered, so no other village's groups appear.
        if (!villageAgg && !focusMode && zoom <= ZOOM_LABELS && text && ModSettings.get().groupLabels()) {
            for (RegionView cl : regionsView) {
                int sx = apply(wx, cl.region().centerX()), sy = apply(wz, cl.region().centerZ());
                if (!insideLens(mapLeft, mapTop, mapRight, mapBottom, sx, sy, 12)) continue;
                String label = data.regionName(cl.region().id(), cl.region().name());
                if (label == null || label.isEmpty()) continue;
                Font gf = clientFont();
                int cw = gf.width(label), ch = 10;
                int clx = sx - cw / 2, cly = sy - 8;
                if (labelFits(clx, cly, cw, ch)) {
                    textWithBorder(canvas, gf, label, clx, cly, 0xFFD8C9A0);
                    registerLabel(clx, cly, cw, ch);
                }
            }
        }
        // ================= GROUP / CLUSTER LABELS: intentionally NONE on the map =================
        // User requirement 2026-12-13: group names plastered over a village look
        // ugly ("showing the group names for torta ville west is kinda ugly").
        // At village zoom the village dot + village name (renderVillageDots) is
        // the clean central label; groups are managed in the Areas tab sidebar,
        // never labeled on the map at any zoom. Selected-group highlights still
        // show via the selection ring below.

        // ================= VILLAGERS =================
        double maxCommute = 0;
        MapPayload.VillagerRecord maxVil = null;
        for (var v : data.villagers) if (v.commuteDist() > maxCommute) { maxCommute = v.commuteDist(); maxVil = v; }
        // Individual villager dots only when zoomed in enough that they won't pile up.
        boolean showVillagers = zoom > ZOOM_LABELS && !focusMode;
        if (showVillagers) {
            for (int vi = 0; vi < data.villagers.size(); vi++) {
                var v = data.villagers.get(vi);
                // Village scope: villager dots only for the current village.
                if (scope.hasVillage()
                        && !villagersToShow(data).contains(v)) continue;
                int sx = apply(wx, v.x()), sy = apply(wz, v.z());
                if (!insideLens(mapLeft, mapTop, mapRight, mapBottom, sx, sy, 4)) continue;
                boolean isMax = v == maxVil;
                boolean isSelected = vi == selV;
                int vcolor = villagerColor(isSelected, isMax);
                if (geometry) {
                    drawFilledCircle(canvas, sx, sy, 3, vcolor);
                    drawCircleOutline(canvas, sx, sy, 3, 0xFF000000);
                }
                if (text && (isSelected || isMax || zoom > ZOOM_LABELS)) {
                    String prof = data.villagerName(v);
                    if (prof == null || prof.isEmpty()) prof = v.profession();
                    prof = prof.substring(0, Math.min(10, prof.length()));
                    // Label color stays consistent regardless of selection (only the dot/ring
                    // indicates selection). Green = villager, red = farthest commute.
                    int labelColor = isMax ? 0xFFFF2020 : 0xFF00FF00;
                    textWithBorder(canvas, clientFont(), prof, sx + 7, sy - 4, labelColor);
                }
            }
        }

        // ================= FOCUS MODE: selected villager/POI + their bed + jobsite =================
        // When a villager (or a POI claimed by a villager) is selected, draw only that
        // villager, their claimed bed and jobsite, plus connecting edges, so the user can
        // drill into a single villager's routine. Text labels identify each node.
        if (focusMode) {
            MapPayload.VillagerRecord fv = null;
            MapPayload.PoiRecord fpoi = null;
            if (selV >= 0 && selV < data.villagers.size()) {
                fv = data.villagers.get(selV);
            } else if (selP >= 0 && selP < data.uniquePois.size()) {
                fpoi = data.uniquePois.get(selP);
                fv = claimingVillager(data, fpoi);
            }
            if (geometry) {
                if (fv != null) {
                    int vx = apply(wx, fv.x()), vz = apply(wz, fv.z());
                    drawFilledCircle(canvas, vx, vz, 3, 0xFF00FF00);   // villager
                    drawCircleOutline(canvas, vx, vz, 3, 0xFF000000);
                    if (fv.bedX() != null) {
                        int bX = apply(wx, fv.bedX()), bZ = apply(wz, fv.bedZ());
                        drawFilledCircle(canvas, bX, bZ, 2, 0xFF5AB0FF); // bed
                        drawCircleOutline(canvas, bX, bZ, 2, 0xFF000000);
                        drawLine(canvas, vx, vz, bX, bZ, 0xFF5AB0FF);   // villager -> bed
                    }
                    if (fv.jobX() != null) {
                        int jX = apply(wx, fv.jobX()), jZ = apply(wz, fv.jobZ());
                        drawFilledCircle(canvas, jX, jZ, 2, 0xFFE0A860); // jobsite
                        drawCircleOutline(canvas, jX, jZ, 2, 0xFF000000);
                        drawLine(canvas, vx, vz, jX, jZ, 0xFFE0A860);   // villager -> jobsite
                    }
                    if (fpoi != null) {
                        int px = apply(wx, fpoi.x()), pz = apply(wz, fpoi.z());
                        drawLine(canvas, vx, vz, px, pz, 0xFFFFFFFF);   // villager -> selected POI
                    }
                } else if (fpoi != null) {
                    int px = apply(wx, fpoi.x()), pz = apply(wz, fpoi.z());
                    drawFilledCircle(canvas, px, pz, 3, poiColor(fpoi));
                    drawCircleOutline(canvas, px, pz, 3, 0xFF000000);
                }
            }
            if (text) {
                if (fv != null) {
                    int vx = apply(wx, fv.x()), vz = apply(wz, fv.z());
                    String vn = data.villagerName(fv);
                    textWithBorder(canvas, clientFont(), vn, vx + 6, vz - 6, 0xFF00FF00);
                    if (fv.bedX() != null) {
                        int bX = apply(wx, fv.bedX()), bZ = apply(wz, fv.bedZ());
                        textWithBorder(canvas, clientFont(), "Bed", bX + 6, bZ - 5, 0xFF5AB0FF);
                    }
                    if (fv.jobX() != null) {
                        int jX = apply(wx, fv.jobX()), jZ = apply(wz, fv.jobZ());
                        textWithBorder(canvas, clientFont(), "Job site", jX + 6, jZ - 5, 0xFFE0A860);
                    }
                } else if (fpoi != null) {
                    int px = apply(wx, fpoi.x()), pz = apply(wz, fpoi.z());
                    String lbl = labelShort(fpoi, claimantFor(data, fpoi));
                    textWithBorder(canvas, clientFont(), lbl, px + 6, pz + 4, 0xFFFFFFFF);
                }
            }
        }

        // ================= SELECTION HIGHLIGHT (obvious on-map indicator) =================
        // A bright ring around whatever is currently selected, so it is always clear
        // which POI / villager / group the popup refers to.
        if (geometry) {
            // Pulsing outer ring (phase from wall clock) around the steady ring,
            // so the eye lands on the selection instantly.
            int pulse = 8 + (int) ((System.currentTimeMillis() / 140) % 5);
            if (selP >= 0 && selP < data.uniquePois.size()) {
                var p = data.uniquePois.get(selP);
                int sx = apply(wx, p.x()), sy = apply(wz, p.z());
                if (insideLens(mapLeft, mapTop, mapRight, mapBottom, sx, sy, pulse)) {
                    drawRing(canvas, sx, sy, 6, 0xFFFFFFFF);
                    drawRing(canvas, sx, sy, pulse, 0x88FFFFFF);
                }
            }
            if (selV >= 0 && selV < data.villagers.size()) {
                var v = data.villagers.get(selV);
                int sx = apply(wx, v.x()), sy = apply(wz, v.z());
                if (insideLens(mapLeft, mapTop, mapRight, mapBottom, sx, sy, pulse)) {
                    drawRing(canvas, sx, sy, 6, 0xFFFFFF00);
                    drawRing(canvas, sx, sy, pulse, 0x88FFFF00);
                }
            }
        }

        // ================= SELECTED VILLAGER COMMUTE LINE (bed -> jobsite) =================
        if (geometry && !focusMode && selV >= 0 && selV < data.villagers.size()) {
            MapPayload.VillagerRecord sv = data.villagers.get(selV);
            if (sv.bedX() != null && sv.jobX() != null) {
                int bX = apply(wx, sv.bedX()), bZ = apply(wz, sv.bedZ());
                int jX = apply(wx, sv.jobX()), jZ = apply(wz, sv.jobZ());
                drawLine(canvas, bX, bZ, jX, jZ, 0xFFFF00FF); // magenta commute line
                canvas.fill(bX - 2, bZ - 2, bX + 3, bZ + 3, 0xFFFFD700); // bed marker
                canvas.fill(jX - 2, jZ - 2, jX + 3, jZ + 3, 0xFFFFD700); // jobsite marker
            }
        }

        // ================= HOME / PLAYER MARKER =================
        if (geometry) {
            int hx = apply(wx, centerX), hy = apply(wz, centerZ);
            canvas.fill(hx - 2, hy - 2, hx + 3, hy + 3, 0xFF00FF00);
        }
    }

    private void renderVillageDots(MapCanvas canvas, ClientMapData data,
                                   int mapLeft, int mapTop, int mapRight, int mapBottom,
                                   ToDoubleFunction<Double> wx, ToDoubleFunction<Double> wz,
                                   double scale, boolean geometry, boolean text) {
        // One dot per actual village using its biome/default name so the village
        // name is visible when zoomed out.
        if (data.villages.isEmpty()) return;
        Font f = clientFont();
        for (int vi = 0; vi < data.villages.size(); vi++) {
            ClientMapData.Village v = data.villages.get(vi);
            int sx = apply(wx, v.cx()), sy = apply(wz, v.cz());
            if (!insideLens(mapLeft, mapTop, mapRight, mapBottom, sx, sy, 10)) continue;
            int r = 2;
            if (geometry) {
                int col = villageColor(v.beds(), v.jobs(), v.bells());
                drawFilledCircle(canvas, sx, sy, r, col);
                drawCircleOutline(canvas, sx, sy, r, 0xFF000000);
            }
            if (text && data.isVillageIdentitySettled()) {
                // Names only once identity is SETTLED (requirement): until then
                // no village label is drawn at all — never a tentative wrong name.
                // LIVE name while editing this village, else committed name.
                String name = (namingMode && namingTargetKind == 1 && namingVillageId == v.id())
                        ? nameBuffer : data.villageName(v);
                // Far zoom out: just the name; closer: name + count summary.
                String label = zoom <= VILLAGE_SUPER_ZOOM ? name
                        : name + " · " + v.pois().size() + " POI · " + v.beds() + "b " + v.jobs() + "j " + v.bells() + "bell";
                int lw = f.width(label);
                int lh = 10;
                int lx = sx - lw / 2, ly = sy - r - 8;
                if (labelFits(lx, ly, lw, lh)) {
                    textWithBorder(canvas, f, label, lx, ly, 0xFFFFFFFF);
                    registerLabel(lx, ly, lw, lh);
                }
            }
        }
    }

    private static int villageColor(int beds, int jobs, int bells) {
        if (bells > 0) return 0xFFFFD700;
        if (beds > 0) return 0xFF5AB0FF;
        if (jobs > 0) return 0xFFE0A860;
        return 0xFF999999;
    }

    // Villagers shown in the Villagers tab: only the CURRENT village's villagers
    // (the village nearest the player / containing the used block), not nearby villages.
    /** Villagers matching the sidebar search (name or profession). Display-only:
     *  selection indices always refer to the canonical data.villagers list. */
    private List<MapPayload.VillagerRecord> filteredVillagers(ClientMapData data) {
        List<MapPayload.VillagerRecord> out = new ArrayList<>();
        for (var v : villagersToShow(data)) {
            String nm = data.villagerName(v);
            if (matchesSearch(nm, searchFilter) || matchesSearch(v.profession(), searchFilter)) out.add(v);
        }
        return out;
    }

    /** In-scope groups matching the sidebar search. */
    private List<RegionView> filteredRegions(ClientMapData data) {
        List<RegionView> out = new ArrayList<>();
        for (var rv : regionsView) {
            String nm = data.regionName(rv.region().id(), rv.region().name());
            if (matchesSearch(nm, searchFilter) || matchesSearch(rv.region().name(), searchFilter)) out.add(rv);
        }
        return out;
    }

    private List<MapPayload.VillagerRecord> villagersToShow(ClientMapData data) {
        ClientMapData.Village cur = currentVillage(data);
        if (cur == null) return data.villagers;
        return cur.villagers();
    }

    /**
     * The current village — ANCHORED to the Town Map block this map session was
     * opened from (requirement): pinned by stable village id, so scrolling,
     * panning, centroid drift, and payload rebuilds can NEVER change which
     * village is shown. Only explicit selection re-pins it.
     */
    private ClientMapData.Village currentVillage(ClientMapData data) {
        if (data.villages.isEmpty()) return null;
        // REQUIREMENT: never resolve (or display) a possibly-wrong village.
        // Until the computed village set is SETTLED (stable across syncs),
        // there is NO current village — the UI shows Loading instead.
        if (!data.isVillageIdentitySettled()) return null;
        // Anchor point: the clicked block if set, else the player (legacy opens).
        double ax, az;
        if (data.hasOpenAnchor) {
            ax = data.openAnchorX; az = data.openAnchorZ;
        } else {
            Minecraft client = Minecraft.getInstance();
            ax = client.player != null ? client.player.getX() : 0;
            az = client.player != null ? client.player.getZ() : 0;
        }
        ClientMapData.Village v = data.resolveCurrentVillage(
                data.villages, data.pinnedVillageUuid, data.pinnedRegionUuid, ax, az);
        if (v != null) {
            var rec = data.storedRecordFor(v);
            java.util.UUID recId = rec != null ? rec.id() : null;
            if (!data.anchorLatched) {
                // FIRST resolution this session: latch the pin permanently.
                // While chunks stream in, the anchor's nearest stored record
                // changes 2–3 times (09:54:49 Savanna → Village 2 → torta
                // ville); re-pinning on drift is the reported flip. The latch
                // was the missing invariant in both previous fixes.
                data.pinnedVillageUuid = recId;
                data.pinnedRegionUuid = null;
                data.anchorLatched = true;
                Log.event("[WorldMap][village] PINNED (latched) current village uuid=" + recId
                        + " name='" + data.villageName(v) + "' anchor=" + Math.round(ax)
                        + "," + Math.round(az));
            } else if (data.pinnedVillageUuid != null && recId != null
                    && !recId.equals(data.pinnedVillageUuid)) {
                // Latched pin's village vanished (split/merge): resolveCurrentVillage
                // already fell back via the anchor; re-latch to the fallback.
                data.pinnedVillageUuid = recId;
                Log.event("[WorldMap][village] PINNED village vanished; re-latched uuid=" + recId
                        + " name='" + data.villageName(v) + "'");
            }
        }
        return v;
    }

    /** Pin the current village to the village at a list index (explicit selection). */
    private void pinVillageAt(ClientMapData data, int villageIndex) {
        if (villageIndex >= 0 && villageIndex < data.villages.size()) {
            var v = data.villages.get(villageIndex);
            var rec = data.storedRecordFor(v);
            data.pinnedVillageUuid = rec != null ? rec.id() : null;
            data.pinnedRegionUuid = null;
            data.anchorLatched = true; // explicit selection is a latch too
            data.selectedVillageId = villageIndex;
            // Re-pinning to another village moves the scope: drop everything
            // selected/armed for the previous village (refreshVillageScope
            // runs next frame and clears again on the id change).
        }
    }

    private List<MapPayload.PoiRecord> filterPoisByTab(List<MapPayload.PoiRecord> all) {
        List<MapPayload.PoiRecord> result = new ArrayList<>();
        if (poiTab == TAB_AREAS) {
            for (var p : all) {
                if (p.type().startsWith("bed") && p.claimed() == 1) result.add(p);
                else if (p.type().startsWith("job") && p.claimed() == 1) result.add(p);
                else if (p.type().startsWith("bell")) result.add(p);
            }
        } else {
            result.addAll(all);
        }
        return result;
    }

    // ---- Selection popup: center-bottom, above the zoom/x,y pane ----
    // Neutral gray theme (no yellow) so it stands apart from map details.
    /** Popup dimensions (base pixels, scaled by uiScale at render time). */
    private static final int POPUP_W = MapLayout.DOCK_W, POPUP_H = MapLayout.DOCK_H; // GUI px dock
    private static final int POPUP_BTN_W = 24, POPUP_BTN_H = 20; // icon buttons (tooltips name them)

    /** Screen-space rect of the popup this frame (center-bottom, above the bottom pane). */
    /** Dock width: preferred 360*scale, never wider than the map panel minus margins. */
    private MapLayout.Computed currentLayout() {
        return layout != null ? layout : MapLayout.compute(screenW, screenH, sidebarOpen);
    }

    private int popupW() { return MapLayout.dockWidth(currentLayout()); }

    private int popupX() { return MapLayout.dockX(currentLayout()); }
    private int popupY() { return MapLayout.dockY(currentLayout()); }
    // Close button inside the ACTUAL (possibly clamped) dock width — the old
    // math used the unclamped design width and could stick out at small spans.
    private int popupBtnX() { return MapLayout.dockCloseX(currentLayout(), popupBtnW()); }
    private int popupBtnY() { return popupY() + Math.round(8 * uiScale); }
    private int popupBtnW() { return SlimIconButton.faceSize(uiScale); }
    private int popupBtnH() { return popupBtnW(); }

    /** Slim 18px slot-style icon button (replaces bulky 24x20 VanillaButton icons). */
    private SlimIconButton slimBtn(int x, int y, SlimIconButton.Glyph glyph) {
        return new SlimIconButton(x, y, popupBtnW(), glyph);
    }

    /** Sidebar row pitch (shared by Areas/Villagers tabs + SidebarLayout). */
    private int rowPitch() {
        return Math.max(10, Math.round(12 * uiScale)) + Math.max(1, Math.round(1 * uiScale));
    }

    /** Small parchment tooltip chip at the cursor (icon-button labels). */
    private void drawHoverTip(String text) {
        int tw = textW(text);
        int tx = Math.min(hoverMouseX + 10, screenW - tw - 12);
        int ty = Math.max(2, hoverMouseY - 18);
        canvas2.fill(tx - 4, ty - 3, tx + tw + 6, ty + 11, 0xE8EAD9B8);
        canvas2.outline(tx - 4, ty - 3, tx + tw + 6, ty + 11, UiTheme.PANEL_BORDER);
        canvas2.text(clientFont(), text, tx, ty, UiTheme.TEXT_ON_PANEL, false);
    }

    private MapCanvas canvas2;

    /** Map furniture (redesign): village nameplate + compass top-left, scale bar
     *  bottom-left. Axis labels hug the bottom/left INSIDE edges, so furniture
     *  sits in the corners ABOVE/INSIDE them with its own backing chips —
     *  the old bottom-right scale bar collided with the Z-axis labels. */
    private void renderMapFurniture(MapCanvas canvas, int mapLeft, int mapTop, int mapRight, int mapBottom) {
        ClientMapData data = BensVillagersMod.CLIENT_DATA;
        int pad = Math.round(8 * uiScale);
        // --- Village nameplate (display-only; editing stays in the sidebar header) ---
        ClientMapData.Village cur = (data != null && !data.villages.isEmpty()) ? currentVillage(data) : null;
        {
            // The village card: bell glyph, name (or Loading… until settled —
            // never a guessed name), villager count, and the Edit button.
            boolean settled = cur != null;
            String vname = settled ? data.villageName(cur) : "Loading…";
            String sub = settled ? cur.villagers().size() + " villagers · " + cur.pois().size() + " POI"
                    : "settling village identity…";
            if (namingMode && namingTargetKind == 1 && settled && namingVillageId == cur.id()) vname = nameBuffer;
            int editW = settled ? popupBtnW() : 0;
            int tw = textW(vname) + Math.round(6 * uiScale) + textW(sub);
            int pw = tw + Math.round(26 * uiScale) + editW + Math.round(12 * uiScale);
            int ph = Math.max(18, Math.round(22 * uiScale));
            int px = mapLeft + pad, py = mapTop + pad;
            // Keep the card inside the lens area on narrow panels.
            pw = Math.min(pw, mapRight - mapLeft - pad * 2);
            canvas.fill(px + 2, py + 2, px + pw + 2, py + ph + 2, 0x66000000);
            new VanillaPanel(px, py, pw, ph).render(canvas, clientFont(), false);
            int icon = Math.max(10, Math.round(13 * uiScale));
            int ty1 = py + (ph - Math.round(9 * sidebarTextScale)) / 2 + 1;
            UiIcons.drawBell(canvas, px + Math.round(6 * uiScale), py + (ph - icon) / 2, icon, UiTheme.ACCENT_DARK);
            canvas.textScaled(clientFont(), vname, px + Math.round(24 * uiScale), ty1,
                    UiTheme.TEXT_ON_PANEL, false, sidebarTextScale);
            canvas.textScaled(clientFont(), sub, px + Math.round(24 * uiScale) + textW(vname) + Math.round(6 * uiScale), ty1,
                    UiTheme.TEXT_MUTED, false, sidebarTextScale);
            if (settled) {
                int eh = editW;
                int ex = px + pw - editW - Math.round(4 * uiScale);
                int ey = py + (ph - eh) / 2;
                boolean veHover = hoverMouseX >= ex && hoverMouseX < ex + editW
                        && hoverMouseY >= ey && hoverMouseY < ey + eh;
                slimBtn(ex, ey, UiIcons::drawPencil).render(canvas, clientFont(), veHover);
                if (veHover) drawHoverTip("Rename village");
                veX = ex; veY = ey; veW = editW; veH = eh;
                veVillageIdx = data.villages.indexOf(cur);
                vilEditVisible = true;
            } else {
                vilEditVisible = false;
            }
        }
        // --- Compass: ring + N tick, top-right ---
        int cr = Math.max(10, Math.round(14 * uiScale));
        int cxp = mapRight - pad - cr, cyp = mapTop + pad + cr;
        drawCircleOutline(canvas, cxp, cyp, cr, 0xB0EAD9B8);
        canvas.fill(cxp - 1, cyp - cr, cxp + 2, cyp - cr / 2, UiTheme.ACCENT);
        canvas.fill(cxp - 1, cyp + cr / 2, cxp + 2, cyp + cr, 0x80EAD9B8);
        canvas.text(clientFont(), "N", cxp - 3, cyp - cr - 9, 0xFFFFFFFF, true);
        // --- Scale bar: bottom-left, above the X-axis label row ---
        int[] nice = {100, 48, 20, 10, 5};
        int blocks = 10;
        for (int n : nice) { if (n * zoom <= 150 && n * zoom >= 24) { blocks = n; break; } }
        int bwPx = Math.max(8, (int) Math.round(blocks * zoom));
        int bx1 = mapLeft + pad;
        int by2 = mapBottom - pad - Math.round(18 * uiScale);
        if (selectedVillagerIndex >= 0 || selectedPoiIndex >= 0 || selectedRegionIndex >= 0) {
            by2 -= Math.round(POPUP_H * uiScale) + Math.round(26 * uiScale); // clear the dock
        }
        String label = blocks + " blocks";
        int lw = clientFont().width(label);
        int chipW = Math.max(bwPx, lw) + Math.round(12 * uiScale);
        int chipH = Math.round(16 * uiScale);
        canvas.fill(bx1 + 2, by2 - chipH + 2, bx1 + chipW + 2, by2 + 2, 0x66000000);
        canvas.fill(bx1, by2 - chipH, bx1 + chipW, by2, 0xA02A2118);
        canvas.outline(bx1, by2 - chipH, bx1 + chipW, by2, UiTheme.PANEL_BORDER_DARK);
        int barY = by2 - Math.round(11 * uiScale);
        canvas.fill(bx1 + 6, barY, bx1 + 6 + bwPx, barY + 2, 0xFFF5EAD0);
        canvas.fill(bx1 + 6, barY - 2, bx1 + 7, barY + 4, 0xFFF5EAD0);
        canvas.fill(bx1 + 6 + bwPx - 1, barY - 2, bx1 + 6 + bwPx, barY + 4, 0xFFF5EAD0);
        canvas.text(clientFont(), label, bx1 + 6 + (bwPx - lw) / 2, barY + 3, 0xFFF5EAD0, false);
        // Cursor coords + zoom ride the same chip chip (user 2026-12-15: no
        // separate bottom popup). Chip widens to fit: scale bar, then coords.
        {
            boolean overMap2 = hoverMouseX >= mapLeft && hoverMouseX < mapRight
                    && hoverMouseY >= mapTop && hoverMouseY < mapBottom;
            double hhx = centerX + (hoverMouseX - uiCx) / zoom;
            double hhz = centerZ + (hoverMouseY - uiCy) / zoom;
            String coordTxt = overMap2
                    ? String.format("x %d · z %d", (int) hhx, (int) hhz)
                    : String.format("x %d · z %d (home)", (int) centerX, (int) centerZ);
            String zoomTxt = String.format("%.1fx", zoom);
            int cw2 = clientFont().width(coordTxt) + clientFont().width(zoomTxt) + Math.round(52 * uiScale);
            int chipX2 = bx1 + chipW + Math.round(6 * uiScale);
            if (chipX2 + cw2 < mapRight - pad) {
                canvas.fill(chipX2, by2 - chipH, chipX2 + cw2, by2, 0xA02A2118);
                canvas.outline(chipX2, by2 - chipH, chipX2 + cw2, by2, UiTheme.PANEL_BORDER_DARK);
                canvas.text(clientFont(), coordTxt, chipX2 + Math.round(6 * uiScale), barY + 3, 0xFFF5EAD0, false);
                int zx = chipX2 + cw2 - clientFont().width(zoomTxt) - Math.round(6 * uiScale);
                canvas.text(clientFont(), zoomTxt, zx, barY + 3, UiTheme.ACCENT, false);
            }
        }
    }

    /**
     * Placement ghost (vanilla affordance, replaces the old text hint bar):
     * while placement/move is armed, a translucent disc previewing the
     * region's footprint follows the cursor — accent when the spot is
     * legal (inside the current village), danger when it is not. The disc
     * is chord-clipped to the lens so it never leaves the telescope.
     */
    private void renderPlacementGhost(MapCanvas canvas, ClientMapData data,
                                      int mapLeft, int mapTop, int mapRight, int mapBottom) {
        if (namingMode) return;
        boolean placing = placingNewArea;
        RegionView moveView = null;
        if (!placing && editingRegionId != null) {
            forView:
            for (RegionView rv : regionsView) {
                if (rv.region().id().equals(editingRegionId)) { moveView = rv; break forView; }
            }
        }
        if (!placing && moveView == null) return;
        if (hoverMouseX < mapLeft || hoverMouseX >= mapRight
                || hoverMouseY < mapTop || hoverMouseY >= mapBottom) return;
        double worldRadius = placing ? RegionRecord.DEFAULT_RADIUS
                : moveView.region().radius();
        double wx = centerX + (hoverMouseX - uiCx) / zoom;
        double wz = centerZ + (hoverMouseY - uiCy) / zoom;
        ClientMapData.Village curV = currentVillage(data);
        boolean ok = PlacementGhost.canPlace(wx, wz,
                curV != null ? curV.cx() : 0, curV != null ? curV.cz() : 0,
                curV != null ? curV.radius() : 0, curV != null);
        int discR = PlacementGhost.discRadiusPx(worldRadius, zoom);
        int lensCx = (mapLeft + mapRight) / 2, lensCy = (mapTop + mapBottom) / 2;
        int lensR = Math.min(mapRight - mapLeft, mapBottom - mapTop) / 2 - 6;
        int fill = ok ? 0x38FFD447 : 0x38FF5040;   // translucent accent / danger
        int ring = ok ? UiTheme.ACCENT : 0xFFFF6A5E;
        // Translucent disc, scanline-clipped to BOTH disc and lens chords.
        int y0 = Math.max(mapTop, hoverMouseY - discR), y1 = Math.min(mapBottom - 1, hoverMouseY + discR);
        for (int y = y0; y <= y1; y++) {
            int dy = y - hoverMouseY;
            int discHalf = (int) Math.floor(Math.sqrt(Math.max(0, discR * discR - dy * dy)));
            int lensHalf = PlacementGhost.chordHalfWidth(lensCx, lensCy, lensR, y);
            int half = Math.min(discHalf, lensHalf);
            if (half <= 0) continue;
            canvas.fill(hoverMouseX - half, y, hoverMouseX + half + 1, y + 1, fill);
        }
        // Dashed ring: short arc ticks (drawCircleOutline caps at 48 segments
        // and reads as dots at large radii — ticks stay honest at any size).
        int tick = Math.max(3, discR / 24);
        for (int a = 0; a < 360; a += 18) {
            double rad = Math.toRadians(a);
            int px = hoverMouseX + (int) Math.round(Math.cos(rad) * discR);
            int py = hoverMouseY + (int) Math.round(Math.sin(rad) * discR);
            if (!insideLens(mapLeft, mapTop, mapRight, mapBottom, px, py, 0)) continue;
            canvas.fill(px - 1, py - 1, px + 2, py + 2, ring);
        }
        // Center dot so the exact click point is unambiguous.
        canvas.fill(hoverMouseX - 1, hoverMouseY - 1, hoverMouseX + 2, hoverMouseY + 2,
                ok ? UiTheme.TEXT_ON_PANEL : 0xFFFFE8E0);
    }

    /** Hover tooltip: name of the nearest in-scope POI/villager under the cursor
     *  (screen-space), so mid-zoom exploration identifies things before clicking.
     *  Scope-filtered like everything else. */
    private void renderHoverTooltip(MapCanvas canvas, ClientMapData data, int mapLeft, int mapTop, int mapRight, int mapBottom) {
        if (namingMode || placingNewArea || !ModSettings.get().hoverTooltips()) return;
        if (hoverMouseX < mapLeft || hoverMouseX >= mapRight || hoverMouseY < mapTop || hoverMouseY >= mapBottom) return;
        // Fine crosshair through the cursor (revamp): orients the eye on big maps.
        canvas.fill(mapLeft, hoverMouseY, mapRight, hoverMouseY + 1, 0x26EAD9B8);
        canvas.fill(hoverMouseX, mapTop, hoverMouseX + 1, mapBottom, 0x26EAD9B8);
        double wx = centerX + (hoverMouseX - uiCx) / zoom;
        double wz = centerZ + (hoverMouseY - uiCy) / zoom;
        String label = null;
        double best = 14.0 / zoom; // 14px screen reach, in blocks
        for (var poi : data.uniquePois) {
            if (!poiInScope(poi)) continue;
            double d = Math.hypot(poi.x() - wx, poi.z() - wz);
            if (d < best) { best = d; label = labelShort(poi, claimantFor(data, poi)); }
        }
        if (label != null) {
            int tw = clientFont().width(label);
            int tx = Math.min(hoverMouseX + 12, mapRight - tw - 10);
            int ty = Math.max(mapTop + 2, hoverMouseY - 16);
            canvas.fill(tx - 4, ty - 3, tx + tw + 6, ty + 11, 0xE8EAD9B8);
            canvas.outline(tx - 4, ty - 3, tx + tw + 6, ty + 11, UiTheme.PANEL_BORDER);
            canvas.text(clientFont(), label, tx, ty, UiTheme.TEXT_ON_PANEL, false);
        }
    }

    /** Settings modal: one row per ModSettings toggle; click toggles + persists. */
    private void renderSettingsPanel(MapCanvas canvas) {
        settingsRowButtons.clear();
        int w = Math.round(320 * uiScale), h = Math.round(196 * uiScale) + Math.round(24 * uiScale);
        int x = uiLeft + Math.max(0, (uiRight - uiLeft - w) / 2);
        int y = uiTop + Math.max(0, (uiBottom - uiTop - h) / 2);
        canvas.fill(x + 3, y + 3, x + w + 3, y + h + 3, 0x66000000);
        new VanillaPanel(x, y, w, h).render(canvas, clientFont(), false);
        int pad = Math.round(10 * uiScale);
        sidebarText(canvas, "SETTINGS", x + pad, y + pad, UiTheme.ACCENT_DARK, false);
        sidebarText(canvas, "saved automatically · Esc closes",
                x + pad, y + pad + Math.round(12 * uiScale), UiTheme.TEXT_MUTED, false);
        int rowH = Math.max(16, Math.round(22 * uiScale));
        int ry = y + Math.round(34 * uiScale);
        ModSettings s = ModSettings.get();
        for (int i = 0; i < SETTING_KEYS.length; i++) {
            boolean on = s.valueOf(SETTING_KEYS[i]);
            boolean hov = hoverMouseX >= x + pad && hoverMouseX < x + w - pad
                    && hoverMouseY >= ry && hoverMouseY < ry + rowH;
            new UiListRow(x + pad, ry, w - pad * 2, rowH, SETTING_LABELS[i],
                    null, false, sidebarTextScale).render(canvas, clientFont(), hov);
            String v = on ? "ON" : "OFF";
            int vw = Math.round(clientFont().width(v) * sidebarTextScale);
            int pillW = vw + Math.round(14 * uiScale);
            int pillX = x + w - pad - Math.round(8 * uiScale) - pillW;
            int pillY = ry + Math.max(2, (rowH - Math.round(12 * uiScale)) / 2);
            canvas.fill(pillX, pillY, pillX + pillW, pillY + Math.round(12 * uiScale),
                    on ? UiTheme.ACCENT : UiTheme.INSET_FILL);
            canvas.outline(pillX, pillY, pillX + pillW, pillY + Math.round(12 * uiScale), UiTheme.PANEL_BORDER_DARK);
            canvas.textScaled(clientFont(), v, pillX + Math.round(7 * uiScale), pillY + 2,
                    on ? UiTheme.TEXT_ON_PANEL : UiTheme.TEXT_ON_BUTTON, false, sidebarTextScale);
            settingsRowButtons.add(new PoiButton(x + pad, ry, x + w - pad, ry + rowH, -5000 - i, null));
            ry += rowH + Math.max(2, Math.round(4 * uiScale));
        }
        sidebarText(canvas, "Display preferences are stored on this device only.",
                x + pad, y + h - Math.round(16 * uiScale), UiTheme.TEXT_MUTED, false);
    }

    /**
     * Unified loading experience (2026-12-15): one centered parchment card
     * covering the three waits behind map open — village data arrival,
     * terrain streaming (MP), and identity settlement. Animated bell mark,
     * staged checklist with honest states, monotonic progress bar (never
     * retreats). Replaces the old bottom chip + bare "Loading…" nameplate.
     * Never shows a village name — that stays gated by the settle latch.
     */
    private void renderLoadingOverlay(MapCanvas canvas, ClientMapData data, int mapLeft, int mapTop, int mapRight, int mapBottom) {
        boolean settled = data.isVillageIdentitySettled();
        double coverage = terrainCoverage;
        if (settled && coverage >= 0.98) { loadProgressShown = 1.0; return; }
        boolean hasData = data.villageCount() > 0;
        double target = 0.15 * (hasData ? 1 : 0) + 0.45 * coverage + 0.40 * data.settleProgress();
        if (target > loadProgressShown) loadProgressShown += (target - loadProgressShown) * 0.25;
        if (loadProgressShown < 0.02) loadProgressShown = Math.min(target, 0.02);

        // Dim the map behind the card (panel-local, sidebar stays readable).
        canvas.fill(mapLeft, mapTop, mapRight, mapBottom, 0x59000000);
        int w = Math.min(Math.round(360 * uiScale), mapRight - mapLeft - Math.round(24 * uiScale));
        int h = Math.round(148 * uiScale);
        int x = mapLeft + Math.max(0, (mapRight - mapLeft - w) / 2);
        int y = mapTop + Math.max(0, (mapBottom - mapTop - h) / 2);
        canvas.fill(x + 3, y + 3, x + w + 3, y + h + 3, 0x66000000);
        new VanillaPanel(x, y, w, h).render(canvas, clientFont(), false);
        int pad = Math.round(14 * uiScale);
        long nowMs = System.currentTimeMillis();
        // Bobbing bell mark + animated ellipsis.
        int icon = Math.max(16, Math.round(22 * uiScale));
        int bob = (int) Math.round(Math.sin(nowMs / 280.0) * 2 * uiScale);
        UiIcons.drawBell(canvas, x + pad, y + pad + bob, icon, UiTheme.ACCENT_DARK);
        int dots = (int) ((nowMs / 400) % 4);
        String title = "Loading" + ".".repeat(dots);
        canvas.textScaled(clientFont(), title, x + pad + icon + Math.round(8 * uiScale), y + pad + 2,
                UiTheme.TEXT_ON_PANEL, false, sidebarTextScale);
        // (No prose subtitle — the stage squares + bar carry the state.)
        // Stage rows with drawn status squares (filled = done, outline = pending).
        String[] stages = {
                hasData ? "Village data received" : "Waiting for village data…",
                "Terrain " + (coverage >= 0.98 ? "(ready)" : Math.round(coverage * 100) + "%"),
                settled ? "Village confirmed" : "Confirming village…"
        };
        boolean[] done = {hasData, coverage >= 0.98, settled};
        int sy = y + Math.round(48 * uiScale);
        for (int i = 0; i < stages.length; i++) {
            int box = Math.max(7, Math.round(9 * uiScale));
            if (done[i]) canvas.fill(x + pad, sy, x + pad + box, sy + box, UiTheme.ACCENT_DARK);
            else canvas.outline(x + pad, sy, x + pad + box, sy + box, UiTheme.PANEL_BORDER_DARK);
            canvas.textScaled(clientFont(), stages[i], x + pad + box + Math.round(8 * uiScale), sy - 1,
                    done[i] ? UiTheme.TEXT_ON_PANEL : UiTheme.TEXT_MUTED, false, sidebarTextScale);
            sy += Math.round(20 * uiScale);
        }
        // Progress bar (monotonic): inset track + brass fill.
        int barW = w - pad * 2;
        int barY = y + h - Math.round(26 * uiScale);
        canvas.fill(x + pad, barY, x + pad + barW, barY + Math.round(8 * uiScale), UiTheme.INSET_FILL);
        canvas.outline(x + pad, barY, x + pad + barW, barY + Math.round(8 * uiScale), UiTheme.PANEL_BORDER_DARK);
        int fillW = (int) Math.round(barW * Math.max(0.0, Math.min(1.0, loadProgressShown)));
        if (fillW > 0) canvas.fill(x + pad + 1, barY + 1, x + pad + fillW - 1, barY + Math.round(8 * uiScale) - 1, UiTheme.ACCENT_DARK);
    }

    /** One-line transient feedback (the flash pill), 1.6s default. */
    private void flash(String msg) {
        flashMsg = msg;
        flashUntil = System.currentTimeMillis() + 1600;
    }

    /** Case-insensitive substring match used by the sidebar search filter. */
    static boolean matchesSearch(String text, String filter) {
        if (filter == null || filter.isEmpty()) return true;
        return text != null && text.toLowerCase(java.util.Locale.ROOT)
                .contains(filter.toLowerCase(java.util.Locale.ROOT));
    }

    private void renderSelectedVillagerPopup(MapCanvas canvas, ClientMapData data, int screenW, int screenH) {
        int x = popupX(), y = popupY();
        int w = popupW(), h = Math.round(POPUP_H * uiScale);
        // Parchment panel archetype (1.0.0 warm theme).
        new VanillaPanel(x, y, w, h).render(canvas, clientFont(), false);

        if (selectedVillagerIndex >= 0) {
            MapPayload.VillagerRecord v = data.villagers.get(selectedVillagerIndex);
            // LIVE name while editing (buffer), else committed name.
            String vilName = (namingMode && namingTargetKind == 2 && namingVillagerUuid != null
                    && namingVillagerUuid.equals(v.uuid()))
                    ? nameBuffer : data.villagerName(v);
            canvas.textScaled(clientFont(), vilName, x + 6, y + Math.round(14 * uiScale), UiTheme.TEXT_ON_PANEL, false, sidebarTextScale);
            String prof = data.villagerName(v);
            if (prof == null || prof.isEmpty()) prof = v.profession();
            // Villagers always have a HOME memory in MC, so bedX() is never null — check
            // for an actual claimed BED/JOB POI instead so "no bed"/"no jobsite" shows correctly.
            boolean hasBed = villagerHasClaimedPoi(data, v, "bed");
            boolean hasJob = villagerHasClaimedPoi(data, v, "job");
            String bedStr = hasBed ? prof + "'s bed" : "no bed";
            String jobStr = hasJob ? prof + "'s jobsite" : "no jobsite";
            canvas.textScaled(clientFont(), bedStr + " · " + jobStr,
                    x + 6 + textW(vilName) + Math.round(8 * uiScale), y + Math.round(14 * uiScale),
                    UiTheme.TEXT_MUTED, false, sidebarTextScale);
            // Rename button: right side of the dock, vertically centered.
            int bw = popupBtnW(), bh = popupBtnH();
            int bx = x + w - bw - Math.round(8 * uiScale), by = y + (h - bh) / 2;
            rbX = bx; rbY = by; rbW = bw; rbH = bh; // store for hit-test / hover
            boolean rbHover = hoverMouseX >= bx && hoverMouseX < bx + bw
                    && hoverMouseY >= by && hoverMouseY < by + bh;
            slimBtn(bx, by, UiIcons::drawPencil).render(canvas, clientFont(), rbHover);
            if (rbHover) drawHoverTip("Rename villager");
            renameBtnVisible = true; renameBtnKind = 2; renameBtnIndex = selectedVillagerIndex;
        } else if (selectedRegionIndex >= 0) {
            RegionView c = regionsView.get(selectedRegionIndex);
            UUID ckey = c.region().id();
            String gname = (namingMode && namingTargetKind == 3 && namingRegionId != null
                    && namingRegionId.equals(ckey)) ? nameBuffer : data.regionName(ckey, c.region().name());
            canvas.textScaled(clientFont(), gname, x + 6, y + Math.round(14 * uiScale), UiTheme.TEXT_ON_PANEL, false, sidebarTextScale);
            canvas.textScaled(clientFont(), c.size() + " POI · " + c.beds() + "b " + c.jobs() + "j " + c.bells() + "bell",
                    x + 6 + textW(gname) + Math.round(8 * uiScale), y + Math.round(14 * uiScale),
                    UiTheme.TEXT_MUTED, false, sidebarTextScale);
            // Dock button row (bottom-right, left-to-right): Rename · Move · Delete.
            int bw = popupBtnW(), bh = popupBtnH();
            int gap = Math.round(4 * uiScale);
            int rowY = y + h - bh - Math.round(6 * uiScale);
            int rightEdge = x + w - Math.round(8 * uiScale) - Math.round(16 * uiScale); // room for ✕ corner
            boolean deleteArmed = deleteArmId != null && deleteArmId.equals(ckey)
                    && System.currentTimeMillis() < deleteArmUntil;
            int dbX0 = rightEdge - bw;
            boolean dbHover = hoverMouseX >= dbX0 && hoverMouseX < dbX0 + bw
                    && hoverMouseY >= rowY && hoverMouseY < rowY + bh;
            // Armed = the button itself pulses danger (hovered face blinking
            // via the render clock); no "Sure?" text babysitting.
            boolean deletePulse = deleteArmed && (System.currentTimeMillis() / 350) % 2 == 0;
            slimBtn(dbX0, rowY, UiIcons::drawTrash).asDanger().asActive(deletePulse)
                    .render(canvas, clientFont(), dbHover);
            if (dbHover) drawHoverTip(deleteArmed ? "Delete group — click again" : "Delete group");
            dbX = dbX0; this.dbY = rowY; dbW = bw; dbH = bh;
            int mbX0 = dbX0 - gap - bw;
            boolean mbHover = hoverMouseX >= mbX0 && hoverMouseX < mbX0 + bw
                    && hoverMouseY >= rowY && hoverMouseY < rowY + bh;
            slimBtn(mbX0, rowY, UiIcons::drawMove).asActive(editingRegionId != null)
                    .render(canvas, clientFont(), mbHover);
            if (mbHover) drawHoverTip("Move group");
            mbX = mbX0; this.mbY = rowY; mbW = bw; mbH = bh;
            int bx = mbX0 - gap - bw;
            rbX = bx; rbY = rowY; rbW = bw; rbH = bh;
            boolean rbHover = hoverMouseX >= bx && hoverMouseX < bx + bw
                    && hoverMouseY >= rowY && hoverMouseY < rowY + bh;
            slimBtn(bx, rowY, UiIcons::drawPencil).render(canvas, clientFont(), rbHover);
            if (rbHover) drawHoverTip("Rename group");
            renameBtnVisible = true; renameBtnKind = 3; renameBtnIndex = selectedRegionIndex;
        } else if (selectedPoiIndex >= 0) {
            MapPayload.PoiRecord p = data.uniquePois.get(selectedPoiIndex);
            canvas.textScaled(clientFont(), "POI SELECTED", x + 6, y + Math.round(6 * uiScale), UiTheme.ACCENT_DARK, false, sidebarTextScale);
            int ci = regionIndexForPoi(data, p);
            String groupStr = ci >= 0
                    ? "  ·  group: " + data.regionName(
                            regionsView.get(ci).region().id(),
                            regionsView.get(ci).region().name())
                    : "  ·  no group";
            String claimant = claimantFor(data, p);
            canvas.textScaled(clientFont(), labelShort(p, claimant) + groupStr, x + 6, y + Math.round(8 * uiScale), UiTheme.TEXT_ON_PANEL, false, sidebarTextScale);
            String claimStr = claimant != null
                    ? "claimed by " + claimant + " (" + p.type() + ")"
                    : (p.claimed() == 1 ? "claimed (" + p.type() + ")" : "unclaimed " + p.type());
            canvas.textScaled(clientFont(), claimStr + "  ·  x " + Math.round(p.x()) + ", z " + Math.round(p.z()),
                    x + 6, y + Math.round(22 * uiScale), UiTheme.TEXT_MUTED, false, sidebarTextScale);
            renameBtnVisible = false;
        } else {
            canvas.textScaled(clientFont(), "SELECTION", x + 6, y + Math.round(6 * uiScale), UiTheme.TEXT_ON_PANEL, false, sidebarTextScale);
            canvas.textScaled(clientFont(), "Click a POI or villager to view details here", x + 6, y + Math.round(20 * uiScale), UiTheme.TEXT_MUTED, false, sidebarTextScale);
            renameBtnVisible = false;
        }
        // Close (×) button — bottom-right of the popup, clears the current selection.
        boolean hasSel = selectedVillagerIndex >= 0 || selectedRegionIndex >= 0 || selectedPoiIndex >= 0;
        if (hasSel) {
            int cs = Math.max(11, Math.round(13 * uiScale));
            cbX = x + w - cs - Math.round(4 * uiScale);
            cbY = y + Math.round(4 * uiScale);
            cbW = cs; cbH = cs;
            boolean cbHover = hoverMouseX >= cbX && hoverMouseX < cbX + cbW
                    && hoverMouseY >= cbY && hoverMouseY < cbY + cbH;
            new VanillaButton(cbX, cbY, cbW, cbH, "x", true).render(canvas, clientFont(), cbHover);
        }
        if (frameCount % 60 == 0) {
            Log.d("[WorldMap][popup] at " + x + "," + y + " btn=" + popupBtnX() + "," + popupBtnY()
                    + " renameVisible=" + renameBtnVisible);
        }
    }

    // ---- Input ----

    @Override
    public boolean keyPressed(KeyEvent event) {
        Log.d("[WorldMap][key] key=" + event.key() + " keycode=" + event.keycode());
        int key = event.key();
        // While naming: ENTER commits, ESC cancels, BACKSPACE deletes, printable keys
        // append their character. MC 26.3 does NOT invoke Screen.charTyped for this
        // screen (verified in-game: pressing 'f' produced a KeyEvent with keycode=102 but
        // no CharacterEvent), so decode the printable ASCII character from the keycode
        // directly. Every other key is consumed so map actions (pan / recenter / close)
        // never fire while the user is typing a name.
        if (namingMode) {
            if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
                ClientMapData data = BensVillagersMod.CLIENT_DATA;
                String committed = nameBuffer;
                // Commit by STABLE identity captured at naming start — the captured
                // index may point at a different village/villager after a rebuild.
                if (namingTargetKind == 1 && namingVillageId != Integer.MIN_VALUE) {
                    data.setVillageName(namingVillageId, committed);
                    BensVillagersMod.sendPendingRename(1, namingVillageId, null, "", committed);
                } else if (namingTargetKind == 2 && namingVillagerUuid != null) {
                    data.setVillagerName(namingVillagerUuid, committed);
                    BensVillagersMod.sendPendingRename(2, 0, namingVillagerUuid, "", committed);
                } else if (namingTargetKind == 3 && namingRegionId != null) {
                    data.setRegionName(namingRegionId, committed);
                    RegionView rv = regionForId(namingRegionId);
                    if (rv != null) {
                        BensVillagersMod.sendPendingRegionEdit(new RegionEditPayload(
                                namingRegionId, 1, committed,
                                rv.region().centerX(), rv.region().centerZ(), rv.region().radius()));
                    }
                } else {
                    flashMsg = "Nothing selected to name"; flashUntil = System.currentTimeMillis() + 1600;
                    namingMode = false; nameBuffer = ""; nameSelectAll = false;
                    return true;
                }
                namingMode = false; nameBuffer = ""; nameSelectAll = false;
                flashMsg = "Saving…";
                flashUntil = System.currentTimeMillis() + 5000; // ack overrides sooner
                Log.d("[WorldMap][name] committed (pending): '" + committed + "'");
                return true;
            }
            if (key == InputConstants.KEY_ESCAPE) {
                flashMsg = "Canceled"; flashUntil = System.currentTimeMillis() + 1000;
                namingMode = false; nameBuffer = ""; nameSelectAll = false; return true;
            }
            if (key == InputConstants.KEY_BACKSPACE) {
                nameSelectAll = false;
                if (!nameBuffer.isEmpty()) nameBuffer = nameBuffer.substring(0, nameBuffer.length() - 1);
                return true;
            }
            // Printable key: append its ASCII char from keycode() and stop here.
            int code = event.keycode();
            if (nameSelectAll) {
                // First keystroke replaces the pre-filled name (select-all-on-open).
                nameSelectAll = false;
                nameBuffer = "";
            }
            if (code >= 32 && code <= 126 && nameBuffer.length() < 32) {
                nameBuffer += (char) code;
                Log.d("[WorldMap][name] typed '" + (char) code + "' buffer='" + nameBuffer + "'");
            }
            return true;
        }

        // Settings modal: Esc closes it (before placement/close handling).
        if (settingsOpen && key == InputConstants.KEY_ESCAPE) {
            settingsOpen = false;
            return true;
        }
        // Placement mode cancel takes priority over closing the screen.
        if (placingNewArea && key == InputConstants.KEY_ESCAPE) {
            placingNewArea = false;
            flash("New area canceled");
            return true;
        }
        // While the search box is focused: ESC clears/unfocuses, BACKSPACE edits,
        // printable keys filter the lists (all consumed — no map shortcuts fire).
        if (searchFocused) {
            if (key == InputConstants.KEY_ESCAPE) {
                // One press: clear the filter AND release focus so WASD works
                // again immediately (two-Esc trap reported 2026-12-14).
                searchFilter = "";
                listStartIndex = 0;
                searchFocused = false;
                return true;
            }
            if (key == InputConstants.KEY_BACKSPACE) {
                if (!searchFilter.isEmpty()) searchFilter = searchFilter.substring(0, searchFilter.length() - 1);
                listStartIndex = 0;
                return true;
            }
            if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
                searchFocused = false;
                return true;
            }
            int code = event.keycode();
            if (code >= 32 && code <= 126 && searchFilter.length() < 24) {
                searchFilter += (char) code;
                listStartIndex = 0;
            }
            return true;
        }
        if (key == InputConstants.KEY_H) {
            boolean on = ModSettings.get().toggle("hints");
            flash("Hints " + (on ? "on" : "off") + " (saved)");
            return true;
        }

        // Not naming — map actions (gated so they cannot fire mid-edit).
        if (key == InputConstants.KEY_M || key == InputConstants.KEY_ESCAPE) {
            Minecraft.getInstance().setScreenAndShow(null);
            return true;
        }
        if (key == InputConstants.KEY_R) {
            Minecraft client = Minecraft.getInstance();
            if (client.player != null) { centerX = client.player.getX(); centerZ = client.player.getZ(); }
            return true;
        }
        if (key == InputConstants.KEY_G) {
            // Debounce: key-repeat fires G every frame while held, and each press recenters
            // the camera + rebuilds the terrain cache (expensive) → multi-second freeze.
            long nowG = System.currentTimeMillis();
            if (nowG - lastGTime < 200) return true;
            lastGTime = nowG;
            ClientMapData data = BensVillagersMod.CLIENT_DATA;
            // Village scope: G cycles ONLY within the current village.
            java.util.List<MapPayload.VillagerRecord> scopedVils = villagersToShow(data);
            if (selectedVillagerIndex >= 0 && !scopedVils.isEmpty()) {
                MapPayload.VillagerRecord curV = data.villagers.get(selectedVillagerIndex);
                int nextV = (scopedVils.indexOf(curV) + 1) % scopedVils.size();
                MapPayload.VillagerRecord v = scopedVils.get(nextV);
                selectedVillagerIndex = data.villagers.indexOf(v);
                selectedPoiIndex = -1;
                data.selectedVillageId = -1;
                centerX = v.x(); centerZ = v.z(); zoom = 4.5;
                Log.d("[WorldMap][key] cycled to villager idx=" + selectedVillagerIndex
                        + " " + v.profession());
            } else if (selectedVillagerIndex < 0 && !scopedVils.isEmpty()) {
                MapPayload.VillagerRecord v = scopedVils.get(0);
                selectedVillagerIndex = data.villagers.indexOf(v);
                selectedPoiIndex = -1;
                data.selectedVillageId = -1;
                centerX = v.x(); centerZ = v.z(); zoom = 4.5;
            } else {
                java.util.List<MapPayload.PoiRecord> scopedPois = new java.util.ArrayList<>();
                for (var poi : data.uniquePois) if (poiInScope(poi)) scopedPois.add(poi);
                if (!scopedPois.isEmpty()) {
                    int nextP = selectedPoiIndex >= 0
                            ? (scopedPois.indexOf(data.uniquePois.get(selectedPoiIndex)) + 1) % scopedPois.size()
                            : 0;
                    if (nextP < 0) nextP = 0;
                    MapPayload.PoiRecord sp = scopedPois.get(nextP);
                    selectedPoiIndex = data.uniquePois.indexOf(sp);
                    selectedVillagerIndex = -1;
                    data.selectedVillageId = -1;
                    centerX = sp.x(); centerZ = sp.z(); zoom = 3.5;
                }
            }
            return true;
        }
        if (key == InputConstants.KEY_F) {
            // Focus search (toggle a flag; search is handled via charTyped below)
            return true;
        }
        if (key == InputConstants.KEY_N) {
            startNamingForSelected();
            return true;
        }
        // Keyboard pan (mouseDragged is not delivered by this Minecraft version, so
        // WASD / arrow keys pan the map reliably). Amount is in blocks, scaled with zoom
        // so fine centering stays possible at high zoom. Panning is UNBOUNDED — you can
        // pan anywhere; terrain outside the village boundaries simply renders as gray
        // (see renderTerrain) so no chunks are read/generated out there.
        int panAmt = Math.max(1, (int) (24.0 / zoom));
        boolean panned = false;
        if (key == InputConstants.KEY_W || key == InputConstants.KEY_UP) {
            centerZ -= panAmt; panned = true;
        } else if (key == InputConstants.KEY_S || key == InputConstants.KEY_DOWN) {
            centerZ += panAmt; panned = true;
        } else if (key == InputConstants.KEY_A || key == InputConstants.KEY_LEFT) {
            centerX -= panAmt; panned = true;
        } else if (key == InputConstants.KEY_D || key == InputConstants.KEY_RIGHT) {
            centerX += panAmt; panned = true;
        }
        if (panned) {
            Log.d("[WorldMap][pan] key=" + key + " panAmt=" + panAmt + " center=(" + String.format("%.1f", centerX) + "," + String.format("%.1f", centerZ) + ") zoom=" + String.format("%.2f", zoom));
            return true;
        }
        return super.keyPressed(event);
    }

    /**
     * True if the world coordinate (wx, wz) lies within a village boundary (any
     * village's center ± radius + padding). Terrain reads are gated on this so the
     * map never reads/generates chunks outside the villages — out there renders gray.
     * Panning itself is unbounded; this only controls what terrain gets drawn.
     */
    private boolean insideVillageBounds(double wx, double wz) {
        ClientMapData data = BensVillagersMod.CLIENT_DATA;
        if (data.villages.isEmpty()) return true; // no village data yet -> don't block
        double pad = 64; // padding beyond member POIs
        for (ClientMapData.Village v : data.villages) {
            double dx = wx - v.cx(), dz = wz - v.cz();
            double r = v.radius() + pad;
            if (dx * dx + dz * dz <= r * r) return true;
        }
        return false;
    }

    /** Start naming whatever is currently selected (village, villager, or group). */
    private void startNamingForSelected() {
        ClientMapData data = BensVillagersMod.CLIENT_DATA;
        ClientMapData.Village cur = currentVillage(data);
        if (cur != null) {
            startNaming(1, data.villages.indexOf(cur));
        } else if (selectedVillagerIndex >= 0 && selectedVillagerIndex < data.villagers.size()) {
            startNaming(2, selectedVillagerIndex);
        } else if (selectedRegionIndex >= 0 && selectedRegionIndex < regionsView.size()) {
            startNaming(3, selectedRegionIndex);
        } else if (!regionsView.isEmpty()) {
            startNaming(3, 0);
        } else if (data.villages.size() == 1) {
            startNaming(1, 0);
        } else {
            Log.d("[WorldMap][name] nothing selected to name");
        }
    }

    /**
     * Begin the naming overlay for a target, pre-filling the buffer with the CURRENT
     * display name so edits start from the existing name (fixes "Name group:" showing
     * nothing). kind: 1 village, 2 villager, 3 group/cluster.
     */
    private void startNaming(int kind, int index) {
        ClientMapData data = BensVillagersMod.CLIENT_DATA;
        namingMode = true;
        namingRegionId = null;
        nameSelectAll = true; // Windows F2 style: first keystroke replaces the pre-filled name
        switch (kind) {
            case 1 -> {
                if (index < 0 || index >= data.villages.size()) { namingMode = false; return; }
                namingTargetKind = 1; namingTargetIndex = index;
                namingVillageId = data.villages.get(index).id();
                namingVillagerUuid = null;
                nameBuffer = data.villageName(data.villages.get(index));
            }
            case 2 -> {
                if (index < 0 || index >= data.villagers.size()) { namingMode = false; return; }
                namingTargetKind = 2; namingTargetIndex = index;
                namingVillagerUuid = data.villagers.get(index).uuid();
                namingVillageId = Integer.MIN_VALUE;
                nameBuffer = data.villagerName(data.villagers.get(index));
            }
            case 3 -> {
                if (index < 0 || index >= regionsView.size()) { namingMode = false; return; }
                RegionView c = regionsView.get(index);
                namingTargetKind = 3; namingTargetIndex = index;
                namingRegionId = c.region().id();
                nameBuffer = data.regionName(namingRegionId, c.region().name());
            }
            default -> { namingMode = false; return; }
        }
        Log.d("[WorldMap][name] start naming kind=" + kind + " idx=" + index
                + " current='" + nameBuffer + "'");
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (namingMode) {
            // Typing is handled in keyPressed via event.keycode() (charTyped is not
            // delivered for this screen in MC 26.3). Swallow here so a stray
            // CharacterEvent can never double-append.
            return true;
        }
        return super.charTyped(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        Log.d("[WorldMap][mouse] scrolled at " + (int) mouseX + "," + (int) mouseY
                + " scrollY=" + scrollY);

        // --- Sidebar (right pane): scroll the village/villager list or the legend ---
        Minecraft client = Minecraft.getInstance();
        int sh = screenH > 0 ? screenH : client.getWindow().getGuiScaledHeight();
        int sidebarBottom = Math.min(uiSidebarBottom, sh - 24);
        if (mouseX >= uiSidebarX && mouseX < uiSidebarRight
                && mouseY >= uiSidebarY && mouseY < sidebarBottom) {
            ClientMapData data = BensVillagersMod.CLIENT_DATA;
            Log.d("[WorldMap][scroll] sidebar at " + (int) mouseX + "," + (int) mouseY
                    + " list=[" + lastListStartY + "," + lastListBottomY + "] legendTop="
                    + lastLegendTopY + " legendMaxScroll=" + lastLegendMaxScroll);
            // Scroll the list if the cursor is over the rendered list area, otherwise the
            // pinned legend. Uses the exact bounds renderSidebar drew this frame so the
            // wheel always drives what is actually on screen.
            if (mouseY >= lastListStartY && mouseY < lastListBottomY) {
                int listSize = poiTab == TAB_AREAS ? data.uniquePois.size() : data.villagers.size();
                int maxStart = lastListMaxStart;
                listStartIndex = (int) Math.max(0, Math.min(maxStart,
                        listStartIndex + (scrollY > 0 ? -1 : 1)));
            } else if (lastLegendMaxScroll > 0) {
                legendScroll = (int) Math.max(0, Math.min(lastLegendMaxScroll,
                        legendScroll - (scrollY > 0 ? 1 : -1)));
            }
            return true;
        }

        // --- Map panel: zoom toward cursor (fixed panel bounds) ---
        if (mouseX >= uiLeft && mouseX < uiRight
                && mouseY >= uiTop && mouseY < uiBottom) {
            double delta = scrollY > 0 ? 1.15 : (1.0 / 1.15);
            double oldZoom = zoom;
            zoom = Math.max(effectiveMinZoom(), Math.min(12.0, zoom * delta));
            int cx = uiCx;
            int cy = uiCy;
            double beforeX = centerX + (mouseX - cx) / oldZoom;
            double beforeZ = centerZ + (mouseY - cy) / oldZoom;
            double afterX = centerX + (mouseX - cx) / zoom;
            double afterZ = centerZ + (mouseY - uiCy) / zoom;
            centerX += beforeX - afterX;
            centerZ += beforeZ - afterZ;
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double mouseX, double mouseY) {
        Log.d("[WorldMap][mouse] drag-delivered button=" + event.button()
                + " at " + (int) mouseX + "," + (int) mouseY
                + " panel=(" + PAD + "," + PAD + "->" + (PAD + PANEL_W) + "," + (PAD + PANEL_H) + ")");
        // Only pan on left-button drag. Consume non-left drags so Minecraft doesn't
        // interpret them as window resize gestures (which made the HUD slide around).
        // MC 26.3 reports left-click as button=1 (not 0).
        if (event.button() != 1) {
            dragging = false;
            mouseDown = false;
            return true;
        }
        if (!mouseDown) return false; // button went up before we saw a drag — ignore
        // Drag-to-pan: initiate on first drag event over the panel, keep panning while held.
        if (!dragging) {
            if (mouseX < uiLeft || mouseX > uiRight || mouseY < uiTop || mouseY > uiBottom) {
                return false;
            }
            dragging = true;
            lastMouseX = (int) mouseX;
            lastMouseY = (int) mouseY;
            dragMoved = false;
            Log.d("[WorldMap][mouse] drag-start (from drag-delivered)");
            return true;
        }
        double dx = mouseX - lastMouseX;
        double dy = mouseY - lastMouseY;
        lastMouseX = (int) mouseX;
        lastMouseY = (int) mouseY;
        if (Math.abs(dx) > 2 || Math.abs(dy) > 2) dragMoved = true;
        double scale = zoom;
        centerX -= dx / scale;
        centerZ -= dy / scale;
        Log.d("[WorldMap][mouse] drag-update dx=" + (int) dx + " dy=" + (int) dy
                + " center=(" + String.format("%.1f", centerX) + "," + String.format("%.1f", centerZ) + ")");
        return true;
    }

    /** Index of the cluster that contains the given POI, or -1. Used to show which
     *  group a selected POI belongs to (or that it belongs to none). */
    private int regionIndexForPoi(ClientMapData data, MapPayload.PoiRecord p) {
        List<RegionView> cls = regionsView;
        for (int i = 0; i < cls.size(); i++) {
            for (var m : cls.get(i).members()) {
                if (m.type().equals(p.type())
                        && Math.round(m.x()) == Math.round(p.x())
                        && Math.round(m.z()) == Math.round(p.z())) {
                    return i;
                }
            }
        }
        return -1;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        double mouseX = event.x();
        double mouseY = event.y();
        // Finalize a press: if the left button went down and came up without moving,
        // it was a genuine click → select the nearest POI. If we dragged (dragMoved),
        // the pan already happened; just end the drag.
        if (mouseDown && event.button() == 1 && !dragging && !dragMoved) {
            selectNearestAt((int) mouseX, (int) mouseY);
        }
        mouseDown = false;
        dragging = false;
        dragMoved = false;
        return super.mouseReleased(event);
    }

    /** Select the POI or villager nearest to screen position (mx, my), centering the map on it.
     *  Clicking the same target again deselects. Villagers are only pickable when zoomed in
     *  enough that individual villager dots are drawn (zoom > ZOOM_LABELS). */
    private void selectNearestAt(int mx, int my) {
        ClientMapData data = BensVillagersMod.CLIENT_DATA;
        double scale = zoom;
        int cx = uiCx;
        int cy = uiCy;
        double worldX = centerX + (mx - cx) / scale;
        double worldZ = centerZ + (my - cy) / scale;
        double reach = 10.0; // world-block click radius

        // Nearest POI
        MapPayload.PoiRecord bestPoi = null;
        int bestPoiIdx = -1;
        double poiDist = Double.MAX_VALUE;
        for (int i = 0; i < data.uniquePois.size(); i++) {
            MapPayload.PoiRecord p = data.uniquePois.get(i);
            if (!poiInScope(p)) continue; // other villages' POIs are not selectable
            double d = Math.hypot(p.x() - worldX, p.z() - worldZ);
            if (d < poiDist) { poiDist = d; bestPoi = p; bestPoiIdx = i; }
        }
        // Nearest villager (only when individual dots are visible)
        int bestVilIdx = -1;
        double vilDist = Double.MAX_VALUE;
        if (zoom > ZOOM_LABELS) {
            for (int i = 0; i < data.villagers.size(); i++) {
                var v = data.villagers.get(i);
                if (!villagersToShow(data).contains(v)) continue; // current village only
                double d = Math.hypot(v.x() - worldX, v.z() - worldZ);
                if (d < vilDist) { vilDist = d; bestVilIdx = i; }
            }
        }

        if (bestVilIdx >= 0 && vilDist <= reach && vilDist < poiDist) {
            if (selectedVillagerIndex == bestVilIdx && selectedPoiIndex < 0) {
                selectedVillagerIndex = -1;
                Log.d("[WorldMap][mouse] villager deselected");
            } else {
                selectedVillagerIndex = bestVilIdx;
                selectedPoiIndex = -1;
                selectedRegionIndex = -1;
                data.selectedVillageId = -1;
                var v = data.villagers.get(bestVilIdx);
                centerX = v.x(); centerZ = v.z(); zoom = 4.5;
                Log.d("[WorldMap][mouse] clicked villager idx=" + bestVilIdx + " " + v.profession());
            }
            return;
        }
        if (bestPoiIdx >= 0 && poiDist <= reach) {
            // If this POI is claimed by a villager, select the villager instead — the
            // villager selection path switches to the Villagers tab and shows who owns it.
            var cv = claimingVillager(data, bestPoi);
            if (cv != null) {
                int vilIdx = -1;
                for (int i = 0; i < data.villagers.size(); i++) {
                    if (data.villagers.get(i).equals(cv)) { vilIdx = i; break; }
                }
                if (vilIdx >= 0) {
                    if (selectedVillagerIndex == vilIdx && selectedPoiIndex < 0) {
                        selectedVillagerIndex = -1;
                        Log.d("[WorldMap][mouse] villager deselected");
                    } else {
                        selectedVillagerIndex = vilIdx;
                        selectedPoiIndex = -1;
                        selectedRegionIndex = -1;
                        data.selectedVillageId = -1;
                        poiTab = TAB_VILLAGERS; // switch to Villagers tab
                        // Scroll the list so this villager's entry is visible.
                        listStartIndex = Math.max(0, vilIdx - 2);
                        var v = data.villagers.get(vilIdx);
                        centerX = v.x(); centerZ = v.z(); zoom = 4.5;
                        Log.d("[WorldMap][mouse] clicked POI, auto-selected villager idx=" + vilIdx + " " + v.profession());
                    }
                    return;
                }
            }
            // No villager claims this POI — select the POI itself.
            if (selectedPoiIndex == bestPoiIdx && selectedVillagerIndex < 0) {
                selectedPoiIndex = -1;
                Minecraft client = Minecraft.getInstance();
                if (client.player != null) { centerX = client.player.getX(); centerZ = client.player.getZ(); zoom = 1.4; }
                Log.d("[WorldMap][mouse] POI deselected");
            } else {
                selectedPoiIndex = bestPoiIdx;
                selectedVillagerIndex = -1;
                selectedRegionIndex = -1;
                data.selectedVillageId = -1;
                centerX = bestPoi.x(); centerZ = bestPoi.z(); zoom = 3.5;
                Log.d("[WorldMap][mouse] clicked POI idx=" + bestPoiIdx);
            }
            return;
        }
        // Empty click (nothing in scope within reach): deselect everything.
        // Standard map UX — previously a miss silently kept the old selection.
        if (selectedVillagerIndex >= 0 || selectedPoiIndex >= 0 || selectedRegionIndex >= 0) {
            selectedVillagerIndex = -1;
            selectedPoiIndex = -1;
            selectedRegionIndex = -1;
            data.selectedVillageId = -1;
            Log.d("[WorldMap][mouse] empty click deselected");
        }
    }

    /** (selectNearestAt falls through here on an empty click: deselect all.) */
    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean unused) {
        // Settings modal is topmost: row clicks toggle+persist; any other click
        // is consumed (the map behind a modal must not react).
        if (settingsOpen) {
            double mx0 = event.x(), my0 = event.y();
            for (var btn : settingsRowButtons) {
                if (mx0 >= btn.x0 && mx0 < btn.x1 && my0 >= btn.y0 && my0 < btn.y1) {
                    String key = SETTING_KEYS[-5000 - btn.index];
                    boolean on = ModSettings.get().toggle(key);
                    if (key.equals("highContrast")) UiTheme.highContrastMode = on;
                    flash(SETTING_LABELS[-5000 - btn.index] + ": " + (on ? "ON" : "OFF"));
                    Log.d("[WorldMap][settings] " + key + " -> " + on);
                    return true;
                }
            }
            return true;
        }
        Log.d("[WorldMap][mouse] clicked button=" + event.button()
                + " at " + (int) event.x() + "," + (int) event.y()
                + " dragging=" + dragging);
        double mouseX = event.x();
        double mouseY = event.y();

        // Popup close (×) button — clears the current selection.
        if (event.button() == 1
                && mouseX >= cbX && mouseX < cbX + cbW
                && mouseY >= cbY && mouseY < cbY + cbH) {
            selectedVillagerIndex = -1;
            selectedRegionIndex = -1;
            selectedPoiIndex = -1;
            BensVillagersMod.CLIENT_DATA.selectedVillageId = -1;
            Log.d("[WorldMap][mouse] popup closed selection");
            return true;
        }

        // Rename button in the selection popup (bounds computed directly, not from render fields).
        // MC 26.3 reports left-click as button=1.
        if (event.button() == 1 && renameBtnVisible) {
            int bx = popupBtnX(), by = popupBtnY();
            int bw = popupBtnW(), bh = popupBtnH();
            if (mouseX >= bx && mouseX < bx + bw && mouseY >= by && mouseY < by + bh) {
                startNaming(renameBtnKind, renameBtnIndex);
                Log.d("[WorldMap][mouse] clicked popup rename button kind=" + renameBtnKind
                        + " idx=" + renameBtnIndex + " at " + (int) mouseX + "," + (int) mouseY);
                return true;
            }
        }
        // Move button in the group popup: arm "click map to move region center" mode.
        if (event.button() == 1 && selectedRegionIndex >= 0 && selectedRegionIndex < regionsView.size()
                && mouseX >= mbX && mouseX < mbX + mbW && mouseY >= mbY && mouseY < mbY + mbH) {
            editingRegionId = regionsView.get(selectedRegionIndex).region().id();
            editRegionHintUntil = System.currentTimeMillis() + 6000;
            Log.d("[WorldMap][mouse] arm region move id=" + editingRegionId);
            return true;
        }
        // Delete button in the group popup: remove the region (group/area) entirely.
        if (event.button() == 1 && selectedRegionIndex >= 0 && selectedRegionIndex < regionsView.size()
                && mouseX >= dbX && mouseX < dbX + dbW && mouseY >= dbY && mouseY < dbY + dbH) {
            java.util.UUID delId = regionsView.get(selectedRegionIndex).region().id();
            long nowDel = System.currentTimeMillis();
            if (deleteArmId == null || !deleteArmId.equals(delId) || nowDel >= deleteArmUntil) {
                // First click arms; the button relabels to "Sure? Delete" for 3s.
                deleteArmId = delId;
                deleteArmUntil = nowDel + 3000;
                flash("Click Delete again to confirm");
                return true;
            }
            deleteArmId = null;
            BensVillagersMod.sendPendingRegionEdit(new RegionEditPayload(delId, 5, "", 0, 0, 0));
            ClientMapData data = BensVillagersMod.CLIENT_DATA;
            data.regionRecords.remove(delId);
            data.regionNames.remove(delId);
            selectedRegionIndex = -1;
            editingRegionId = null;
            flash("Group deleted");
            Log.d("[WorldMap][mouse] deleted region id=" + delId);
            return true;
        }
        // Edit button next to the village name header (shown on both tabs).
        if (event.button() == 1 && vilEditVisible
                && mouseX >= veX && mouseX < veX + veW && mouseY >= veY && mouseY < veY + veH) {
            startNaming(1, veVillageIdx);
            Log.d("[WorldMap][mouse] clicked village edit button idx=" + veVillageIdx);
            return true;
        }

        // Left button over the fixed map panel: record a press. Actual panning happens in
        // mouseDragged (button held + move); a pure click (press + release without moving)
        // selects the nearest POI, finalized in mouseReleased. We capture the button here so
        // mouseDragged is delivered while the button is held.
        // MC 26.3 reports left-click as button=1.
        if (event.button() == 1
                && mouseX >= uiLeft && mouseX < uiRight
                && mouseY >= uiTop && mouseY < uiBottom) {
            // Placement mode: this click creates the new area at the cursor.
            if (placingNewArea) {
                placingNewArea = false;
                ClientMapData data = BensVillagersMod.CLIENT_DATA;
                ClientMapData.Village curV = currentVillage(data);
                double wxP = centerX + (mouseX - uiCx) / zoom;
                double wzP = centerZ + (mouseY - uiCy) / zoom;
                if (curV == null || Math.hypot(wxP - curV.cx(), wzP - curV.cz()) > curV.radius()) {
                    flash("Outside this village — area not created");
                    Log.d("[WorldMap][mouse] placement refused: click outside current village (scope)");
                    return true;
                }
                java.util.UUID newId = java.util.UUID.randomUUID();
                int nextNum = data.regionRecords.size() + 1;
                BensVillagersMod.sendPendingRegionEdit(new RegionEditPayload(
                        newId, 6, "Area " + nextNum, wxP, wzP, RegionRecord.DEFAULT_RADIUS));
                data.regionRecords.put(newId, new RegionRecord(newId, "Area " + nextNum,
                        wxP, wzP, RegionRecord.DEFAULT_RADIUS));
                data.setRegionName(newId, "Area " + nextNum);
                regionsViewDataHash = Long.MIN_VALUE; // force rebuild so it appears now
                flash("Area " + nextNum + " created — rename it in the popup");
                Log.d("[WorldMap][mouse] placed area id=" + newId + " center=" + Math.round(wxP)
                        + "," + Math.round(wzP));
                return true;
            }
            // Region move mode: this click recenters the armed region to the world
            // position under the cursor, then exits move mode.
            if (editingRegionId != null && !scopeRegionIds.contains(editingRegionId)) {
                // Scope changed under the armed move: refuse, never edit a
                // group from another village.
                editingRegionId = null;
                return true;
            }
            if (editingRegionId != null) {
                ClientMapData.Village curV = currentVillage(BensVillagersMod.CLIENT_DATA);
                double wxM = centerX + (mouseX - uiCx) / zoom;
                double wzM = centerZ + (mouseY - uiCy) / zoom;
                if (curV == null || Math.hypot(wxM - curV.cx(), wzM - curV.cz()) > curV.radius()) {
                    Log.d("[WorldMap][mouse] region move refused: click outside current village (scope)");
                    return true;
                }
                double scale = Math.max(0.001, zoom);
                double wx = centerX + (mouseX - uiCx) / scale;
                double wz = centerZ + (mouseY - uiCy) / scale;
                RegionView rv = regionForId(editingRegionId);
                if (rv != null) {
                    RegionRecord cur = rv.region();
                    // Use the client's best-known name (custom override if set, else server
                    // name) so a pending rename isn't overwritten by a stale server value.
                    String displayName = BensVillagersMod.CLIENT_DATA.regionName(
                            editingRegionId, cur.name());
                    BensVillagersMod.sendPendingRegionEdit(new RegionEditPayload(
                            editingRegionId, 2, displayName, wx, wz, cur.radius()));
                    BensVillagersMod.CLIENT_DATA.setRegionName(editingRegionId, displayName);
                }
                java.util.UUID movedId = editingRegionId;
                editingRegionId = null;
                editRegionHintUntil = 0;
                flashMsg = "Region recentered";
                flashUntil = System.currentTimeMillis() + 1600;
                Log.d("[WorldMap][mouse] recentered region id=" + movedId
                        + " to " + Math.round(wx) + "," + Math.round(wz));
                return true;
            }
            mouseDown = true;
            dragging = false;
            dragMoved = false;
            dragStartX = (int) mouseX;
            dragStartY = (int) mouseY;
            lastMouseX = (int) mouseX;
            lastMouseY = (int) mouseY;
            Log.d("[WorldMap][mouse] press at " + (int) mouseX + "," + (int) mouseY);
            return true; // capture so mouseDragged follows while the button is held
        }

        // Sidebar toggle handle — checked BEFORE the sidebar section: the
        // handle protrudes left of uiSidebarX, and must work when closed too.
        for (var btn : sidebarToggleButtons) {
            if (mouseX >= btn.x0 && mouseX < btn.x1 && mouseY >= btn.y0 && mouseY < btn.y1) {
                sidebarOpen = !sidebarOpen;
                ModSettings.get().setSidebarOpen(sidebarOpen);
                ModSettings.get().save();
                flash(sidebarOpen ? "Panel open" : "Panel closed");
                Log.d("[WorldMap][mouse] sidebar toggled -> " + sidebarOpen);
                return true;
            }
        }

        // Sidebar tabs
        int sh2 = screenH > 0 ? screenH : Minecraft.getInstance().getWindow().getGuiScaledHeight();
        int sidebarBottom2 = Math.min(uiSidebarBottom, sh2 - 24);
        if (mouseX >= uiSidebarX && mouseX < uiSidebarRight
                && mouseY >= uiSidebarY && mouseY < sidebarBottom2) {
            if (!sidebarOpen) return true; // closed: consume, never fire stale list/tab buttons
            // Legend show/hide chip.
            if (legendBtnX >= 0 && mouseX >= legendBtnX && mouseX < legendBtnX + legendBtnW
                    && mouseY >= legendBtnY && mouseY < legendBtnY + legendBtnH) {
                boolean on = ModSettings.get().toggle("legend");
                flash("Legend " + (on ? "shown" : "hidden"));
                return true;
            }
            // Settings gear (brand band)
            if (settingsBtnX >= 0 && mouseX >= settingsBtnX && mouseX < settingsBtnX + settingsBtnW
                    && mouseY >= settingsBtnY && mouseY < settingsBtnY + settingsBtnH) {
                settingsOpen = true;
                return true;
            }
            // Tabs
            for (var btn : tabButtons) {
                if (mouseX >= btn.x0 && mouseX < btn.x1 && mouseY >= btn.y0 && mouseY < btn.y1) {
                    poiTab = -100 - btn.index;
                    Log.d("[WorldMap][mouse] switched to tab " + poiTab);
                    return true;
                }
            }
            // Search clear ✕ (creative-inventory pattern): clears + unfocuses.
            if (!searchFilter.isEmpty() && searchClearX >= 0
                    && mouseX >= searchClearX && mouseX < searchClearX + searchClearW
                    && mouseY >= searchClearY && mouseY < searchClearY + searchClearH) {
                searchFilter = "";
                searchFocused = false;
                return true;
            }
            // Search box: click to focus (typing handled in keyPressed via keycode).
            // Bounds come from last frame's render — exact at every uiScale.
            if (searchBoxX >= 0 && mouseX >= searchBoxX && mouseX < searchBoxX + searchBoxW
                    && mouseY >= searchBoxY && mouseY < searchBoxY + searchBoxH) {
                searchFocused = true;
                return true;
            }
            // List buttons
            for (var btn : listButtons) {
                if (mouseX >= btn.x0 && mouseX < btn.x1 && mouseY >= btn.y0 && mouseY < btn.y1) {
                    if (btn.index <= -30000) {
                        // "Place new area" mode: the next map click chooses the
                        // center (instead of silently using the current pan center,
                        // which users rarely notice). Esc cancels; scope still gates.
                        placingNewArea = true; // ghost disc at cursor = the affordance
                        Log.d("[WorldMap][mouse] placement armed for new area");
                        return true;
                    }
                    if (btn.index <= -10000) {
                        // Group row — select/deselect a whole group (centers the map on it).
                        int clIdx = -20000 - btn.index;
                        List<RegionView> cls = regionsView;
                        if (clIdx >= 0 && clIdx < cls.size()) {
                            if (selectedRegionIndex == clIdx) {
                                selectedRegionIndex = -1;
                                Log.d("[WorldMap][mouse] group deselected");
                            } else {
                                selectedRegionIndex = clIdx;
                                selectedPoiIndex = -1;
                                selectedVillagerIndex = -1;
                                RegionView c = cls.get(clIdx);
                                centerX = c.region().centerX(); centerZ = c.region().centerZ(); zoom = 3.5;
                                Log.d("[WorldMap][mouse] group selected idx=" + clIdx + " name=" + c.region().name()
                                        + " cx=" + String.format("%.1f", c.region().centerX()) + " cz=" + String.format("%.1f", c.region().centerZ())
                                        + " pois=" + c.size() + " zoom=3.5");
                            }
                        }
                        return true;
                    }
                    if (btn.index <= -1000) {
                        // Villager card — click the already-selected card to deselect (back to main map)
                        int vilIdx = -1000 - btn.index;
                        ClientMapData data = BensVillagersMod.CLIENT_DATA;
                        List<MapPayload.VillagerRecord> vills = filteredVillagers(data);
                        if (vilIdx >= 0 && vilIdx < vills.size()) {
                            // villagersToShow() may return a subset (the current village's
                            // villagers); map the chosen record back to its index in the
                            // full villagers list so selectNearestAt/popup stay consistent.
                            MapPayload.VillagerRecord target = vills.get(vilIdx);
                            int fullIdx = -1;
                            for (int i = 0; i < data.villagers.size(); i++) {
                                if (data.villagers.get(i).uuid().equals(target.uuid())) {
                                    fullIdx = i;
                                    break;
                                }
                            }
                            if (fullIdx < 0) fullIdx = vilIdx; // fallback (no filtering)
                            if (selectedVillagerIndex == fullIdx) {
                                selectedVillagerIndex = -1;
                                selectedPoiIndex = -1;
                                Minecraft client = Minecraft.getInstance();
                                if (client.player != null) { centerX = client.player.getX(); centerZ = client.player.getZ(); zoom = 1.4; }
                                Log.d("[WorldMap][mouse] villager deselected");
                            } else {
                                selectedVillagerIndex = fullIdx;
                                selectedPoiIndex = -1;
                                data.selectedVillageId = -1;
                                MapPayload.VillagerRecord v = data.villagers.get(fullIdx);
                                centerX = v.x(); centerZ = v.z(); zoom = 4.5;
                                Log.d("[WorldMap][mouse] villager selected idx=" + fullIdx + " " + v.profession());
                            }
                        }
                        return true;
                    }
                    // POI button — click the already-selected POI to deselect
                    if (selectedPoiIndex == btn.index && selectedVillagerIndex < 0) {
                        selectedPoiIndex = -1;
                        Minecraft client = Minecraft.getInstance();
                        if (client.player != null) { centerX = client.player.getX(); centerZ = client.player.getZ(); zoom = 1.4; }
                        Log.d("[WorldMap][mouse] POI deselected");
                    } else {
                        selectedPoiIndex = btn.index;
                        selectedVillagerIndex = -1;
                        MapPayload.PoiRecord sp = btn.poi;
                        centerX = sp.x(); centerZ = sp.z(); zoom = 3.5;
                        Log.d("[WorldMap][mouse] clicked POI idx=" + btn.index);
                    }
                    return true;
                }
            }
        }

        // POI selection on the map is finalized in mouseReleased (a press + release
        // without movement), so there is nothing more to do here.
        return super.mouseClicked(event, unused);
    }

    @Override
    public void mouseMoved(double mouseX, double mouseY) {
        // Track hover for the fixed bottom coords readout (world position under the cursor).
        // NOTE: do NOT pan here. Panning is driven by mouseDragged (button held) so that
        // merely moving the mouse after a click does not drag the map around; a pure
        // click selects a POI (finalized in mouseReleased).
        hoverMouseX = (int) mouseX;
        hoverMouseY = (int) mouseY;
        if (frameCount % 10 == 0) {
            Log.d("[WorldMap][mouse] moved to " + (int) mouseX + "," + (int) mouseY);
        }
        hoveredButton = -1;
        int sh3 = screenH > 0 ? screenH : Minecraft.getInstance().getWindow().getGuiScaledHeight();
        int sidebarBottom3 = Math.min(uiSidebarBottom, sh3 - 24);
        if (mouseX >= uiSidebarX && mouseX < uiSidebarRight
                && mouseY >= uiSidebarY && mouseY < sidebarBottom3) {
            for (int i = 0; i < listButtons.size(); i++) {
                var btn = listButtons.get(i);
                if (mouseX >= btn.x0 && mouseX < btn.x1 && mouseY >= btn.y0 && mouseY < btn.y1) {
                    // btn.index = -20000 - ci where ci is the cluster index; recover ci.
                    hoveredButton = -20000 - btn.index;
                    break;
                }
            }
        }
        super.mouseMoved(mouseX, mouseY);
    }

    // ---- Helpers ----

    private static int apply(ToDoubleFunction<Double> f, double v) {
        return (int) f.applyAsDouble(v);
    }

    /** Returns the villager (custom name or profession) who claims this POI, so a bed or
     *  jobsite shows "Elena's Bed" / "Toolsmith Job Site" instead of just "BED"/"JOB".
     *  Returns null when nothing claims it or no villager matches the position. */
    private String claimantFor(ClientMapData data, MapPayload.PoiRecord poi) {
        if (poi.claimed() != 1) return null;
        // Bells are shared meeting points — not claimed by a single villager — so a bell
        // click selects the bell itself and never a specific villager.
        if (poi.type().startsWith("bell")) return null;
        String type = poi.type();
        int px = (int) Math.round(poi.x()), pz = (int) Math.round(poi.z());
        for (var v : data.villagers) {
            String prof = data.villagerName(v);
            if (type.startsWith("bed")) {
                if (v.bedX() != null && (int) Math.round(v.bedX()) == px && (int) Math.round(v.bedZ()) == pz) return prof;
            } else if (type.startsWith("job")) {
                if (v.jobX() != null && (int) Math.round(v.jobX()) == px && (int) Math.round(v.jobZ()) == pz) return prof;
            }
        }
        return null;
    }

    /** Returns the VillagerRecord that claims this POI (matching bed/job position), or null. */
    private MapPayload.VillagerRecord claimingVillager(ClientMapData data, MapPayload.PoiRecord poi) {
        if (poi.claimed() != 1) return null;
        // Bells are shared by all villagers at that meeting point — never claim a bell
        // to a single villager.
        if (poi.type().startsWith("bell")) return null;
        String type = poi.type();
        int px = (int) Math.round(poi.x()), pz = (int) Math.round(poi.z());
        for (var v : data.villagers) {
            if (type.startsWith("bed")) {
                if (v.bedX() != null && (int) Math.round(v.bedX()) == px && (int) Math.round(v.bedZ()) == pz) return v;
            } else if (type.startsWith("job")) {
                if (v.jobX() != null && (int) Math.round(v.jobX()) == px && (int) Math.round(v.jobZ()) == pz) return v;
            }
        }
        return null;
    }

    /** True if this villager has a claimed POI of the given type prefix (bed/job/bell). */
    private boolean villagerHasClaimedPoi(ClientMapData data, MapPayload.VillagerRecord v, String typePrefix) {
        for (var p : data.uniquePois) {
            if (p.type().startsWith(typePrefix) && p.claimed() == 1) {
                var cv = claimingVillager(data, p);
                if (cv != null && cv.equals(v)) return true;
            }
        }
        return false;
    }

    private static String labelShort(MapPayload.PoiRecord poi) {
        return labelShort(poi, null);
    }

    private static String labelShort(MapPayload.PoiRecord poi, String claimant) {
        String base;
        if (poi.type().startsWith("bed")) base = claimant != null ? claimant + "'s Bed" : "BED";
        else if (poi.type().startsWith("job")) base = claimant != null ? claimant + " Job Site" : "JOB";
        else if (poi.type().startsWith("bell")) base = claimant != null ? claimant + "'s Bell" : "BELL";
        else base = poi.type();
        return base;
    }

    private static String linkShort(ClientMapData.PoiLink lk) {
        return labelShort(lk.a()) + "↔" + labelShort(lk.b());
    }

    private static int poiColor(MapPayload.PoiRecord poi) {
        // Distinct color per POI type so beds, jobsites, bells read differently on the map.
        if (poi.type().startsWith("bell")) return poi.claimed() == 1 ? 0xFFFFD700 : 0xFF888888;
        if (poi.type().startsWith("bed")) return poi.claimed() == 1 ? 0xFF5AB0FF : 0xFF2F5F8F;
        return poi.claimed() == 1 ? 0xFFE0A860 : 0xFF6F5430;
    }

    /** Distinct villager dot color (green) so villagers stand apart from POIs. */
    private static int villagerColor(boolean selected, boolean maxCommute) {
        if (selected) return 0xFFFFFF00;    // bright yellow = selected
        if (maxCommute) return 0xFFFF2020;   // red = longest commute
        return 0xFF00FF00;                    // green = ordinary villager
    }

    private static int regionColor(RegionView cl) {
        if (cl.bells() > 0) return 0xFFFFD700;
        if (cl.beds() > 0) return 0xFF5AB0FF;
        if (cl.jobs() > 0) return 0xFFE0A860;
        return 0xFF999999;
    }

    private static void drawLegendSwatch(MapCanvas canvas, int x, int y, int color) {
        canvas.fill(x, y, x + 8, y + 8, color);
        canvas.outline(x, y, x + 8, y + 8, 0xFF000000);
    }

    private static void drawLine(MapCanvas canvas, int x1, int y1, int x2, int y2, int color) {
        int dx = Math.abs(x2 - x1), dy = Math.abs(y2 - y1);
        int steps = Math.max(dx, dy);
        if (steps == 0) return;
        for (int i = 0; i <= steps; i += 3) {
            int x = x1 + (x2 - x1) * i / steps;
            int y = y1 + (y2 - y1) * i / steps;
            canvas.fill(x, y, x + 1, y + 1, color);
        }
    }

    private void drawCircleOutline(MapCanvas canvas, int cx, int cy, int r, int color) {
        // Tiny radii (POI dots): draw a thin black border around the edge so the colored
        // fill underneath stays visible — a full fill would overwrite the dot color.
        if (r <= 4) {
            canvas.fill(cx - 1, cy - 1, cx + 2, cy, color);      // top edge
            canvas.fill(cx - 1, cy + 1, cx + 2, cy + 2, color);  // bottom edge
            canvas.fill(cx - 1, cy, cx, cy + 1, color);          // left edge
            canvas.fill(cx + 1, cy, cx + 2, cy + 1, color);      // right edge
            return;
        }
        // Plot points around the circle instead of stepping pixel-by-pixel:
        // each segment was previously one drawLine (~steps/2 fill calls), so a
        // bell ring (r≈180px) cost ~500+ fill calls. Segment count is the single
        // source of truth in RenderCostModel so the offline model matches.
        int segments = RenderCostModel.ringSegments(r);
        for (int i = 0; i < segments; i++) {
            double a = 2 * Math.PI * i / segments;
            int px = cx + (int) Math.round(r * Math.cos(a));
            int py = cy + (int) Math.round(r * Math.sin(a));
            canvas.fill(px, py, px + 1, py + 1, color);
            ringSegmentsThisFrame++;
        }
    }

    private void drawThickRing(MapCanvas canvas, int cx, int cy, int r, int color) {
        // Single pass now: the old 3 concentric passes tripled the fill count (3 x
        // circumference) which dominated frame time (ringSegs=3-6 per fps at 2-5 fps).
        // A single bright stroke is still clearly visible over terrain.
        drawCircleOutline(canvas, cx, cy, r, color);
    }

    /** Approximates a filled circle with horizontal 1px scanline fills. */
    private static void drawFilledCircle(MapCanvas canvas, int cx, int cy, int r, int color) {
        // Tiny radii (POI dots) collapse to one fill instead of ~9 scanline fills.
        if (r <= 2) {
            canvas.fill(cx - 1, cy - 1, cx + 2, cy + 2, color);
            return;
        }
        for (int dy = -r; dy <= r; dy++) {
            int dx = (int) Math.sqrt(Math.max(0, r * r - dy * dy));
            canvas.fill(cx - dx, cy + dy, cx + dx + 1, cy + dy + 1, color);
        }
    }

    // Legacy name kept for call sites; draws a thick 3-pass ring (bell rings).
    /** Filled annulus via per-row chord fills — dense and solid at any radius
     *  (unlike drawCircleOutline's capped point plot). O(radius) fills; bake-only. */
    private static void drawAnnulus(MapCanvas canvas, int cx, int cy, int rIn, int rOut, int color) {
        for (int y = cy - rOut; y <= cy + rOut; y++) {
            int dy = y - cy;
            int outerHalf = (int) Math.round(Math.sqrt(Math.max(0, rOut * rOut - dy * dy)));
            int innerHalf = Math.abs(dy) < rIn
                    ? (int) Math.round(Math.sqrt(Math.max(0, rIn * rIn - dy * dy))) : 0;
            if (innerHalf > 0) {
                canvas.fill(cx - outerHalf, y, cx - innerHalf + 1, y + 1, color);
                canvas.fill(cx + innerHalf - 1, y, cx + outerHalf + 1, y + 1, color);
            } else {
                canvas.fill(cx - outerHalf, y, cx + outerHalf + 1, y + 1, color);
            }
        }
    }

    private void drawRing(MapCanvas canvas, int cx, int cy, int r, int color) {
        drawThickRing(canvas, cx, cy, r, color);
    }

    /** Records overlay {@code fill()} ops (map-relative, clipped to the panel) for
     *  baking into the terrain texture: instead of drawing POI/village dots, links and
     *  bell rings per-frame, drawMapOverlays() emits them here at rebuild time and
     *  rebuildTerrainTexture() composites them into the texture. Text/blit are no-ops
     *  (labels stay per-frame). */
    private final class OverlayRecorder implements MapCanvas {
        int bLeft, bTop, bRight, bBottom;

        @Override
        public void fill(int x1, int y1, int x2, int y2, int color) {
            if (x2 <= bLeft || x1 >= bRight || y2 <= bTop || y1 >= bBottom) return;
            int cx0 = Math.max(x1, bLeft) - bLeft, cy0 = Math.max(y1, bTop) - bTop;
            int cx1 = Math.min(x2, bRight) - bLeft, cy1 = Math.min(y2, bBottom) - bTop;
            terrainOverlayCache.add(new int[]{cx0, cy0, cx1, cy1, color});
        }

        @Override
        public void outline(int x1, int y1, int x2, int y2, int color) {
            // 1px stroke as four thin fills (the overlay path doesn't use outline,
            // but keep it correct anyway).
            fill(x1, y1, x2, Math.min(y2, y1 + 1), color);
            fill(x1, Math.max(y1, y2 - 1), x2, y2, color);
            fill(x1, y1, Math.min(x2, x1 + 1), y2, color);
            fill(Math.max(x1, x2 - 1), y1, x2, y2, color);
        }

        @Override
        public void text(Font font, String text, int x, int y, int color, boolean shadow) {
            // No-op: labels stay per-frame and can't be baked without the font atlas.
        }

        @Override
        public void textScaled(Font font, String text, int x, int y, int color, boolean shadow, float scale) {
            // No-op: labels stay per-frame.
        }

        @Override
        public void blit(net.minecraft.resources.Identifier texture, int left, int top, int right, int bottom) {
            // No-op.
        }
    }

    // ---- Server-owned region view: a region plus its member POIs + counts ----
    private record RegionView(RegionRecord region,
                              List<MapPayload.PoiRecord> members,
                              int beds, int jobs, int bells) {
        public int size() { return members.size(); }
    }

    /** A clickable button in the sidebar list. */
    private record PoiButton(int x0, int y0, int x1, int y1, int index, MapPayload.PoiRecord poi) {}

    /** A legend entry. */
    private record LegendEntry(int color, String label) {}

    // Workaround holder for passing int by reference in renderVillageList/renderVillagerList
    private static int ref(int v) { return v; }
}
