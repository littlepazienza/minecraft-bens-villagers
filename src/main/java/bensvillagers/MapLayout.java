package bensvillagers;

/**
 * Pure layout arithmetic for the map screen — no Minecraft, no rendering,
 * so alignment invariants can be stress-tested headlessly at every GUI
 * scale and display size ({@code MapLayoutTest}) instead of by eye in-game.
 *
 * <p>Model (anvil-style, verified against vanilla 26.3 bytecode):
 * one vanilla container window ({@code AbstractContainerScreen.imageWidth}
 * 176 x {@code imageHeight} 166) centered on screen; the telescope lens is
 * content inside it; interactive chrome (sidebar, selection dock) lives
 * outside. The recipe-book panel in vanilla is 177 wide and clamped to the
 * 166 window height ({@code RecipeBookComponent}) — the sidebar follows
 * that exactly: never narrower purpose, never taller than the window.
 *
 * <p>Scaling rule: {@code uiScale} is fit-only (never above 1, like vanilla
 * screens) and fits the window+sidebar composite by width. Text glyphs are
 * NOT scaled by it (see {@code MapScreen.sidebarTextScale}); boxes measure
 * text and size to fit.
 */
public final class MapLayout {

    public static final int PANEL_W = 176;   // vanilla container width
    public static final int PANEL_H = 166;   // vanilla container height
    public static final int SIDEBAR_W = 177; // vanilla recipe-book panel width
    public static final int SIDEBAR_H = PANEL_H; // recipe-book rule: never taller than window
    public static final int GAP = 15;        // window -> sidebar gap (GUI px)
    public static final int CONTENT_INSET = 7; // window padding around the lens

    /**
     * Selection dock design size (GUI px), clamped to the composite span.
     * Slimmed 288x60 -> 232x40 (2026-12-15): the old dock covered ~half
     * the GUI screen height; content is now a single text line + a row
     * of slim 18px icon buttons, so 40px tall suffices.
     */
    public static final int DOCK_W = 232;
    public static final int DOCK_H = 40;

    private MapLayout() {
    }

    public record Rect(int x, int y, int w, int h) {
        public int right() { return x + w; }
        public int bottom() { return y + h; }
    }

    /**
     * @param uiScale  fit scale in (0,1]
     * @param window   the vanilla-sized window, centered
     * @param lens     telescope area inside the window
     * @param sidebar  recipe-book style panel (zero-width when closed)
     * @param gapPx    scaled gap between window and sidebar
     * @param spanW    window + gap + sidebar total width
     */
    public record Computed(float uiScale, Rect window, Rect lens, Rect sidebar,
                           int gapPx, int spanW) {
    }

    public static Computed compute(int screenW, int screenH, boolean sidebarOpen) {
        int designW = PANEL_W + (sidebarOpen ? GAP + SIDEBAR_W : 0);
        // Fit by WIDTH only (height-fit squished the UI at GUI 5-6). Vanilla
        // container screens center and let tall content be tall.
        float uiScale = Math.min(1.0f, Math.max(0.15f, (float) screenW / designW));
        int winW = Math.round(PANEL_W * uiScale);
        int winH = Math.round(PANEL_H * uiScale);
        int gapPx = sidebarOpen ? Math.round(GAP * uiScale) : 0;
        int sidebarWpx = sidebarOpen ? Math.round(SIDEBAR_W * uiScale) : 0;
        int spanW = winW + gapPx + sidebarWpx;
        // Independent rounding can spill the composite 1px past the right
        // edge on narrow viewports (88+8+89=185 > 184). Vanilla's recipe
        // book has the same case (widthTooNarrow): the PANEL absorbs the
        // squeeze, never the window.
        if (sidebarOpen && spanW > screenW) {
            sidebarWpx = Math.max(0, sidebarWpx - (spanW - screenW));
            spanW = winW + gapPx + sidebarWpx;
        }
        int winX = Math.max(0, (screenW - spanW) / 2);
        int winY = Math.max(0, (screenH - winH) / 2);

        // Inset computed AFTER uiScale (the pre-extraction code used the
        // previous frame's scale here — a one-frame lag and wrong on resize).
        int inset = Math.round(CONTENT_INSET * uiScale);
        Rect window = new Rect(winX, winY, winW, winH);
        Rect lens = new Rect(winX + inset, winY + inset,
                Math.max(16, winW - inset * 2), Math.max(16, winH - inset * 2));
        Rect sidebar = new Rect(window.right() + gapPx, winY, sidebarWpx,
                Math.round(SIDEBAR_H * uiScale));
        return new Computed(uiScale, window, lens, sidebar, gapPx, spanW);
    }

    /** Dock width: design width scaled, never wider than the span minus margins. */
    public static int dockWidth(Computed c) {
        int spanW = Math.max(1, c.spanW());
        return Math.min(Math.round(DOCK_W * c.uiScale()),
                Math.max(80, spanW - Math.round(10 * c.uiScale())));
    }

    /** Dock X: centered within the window+sidebar span. */
    public static int dockX(Computed c) {
        return c.window().x() + Math.max(0, (c.spanW() - dockWidth(c)) / 2);
    }

    /** Dock Y: docked along the window's bottom edge. */
    public static int dockY(Computed c) {
        int ph = Math.round(DOCK_H * c.uiScale());
        return c.window().bottom() - ph - Math.round(6 * c.uiScale());
    }

    /** Close (X) button X inside the dock — uses the ACTUAL dock width. */
    public static int dockCloseX(Computed c, int btnW) {
        return dockX(c) + dockWidth(c) - btnW - Math.round(8 * c.uiScale());
    }
}
