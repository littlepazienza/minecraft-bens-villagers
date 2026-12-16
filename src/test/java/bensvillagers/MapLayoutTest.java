package bensvillagers;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * UX stress + regression suite for the three-pane screen layout.
 * Sweeps realistic GUI-scaled viewport sizes (displays x GUI scales 1-6)
 * and synthetic extremes, asserting the alignment invariants the player
 * sees. Vanilla ground truth (26.3 bytecode): container window 176x166,
 * recipe-book panel 177x166.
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
        assertEquals(72, MapLayout.LEFT_PANE_W); // narrow nav strip
        assertEquals(12, MapLayout.GAP);
        assertEquals(1.2f, MapLayout.UI_SCALE_MAX, 0.0001f); // +20% over vanilla default
    }

    @Test
    void panesAndWindowAlwaysFitOnScreen() {
        for (int[] v : viewports()) {
            for (boolean open : new boolean[]{true, false}) {
                MapLayout.Computed c = MapLayout.compute(v[0], v[1], open);
                String ctx = "viewport=" + v[0] + "x" + v[1] + " open=" + open;
                assertTrue(c.uiScale() > 0 && c.uiScale() <= 1.2f, "uiScale in (0,1.2]: " + ctx);
                assertTrue(c.leftPane().x() >= 0, "left pane on-screen: " + ctx);
                assertTrue(c.window().x() >= 0, "window on-screen: " + ctx);
                assertTrue(c.leftPane().right() <= c.window().x(), "left pane left of window: " + ctx);
                assertTrue(c.window().right() <= v[0], "window right on-screen: " + ctx);
                if (open) {
                    assertTrue(c.window().right() <= c.sidebar().x(), "window left of sidebar: " + ctx);
                    assertTrue(c.sidebar().right() <= v[0], "sidebar right on-screen: " + ctx);
                }
                assertTrue(c.leftPane().y() >= 0, "left pane top on-screen: " + ctx);
                assertTrue(c.leftPane().bottom() <= v[1], "left pane bottom on-screen: " + ctx);
                if (open) {
                    assertTrue(c.sidebar().bottom() <= v[1], "sidebar bottom on-screen: " + ctx);
                }
                assertTrue(c.window().y() >= 0 && c.window().bottom() <= v[1], "window on-screen vertically: " + ctx);
            }
        }
    }

    @Test
    void paneOrderingAndGaps() {
        for (int[] v : new int[][]{{640, 360}, {1280, 720}, {1920, 1080}, {427, 240}}) {
            for (boolean open : new boolean[]{true, false}) {
                MapLayout.Computed c = MapLayout.compute(v[0], v[1], open);
                int gap = open ? Math.round(MapLayout.GAP * c.uiScale()) : 0;
                assertEquals(c.leftPane().right() + gap, c.window().x(),
                        "left pane -> window gap: " + v[0] + "x" + v[1] + " open=" + open);
                if (open) {
                    assertEquals(c.window().right() + gap, c.sidebar().x(),
                            "window -> sidebar gap: " + v[0] + "x" + v[1]);
                }
            }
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
    void uiScaleIsOneUnlessCompositeOverflowsOrUpToTwentyPercentBigger() {
        // Wide enough for the full composite -> 1.2 (the new +20% ceiling).
        MapLayout.Computed wide = MapLayout.compute(1920, 1080, true);
        assertEquals(1.2f, wide.uiScale(), 0.0001f);
        // Narrow -> fit-shrink kicks in proportionally (composite 449 > screen 300).
        MapLayout.Computed narrow = MapLayout.compute(300, 300, true);
        assertTrue(narrow.uiScale() < 1.0f && narrow.uiScale() > 0.4f,
                "fit scale on narrow: " + narrow.uiScale());
        assertTrue(narrow.sidebar().right() <= 300, "narrow composite still fits");
        // Sidebar closed -> no sidebar width in design.
        MapLayout.Computed closed = MapLayout.compute(427, 240, false);
        assertEquals(0, closed.sidebar().w());
    }

    @Test
    void dockStaysBelowWindowCenteredOnWindow() {
        for (int[] v : new int[][]{{640, 360}, {1280, 720}, {1920, 1080}, {427, 240}}) {
            for (boolean open : new boolean[]{true, false}) {
                MapLayout.Computed c = MapLayout.compute(v[0], v[1], open);
                int dw = MapLayout.dockWidth(c);
                int dx = MapLayout.dockX(c);
                int dy = MapLayout.dockY(c);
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
                // Dock bottom on-screen whenever there's vertical room; on very
                // short viewports it physically can't fit below the window.
                int dockBottom = dy + Math.round(MapLayout.DOCK_H * c.uiScale());
                if (c.window().bottom() + Math.round(MapLayout.DOCK_H * c.uiScale()) + Math.round(6 * c.uiScale()) <= v[1]) {
                    assertTrue(dockBottom <= v[1], "dock bottom on-screen: " + ctx);
                }
            }
        }
    }

    @Test
    void goldenRectsCanonicalViewports() {
        // 1920x1080 GUI1: composite 72+12+176+12+177=449, uiScale = 1.2 (ceiling).
        MapLayout.Computed a = MapLayout.compute(1920, 1080, true);
        assertEquals(1.2f, a.uiScale(), 0.0001f);
        // designW=449, spanW=537, compositeX=(1920-537)/2=691
        // leftPane: x=691, w=round(72*1.2)=86, h=1080-round(8*1.2)*2=1060
        // window: x=691+86+14=791, y=(1080-199)/2=440, w=211, h=199
        // sidebar: x=791+211+14=1016, w=212, h=1060
        // lens inset=round(7*1.2)=8: lens=(799,448,195,183)
        assertRect(a.leftPane(), 691, 10, 86, 1060);
        assertRect(a.window(), 791, 440, 211, 199);
        assertRect(a.lens(), 799, 448, 195, 183);
        assertRect(a.sidebar(), 1016, 10, 212, 1060);
        // dock: width=min(round(232*1.2)=278, max(80, 211-2*round(10*1.2=12)=211-24=187))=187
        assertEquals(187, MapLayout.dockWidth(a));
        // dockX=791+(211-187)/2=803
        assertEquals(803, MapLayout.dockX(a));
        // dockY=window.bottom+round(6*1.2=7)=639+7=646
        assertEquals(646, MapLayout.dockY(a));
    }

    private static void assertRect(MapLayout.Rect r, int x, int y, int w, int h) {
        assertEquals(x, r.x(), "rect x");
        assertEquals(y, r.y(), "rect y");
        assertEquals(w, r.w(), "rect w");
        assertEquals(h, r.h(), "rect h");
    }
}
