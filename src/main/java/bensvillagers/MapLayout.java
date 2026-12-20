package bensvillagers;

/**
 * Pure layout arithmetic for the map screen — no Minecraft, no rendering,
 * so alignment invariants can be stress-tested headlessly ({@code MapLayoutTest}).
 *
 * <p>Model: vanilla crafting-table / creative-menu style. The telescope window
 * ({@code AbstractContainerScreen}: 176x166) is CENTERED on screen by default,
 * like every container screen. When the tabs panel opens it slides out to the
 * RIGHT of the window ({@code RecipeBookComponent}: 177 wide, 166 tall,
 * clamped to window height) — the window shifts left from center, exactly
 * like the crafting grid when the recipe book opens.
 *
 * <p>The TABS themselves live on a narrow LEFT STRIP inside the window frame
 * (like the creative inventory's left tab strip): vertical item-icon buttons
 * — a crafting table block for Areas, a villager spawn egg for Villagers. No
 * text, no tooltips — users learn by using, exactly like vanilla creative tabs.
 *
 * <p>Corner chips (badge, compass, scale bar) live inside the window frame
 * but outside the telescope lens (in the barrel darkness), so the lens shows
 * terrain only. The dock (selection popup) sits below the window.
 *
 * <p>Scaling: {@code uiScale} fits the composite by width, ceiling 1.2 (+20%
 * over vanilla default). Text glyphs never scale with layout (Large Text
 * factor only); boxes measure text to fit.
 */
public final class MapLayout {

    public static final int PANEL_W = 176;   // vanilla container width
    public static final int PANEL_H = 166;   // vanilla container height
    public static final int SIDEBAR_W = 177; // vanilla recipe-book panel width
    public static final int TAB_STRIP_W = 26; // creative-menu left tab strip width (one icon column)
    public static final int GAP = 12;        // window -> sidebar gap
    public static final int CONTENT_INSET = 7; // window padding around the lens
    public static final float UI_SCALE_MAX = 1.2f;

    /** Selection dock design size (GUI px), clamped to the window span. */
    public static final int DOCK_W = 232;
    public static final int DOCK_H = 40;

    private MapLayout() {
    }

    public record Rect(int x, int y, int w, int h) {
        public int right() { return x + w; }
        public int bottom() { return y + h; }
    }

    /**
     * @param uiScale  fit scale in (0, 1.2]
     * @param window   the centered-or-shifted telescope window
     * @param lens     telescope area inside the window
     * @param tabStrip narrow left tab strip inside the window frame (zero width when closed)
     * @param sidebar  recipe-book content panel to the right of the window (zero width when closed)
     * @param spanW    composite width (window alone when closed)
     */
    public record Computed(float uiScale, Rect window, Rect lens, Rect tabStrip,
                           Rect sidebar, int gapPx, int spanW) {
    }

    public static Computed compute(int screenW, int screenH, boolean sidebarOpen) {
        int designW = PANEL_W + (sidebarOpen ? GAP + SIDEBAR_W : 0);
        // Fit by WIDTH only; ceiling 1.2 (+20% over vanilla default).
        float uiScale = Math.min(UI_SCALE_MAX, Math.max(0.15f, (float) screenW / designW));
        int winW = Math.round(PANEL_W * uiScale);
        int winH = Math.round(PANEL_H * uiScale);
        int gapPx = sidebarOpen ? Math.round(GAP * uiScale) : 0;
        int sidebarWpx = sidebarOpen ? Math.round(SIDEBAR_W * uiScale) : 0;
        int spanW = winW + gapPx + sidebarWpx;
        // Vanilla widthTooNarrow: the SIDEBAR absorbs rounding spill, never the window.
        if (sidebarOpen && spanW > screenW) {
            sidebarWpx = Math.max(0, sidebarWpx - (spanW - screenW));
            spanW = winW + gapPx + sidebarWpx;
        }
        int compositeX = Math.max(0, (screenW - spanW) / 2);
        int winY = Math.max(0, (screenH - winH) / 2);
        int windowX = compositeX;
        int sidebarX = compositeX + winW + gapPx;

        Rect window = new Rect(windowX, winY, winW, winH);
        // Tab strip: narrow vertical strip sticking OUT from the LEFT EDGE of the
        // right panel (book-tab / sticky-note style), not inside it.
        int tabStripWpx = sidebarOpen ? Math.round(TAB_STRIP_W * uiScale) : 0;
        Rect tabStrip = new Rect(sidebarX - tabStripWpx, winY, tabStripWpx, Math.round(PANEL_H * uiScale));
        Rect sidebar = new Rect(sidebarX, winY, sidebarWpx, Math.round(PANEL_H * uiScale));

        int inset = Math.round(CONTENT_INSET * uiScale);
        Rect lens = new Rect(window.x + inset, window.y + inset,
                Math.max(16, winW - inset * 2), Math.max(16, winH - inset * 2));
        return new Computed(uiScale, window, lens, tabStrip, sidebar, gapPx, spanW);
    }

    /** Dock width: design width scaled, never wider than the WINDOW minus side margins. */
    public static int dockWidth(Computed c) {
        int maxW = Math.max(80, c.window().w() - 2 * Math.round(10 * c.uiScale()));
        return Math.min(Math.round(DOCK_W * c.uiScale()), maxW);
    }

    /** Dock X: centered under the WINDOW. */
    public static int dockX(Computed c) {
        return c.window().x() + Math.max(0, (c.window().w() - dockWidth(c)) / 2);
    }

    /** Dock Y: below the window's bottom edge; caller flips above on short screens. */
    public static int dockYBelow(Computed c) {
        return c.window().bottom() + Math.round(6 * c.uiScale());
    }

    /** Close (X) button X inside the actual dock width. */
    public static int dockCloseX(Computed c, int btnW) {
        return dockX(c) + dockWidth(c) - btnW - Math.round(8 * c.uiScale());
    }
}
