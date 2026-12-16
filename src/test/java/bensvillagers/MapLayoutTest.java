package bensvillagers;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * UX stress + regression suite for the screen layout. Sweeps realistic
 * GUI-scaled viewport sizes (displays x GUI scales 1-6) and synthetic
 * extremes, asserting the alignment invariants the player sees — so
 * positioning regressions fail here instead of in front of the user.
 * Vanilla ground truth (26.3 bytecode): container window 176x166 centered
 * (AbstractContainerScreen), recipe-book panel 177 wide, 166 tall clamped
 * to the window height (RecipeBookComponent).
 */
class MapLayoutTest {

    /** GUI-scaled sizes: real displays at GUI scales 1-6 plus extremes. */
    private static int[][] viewports() {
        java.util.List<int[]> out = new java.util.ArrayList<>();
        int[][] displays = {
                {854, 480}, {1280, 720}, {1366, 768}, {1920, 1080},
                {2560, 1440}, {3440, 1440}, {3840, 2160}, {800, 600}, {640, 480}};
        for (int[] d : displays) {
            for (int guiScale = 1; guiScale <= 6; guiScale++) {
                int w = Math.max(320, d[0] / guiScale);
                int h = Math.max(240, d[1] / guiScale);
                out.add(new int[]{w, h});
            }
        }
        // Raw sweep incl. pathological sizes — invariants must hold or fail loudly.
        for (int w = 200; w <= 4000; w += 137) {
            for (int h = 200; h <= 2200; h += 211) {
                out.add(new int[]{w, h});
            }
        }
        return out.toArray(new int[0][]);
    }

    @Test
    void vanillaSizingConstants() {
        assertEquals(176, MapLayout.PANEL_W); // AbstractContainerScreen.imageWidth
        assertEquals(166, MapLayout.PANEL_H); // AbstractContainerScreen.imageHeight
        assertEquals(177, MapLayout.SIDEBAR_W); // RecipeBookComponent panel width
        assertEquals(MapLayout.PANEL_H, MapLayout.SIDEBAR_H); // never taller than window
    }

    @Test
    void windowAndSidebarAlwaysFitOnScreen() {
        for (int[] v : viewports()) {
            for (boolean open : new boolean[]{true, false}) {
                MapLayout.Computed c = MapLayout.compute(v[0], v[1], open);
                String ctx = "viewport=" + v[0] + "x" + v[1] + " open=" + open;
                assertTrue(c.uiScale() > 0 && c.uiScale() <= 1.0f, "uiScale in (0,1]: " + ctx);
                assertTrue(c.window().x() >= 0, "window on-screen left: " + ctx);
                assertTrue(c.window().y() >= 0, "window on-screen top: " + ctx);
                // Composite (window+gap+sidebar) never spills past the right edge
                // once past the pathological uiScale floor region.
                if (v[0] >= 120) {
                    assertTrue(c.window().right() <= v[0], "window right on-screen: " + ctx
                            + " right=" + c.window().right());
                    if (open) {
                        assertTrue(c.sidebar().right() <= v[0], "sidebar right on-screen: " + ctx
                                + " right=" + c.sidebar().right());
                    }
                }
            }
        }
    }

    @Test
    void sidebarAlignsFlushWithWindowRecipeBookRule() {
        for (int[] v : viewports()) {
            MapLayout.Computed c = MapLayout.compute(v[0], v[1], true);
            String ctx = "viewport=" + v[0] + "x" + v[1];
            // Top-aligned with the window, same height (recipe-book rule).
            assertEquals(c.window().y(), c.sidebar().y(), "sidebar top == window top: " + ctx);
            assertEquals(c.window().h(), c.sidebar().h(), "sidebar height == window height: " + ctx);
            // Exactly one GAP between window edge and sidebar.
            assertEquals(Math.round(MapLayout.GAP * c.uiScale()),
                    c.sidebar().x() - c.window().right(), "gap: " + ctx);
            // Width is the scaled recipe-book width, subject to the vanilla
            // widthTooNarrow squeeze: on narrow viewports the panel (never
            // the window) absorbs rounding spill so the span fits on-screen.
            assertTrue(c.sidebar().w() <= Math.round(MapLayout.SIDEBAR_W * c.uiScale()),
                    "sidebar width capped: " + ctx + " w=" + c.sidebar().w());
            assertTrue(c.spanW() <= v[0] || MapLayout.PANEL_W * c.uiScale() > v[0],
                    "span fits unless at the uiScale floor: " + ctx + " span=" + c.spanW());
        }
    }

    @Test
    void closedSidebarLeavesWindowCenteredAlone() {
        for (int[] v : viewports()) {
            MapLayout.Computed c = MapLayout.compute(v[0], v[1], false);
            assertEquals(0, c.sidebar().w(), "closed sidebar zero width " + v[0]);
            assertEquals(0, c.gapPx(), "closed gap zero " + v[0]);
            assertEquals(c.window().w(), c.spanW(), "span == window when closed " + v[0]);
        }
    }

    @Test
    void lensStaysInsideWindowWithInset() {
        for (int[] v : viewports()) {
            MapLayout.Computed c = MapLayout.compute(v[0], v[1], true);
            int expectedInset = Math.round(MapLayout.CONTENT_INSET * c.uiScale());
            String ctx = "viewport=" + v[0] + "x" + v[1] + " scale=" + c.uiScale();
            if (c.window().w() > 40) { // above the 16px lens floor guard
                assertEquals(expectedInset, c.lens().x() - c.window().x(), "lens left inset: " + ctx);
                assertEquals(expectedInset, c.lens().y() - c.window().y(), "lens top inset: " + ctx);
                assertEquals(c.window().right() - expectedInset, c.lens().right(), "lens right inset: " + ctx);
                assertEquals(c.window().bottom() - expectedInset, c.lens().bottom(), "lens bottom inset: " + ctx);
            }
        }
    }

    @Test
    void dockStaysInsideCompositeSpanAndAboveWindowBottomMargin() {
        for (int[] v : viewports()) {
            for (boolean open : new boolean[]{true, false}) {
                MapLayout.Computed c = MapLayout.compute(v[0], v[1], open);
                String ctx = "viewport=" + v[0] + "x" + v[1] + " open=" + open;
                int dw = MapLayout.dockWidth(c);
                int dx = MapLayout.dockX(c);
                int dy = MapLayout.dockY(c);
                assertTrue(dw > 0 && dw <= c.spanW(), "dock fits span: " + ctx + " dw=" + dw + " span=" + c.spanW());
                assertTrue(dx >= c.window().x(), "dock starts inside span: " + ctx);
                assertTrue(dx + dw <= c.window().x() + c.spanW(), "dock ends inside span: " + ctx);
                int ph = Math.round(MapLayout.DOCK_H * c.uiScale());
                assertEquals(c.window().bottom() - ph - Math.round(6 * c.uiScale()), dy,
                        "dock docked to window bottom: " + ctx);
                // Close button fully inside the actual dock rect (regression:
                // pre-extraction X used the unclamped design width).
                int btnW = Math.max(18, Math.round(24 * c.uiScale()));
                int bx = MapLayout.dockCloseX(c, btnW);
                assertTrue(bx >= dx && bx + btnW <= dx + dw,
                        "close button inside dock: " + ctx + " bx=" + bx + " dx=" + dx + " dw=" + dw);
                if (v[0] >= 120) {
                    assertTrue(dy + ph <= v[1], "dock bottom on-screen: " + ctx);
                }
            }
        }
    }

    @Test
    void windowIsCenteredWithinComposite() {
        int[][] cases = {{640, 360}, {427, 240}, {1280, 720}, {320, 240}, {1920, 1080}};
        for (int[] v : cases) {
            for (boolean open : new boolean[]{true, false}) {
                MapLayout.Computed c = MapLayout.compute(v[0], v[1], open);
                int spanX = c.window().x();
                int leftMargin = spanX;
                int rightMargin = v[0] - (spanX + c.spanW());
                assertTrue(Math.abs(leftMargin - rightMargin) <= 1,
                        "composite horizontally centered " + v[0] + "x" + v[1] + " open=" + open
                                + " L=" + leftMargin + " R=" + rightMargin);
            }
        }
    }

    /**
     * Golden-rect snapshots for canonical viewports. If a future change
     * moves ANY rect, this fails with the exact diff — intentional
     * geometry changes must update these numbers deliberately.
     * Format per case: screenWxH open -> win(x,y,w,h) lens(x,y,w,h) side(x,y,w,h)
     */
    @Test
    void goldenRectsCanonicalViewports() {
        // 1920x1080 GUI1: full 1:1 vanilla sizing, composite 176+15+177=368.
        MapLayout.Computed a = MapLayout.compute(1920, 1080, true);
        assertRect(a.window(), 776, 457, 176, 166);
        assertRect(a.lens(), 783, 464, 162, 152);
        assertRect(a.sidebar(), 967, 457, 177, 166);
        assertEquals(368, a.spanW());
        assertEquals(232, MapLayout.dockWidth(a)); // slimmed dock (was 288)
        assertEquals(844, MapLayout.dockX(a)); // 776 + (368-232)/2
        assertEquals(577, MapLayout.dockY(a)); // 457+166-40-6
        // 640x360 (720p GUI2-ish): composite 368 centered in 640x360.
        MapLayout.Computed b = MapLayout.compute(640, 360, true);
        assertRect(b.window(), 136, 97, 176, 166);
        assertRect(b.lens(), 143, 104, 162, 152);
        assertRect(b.sidebar(), 327, 97, 177, 166);
        // 427x240 (1080p GUI5): uiScale = 427/368 = 1.1603 clamped to 1.
        MapLayout.Computed c5 = MapLayout.compute(427, 240, true);
        assertRect(c5.window(), 29, 37, 176, 166);
        assertRect(c5.sidebar(), 220, 37, 177, 166);
        // 320x240 minimum GUI-scaled: fit-shrink to 320/368 = 0.8696.
        MapLayout.Computed d = MapLayout.compute(320, 240, true);
        assertEquals(0.8696f, d.uiScale(), 0.001f);
        assertEquals(153, d.window().w());   // round(176*.8696)
        assertEquals(144, d.window().h());   // round(166*.8696)
        assertEquals(154, d.sidebar().w());  // round(177*.8696)
        assertTrue(d.sidebar().right() <= 320, "320px composite fits");
        // Sidebar closed at 1920: window alone centered.
        MapLayout.Computed e = MapLayout.compute(1920, 1080, false);
        assertRect(e.window(), 872, 457, 176, 166);
        assertEquals(166, MapLayout.dockWidth(e)); // span-clamped to 176-10 when sidebar closed
    }

    private static void assertRect(MapLayout.Rect r, int x, int y, int w, int h) {
        assertEquals(x, r.x(), "rect x");
        assertEquals(y, r.y(), "rect y");
        assertEquals(w, r.w(), "rect w");
        assertEquals(h, r.h(), "rect h");
    }

    @Test
    void uiScaleIsOneUnlessCompositeOverflowsWidth() {
        // Wide enough for the full 176+15+177 composite -> vanilla 1:1 sizing.
        MapLayout.Computed wide = MapLayout.compute(1920, 1080, true);
        assertEquals(1.0f, wide.uiScale(), 0.0001f);
        assertEquals(176, wide.window().w());
        assertEquals(166, wide.window().h());
        assertEquals(177, wide.sidebar().w());
        // Narrow -> fit-shrink kicks in proportionally.
        MapLayout.Computed narrow = MapLayout.compute(184, 300, true);
        assertTrue(narrow.uiScale() < 1.0f && narrow.uiScale() > 0.4f,
                "fit scale on narrow: " + narrow.uiScale());
        assertTrue(narrow.sidebar().right() <= 184, "narrow composite still fits");
    }
}
