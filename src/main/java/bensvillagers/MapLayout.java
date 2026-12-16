package bensvillagers;

/**
 * Pure layout arithmetic for the map screen — no Minecraft, no rendering,
 * so alignment invariants can be stress-tested headlessly ({@code MapLayoutTest})
 * at every GUI scale and display size instead of by eye in-game.
 *
 * <p>Model (three vertical side panes, like the creative inventory / recipe
 * view): a narrow NAVIGATION pane on the left (village badge, compass, scale
 * bar), a centered vanilla container window holding the telescope lens, and a
 * full-height SIDEBAR on the right (tabs, search, list, status, legend). All
 * chrome moves OFF the main telescope pane so the circular view shows nothing
 * but terrain.
 *
 * <p>Vanilla ground truth (26.3 bytecode): {@code AbstractContainerScreen}
 * window = 176x166; {@code RecipeBookComponent} panel = 177 wide, 166 tall
 * (clamped to window height, {@code widthTooNarrow} squeeze when the viewport
 * is too small).
 *
 * <p>Scaling rule: {@code uiScale} fits the composite by width and may now
 * grow up to 1.2 (a 20% size increase over the vanilla default ceiling of 1),
 * so at GUI Scale 3 on a wide display everything reads 20% larger. On narrow
 * screens it still fit-shrinks so nothing runs off-screen. Text glyphs are
 * NOT scaled by uiScale (only the Large Text factor); boxes measure text to
 * fit.
 */
public final class MapLayout {

    public static final int PANEL_W = 176;   // vanilla container width (telescope window)
    public static final int PANEL_H = 166;   // vanilla container height
    public static final int SIDEBAR_W = 177; // vanilla recipe-book panel width
    public static final int LEFT_PANE_W = 72; // narrow navigation strip (badge/compass/scale)
    public static final int GAP = 12;        // gap between panes
    public static final int CONTENT_INSET = 7; // window padding around the lens
    public static final float UI_SCALE_MAX = 1.2f; // 20% over vanilla default ceiling

    /** Selection dock design size (GUI px), clamped to the composite span. */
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
     * @param leftPane navigation strip (full available height)
     * @param window   the vanilla-sized telescope window, centered
     * @param lens     telescope area inside the window
     * @param sidebar  full-height recipe-book sidebar (zero-width when closed)
     * @param gapPx    scaled gap between panes
     * @param spanW    leftPane + gaps + window + sidebar total width
     */
    public record Computed(float uiScale, Rect leftPane, Rect window, Rect lens,
                           Rect sidebar, int gapPx, int spanW) {
    }

    public static Computed compute(int screenW, int screenH, boolean sidebarOpen) {
        int designW = LEFT_PANE_W + GAP + PANEL_W + (sidebarOpen ? GAP + SIDEBAR_W : 0);
        // Fit by WIDTH only; ceiling raised to 1.2 (+20% over vanilla default).
        float uiScale = Math.min(UI_SCALE_MAX, Math.max(0.15f, (float) screenW / designW));
        int leftPaneWpx = Math.round(LEFT_PANE_W * uiScale);
        int winW = Math.round(PANEL_W * uiScale);
        int winH = Math.round(PANEL_H * uiScale);
        int gapPx = sidebarOpen ? Math.round(GAP * uiScale) : 0;
        int sidebarWpx = sidebarOpen ? Math.round(SIDEBAR_W * uiScale) : 0;
        int spanW = leftPaneWpx + gapPx + winW + gapPx + sidebarWpx;
        // Independent rounding can spill 1px on narrow viewports; the SIDEBAR
        // absorbs the squeeze (vanilla widthTooNarrow rule), never the window.
        if (sidebarOpen && spanW > screenW) {
            sidebarWpx = Math.max(0, sidebarWpx - (spanW - screenW));
            spanW = leftPaneWpx + gapPx + winW + gapPx + sidebarWpx;
        }
        int compositeX = Math.max(0, (screenW - spanW) / 2);
        int leftPaneX = compositeX;
        int windowX = leftPaneX + leftPaneWpx + gapPx;
        int sidebarX = windowX + winW + gapPx;

        // Vertical: side panes full available height; window centered vertically.
        int paneMarginV = Math.round(8 * uiScale);
        int paneH = Math.max(40, screenH - paneMarginV * 2);
        int paneY = paneMarginV;
        int winY = Math.max(0, (screenH - winH) / 2);

        Rect leftPane = new Rect(leftPaneX, paneY, leftPaneWpx, paneH);
        Rect window = new Rect(windowX, winY, winW, winH);
        Rect sidebar = new Rect(sidebarX, paneY, sidebarWpx, paneH);

        int inset = Math.round(CONTENT_INSET * uiScale);
        Rect lens = new Rect(window.x + inset, window.y + inset,
                Math.max(16, winW - inset * 2), Math.max(16, winH - inset * 2));
        return new Computed(uiScale, leftPane, window, lens, sidebar, gapPx, spanW);
    }

    /** Dock width: design width scaled, never wider than the WINDOW minus side margins
     *  (the dock sits below the telescope between the side panes). */
    public static int dockWidth(Computed c) {
        int maxW = Math.max(80, c.window().w() - 2 * Math.round(10 * c.uiScale()));
        return Math.min(Math.round(DOCK_W * c.uiScale()), maxW);
    }

    /** Dock X: centered under the WINDOW (between the side panes). */
    public static int dockX(Computed c) {
        return c.window().x() + Math.max(0, (c.window().w() - dockWidth(c)) / 2);
    }

    /** Dock Y: below the window's bottom edge. */
    public static int dockY(Computed c) {
        int ph = Math.round(DOCK_H * c.uiScale());
        return c.window().bottom() + Math.round(6 * c.uiScale());
    }

    /** Close (X) button X inside the actual dock width. */
    public static int dockCloseX(Computed c, int btnW) {
        return dockX(c) + dockWidth(c) - btnW - Math.round(8 * c.uiScale());
    }
}
