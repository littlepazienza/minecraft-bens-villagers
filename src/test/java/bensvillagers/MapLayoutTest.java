package bensvillagers;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * UX stress + regression suite for the crafting-table-style layout:
 * telescope window centered by default; tabs panel slides out to the right
 * (recipe-book style) only when open. Asserts alignment invariants
 * headlessly instead of by eye in-game.
 */
class MapLayoutTest {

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
        assertEquals(12, MapLayout.GAP);
        assertEquals(1.2f, MapLayout.UI_SCALE_MAX, 0.0001f); // +20% over vanilla default
    }

    @Test
    void windowAlwaysFitsAndCentersWhenSidebarClosed() {
        for (int[] v : viewports()) {
            MapLayout.Computed c = MapLayout.compute(v[0], v[1], false);
            String ctx = "viewport=" + v[0] + "x" + v[1] + " closed";
            assertTrue(c.uiScale() > 0 && c.uiScale() <= 1.2f, "uiScale in (0,1.2]: " + ctx);
            assertTrue(c.window().x() >= 0, "window on-screen: " + ctx);
            assertTrue(c.window().right() <= v[0], "window right on-screen: " + ctx);
            assertTrue(c.window().y() >= 0 && c.window().bottom() <= v[1], "window vertical: " + ctx);
            // Sidebar zero width when closed.
            assertEquals(0, c.sidebar().w(), "sidebar zero width when closed: " + ctx);
            assertEquals(0, c.gapPx(), "gap zero when closed: " + ctx);
            // Window centered horizontally (within 1px due to rounding).
            int leftMargin = c.window().x();
            int rightMargin = v[0] - c.window().right();
            assertTrue(Math.abs(leftMargin - rightMargin) <= 1,
                    "window centered when closed: " + ctx + " L=" + leftMargin + " R=" + rightMargin);
        }
    }

    @Test
    void sidebarOpenShiftsWindowLeftTabsToRight() {
        for (int[] v : viewports()) {
            MapLayout.Computed c = MapLayout.compute(v[0], v[1], true);
            String ctx = "viewport=" + v[0] + "x" + v[1] + " open";
            assertTrue(c.window().right() <= c.sidebar().x(), "window left of sidebar: " + ctx);
            assertEquals(c.window().right() + c.gapPx(), c.sidebar().x(),
                    "window + gap == sidebar x: " + ctx);
            assertTrue(c.sidebar().right() <= v[0], "sidebar right on-screen: " + ctx);
            assertTrue(c.window().y() == c.sidebar().y(), "window + sidebar top-aligned: " + ctx);
            assertTrue(c.window().h() == c.sidebar().h(), "sidebar height == window height: " + ctx);
            // Composite centered.
            int leftMargin = c.window().x();
            int rightMargin = v[0] - c.sidebar().right();
            assertTrue(Math.abs(leftMargin - rightMargin) <= 1,
                    "composite centered when open: " + ctx + " L=" + leftMargin + " R=" + rightMargin);
        }
    }

    @Test
    void lensStaysInsideWindowWithInset() {
        for (int[] v : viewports()) {
            MapLayout.Computed c = MapLayout.compute(v[0], v[1], true);
            int expectedInset = Math.round(MapLayout.CONTENT_INSET * c.uiScale());
            String ctx = "viewport=" + v[0] + "x" + v[1] + " scale=" + c.uiScale();
            if (c.window().w() > 40) {
                assertEquals(expectedInset, c.lens().x() - c.window().x(), "lens left inset: " + ctx);
                assertEquals(expectedInset, c.lens().y() - c.window().y(), "lens top inset: " + ctx);
                assertEquals(c.window().right() - expectedInset, c.lens().right(), "lens right inset: " + ctx);
                assertEquals(c.window().bottom() - expectedInset, c.lens().bottom(), "lens bottom inset: " + ctx);
            }
        }
    }

    @Test
    void uiScaleUpToTwentyPercentBiggerThenFitShrink() {
        // Wide enough -> 1.2 ceiling (+20%).
        MapLayout.Computed wide = MapLayout.compute(1920, 1080, false);
        assertEquals(1.2f, wide.uiScale(), 0.0001f);
        // Narrow -> fit-shrink.
        MapLayout.Computed narrow = MapLayout.compute(300, 300, true);
        assertTrue(narrow.uiScale() < 1.0f && narrow.uiScale() > 0.4f,
                "fit scale on narrow: " + narrow.uiScale());
        assertTrue(narrow.sidebar().right() <= 300, "narrow composite still fits");
    }

    @Test
    void dockStaysBelowWindowCenteredOnWindow() {
        for (int[] v : new int[][]{{640, 360}, {1280, 720}, {1920, 1080}, {427, 240}}) {
            for (boolean open : new boolean[]{true, false}) {
                MapLayout.Computed c = MapLayout.compute(v[0], v[1], open);
                int dw = MapLayout.dockWidth(c);
                int dx = MapLayout.dockX(c);
                int dy = MapLayout.dockYBelow(c);
                String ctx = "viewport=" + v[0] + "x" + v[1] + " open=" + open;
                assertTrue(dw > 0 && dw <= c.window().w(), "dock fits window width: " + ctx + " dw=" + dw);
                assertTrue(dx >= c.window().x(), "dock starts inside window: " + ctx);
                assertTrue(dx + dw <= c.window().right(), "dock ends inside window: " + ctx);
                assertEquals(c.window().bottom() + Math.round(6 * c.uiScale()), dy,
                        "dock below window bottom: " + ctx);
                int btnW = Math.max(18, Math.round(24 * c.uiScale()));
                int bx = MapLayout.dockCloseX(c, btnW);
                assertTrue(bx >= dx && bx + btnW <= dx + dw,
                        "close button inside dock: " + ctx);
                int dockBottom = dy + Math.round(MapLayout.DOCK_H * c.uiScale());
                if (c.window().bottom() + Math.round(MapLayout.DOCK_H * c.uiScale()) + Math.round(6 * c.uiScale()) <= v[1]) {
                    assertTrue(dockBottom <= v[1], "dock bottom on-screen: " + ctx);
                }
            }
        }
    }

    @Test
    void goldenRectsCanonicalViewports() {
        // 1920x1080 GUI1: designW=176 (closed) -> uiScale=1.2, window=211x199 centered.
        MapLayout.Computed aClosed = MapLayout.compute(1920, 1080, false);
        assertEquals(1.2f, aClosed.uiScale(), 0.0001f);
        assertRect(aClosed.window(), 854, 440, 211, 199); // (1920-211)/2=854, (1080-199)/2=440
        assertRect(aClosed.lens(), 862, 448, 195, 183);   // inset=round(7*1.2)=8, lens=211-16 x 199-16

        // 1920x1080 GUI1 open: composite=176+12+177=365, *1.2=438, compositeX=(1920-438)/2=741
        MapLayout.Computed aOpen = MapLayout.compute(1920, 1080, true);
        assertEquals(1.2f, aOpen.uiScale(), 0.0001f);
        assertRect(aOpen.window(), 741, 440, 211, 199);
        assertRect(aOpen.sidebar(), 741 + 211 + 14, 440, 212, 199); // 966,440,212,199
        // dock: min(round(232*1.2)=278, max(80, 211-2*round(10*1.2=12)=211-24=187))=187
        assertEquals(187, MapLayout.dockWidth(aOpen));
        assertEquals(741 + (211 - 187) / 2, MapLayout.dockX(aOpen)); // 753
        assertEquals(639 + 7, MapLayout.dockYBelow(aOpen)); // 440+199=639, +round(7)=646
    }

    private static void assertRect(MapLayout.Rect r, int x, int y, int w, int h) {
        assertEquals(x, r.x(), "rect x");
        assertEquals(y, r.y(), "rect y");
        assertEquals(w, r.w(), "rect w");
        assertEquals(h, r.h(), "rect h");
    }
}
