package bensvillagers;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Regression tests for the sidebar's internal vertical layout (crafting
 * recipe-book style: tabs, search, list, one-line status). Sweeps scales
 * and viewport heights asserting density/no-overlap invariants.
 */
class SidebarLayoutTest {

    /** ~Minecraft font average: 6px per char at text factor 1.0. */
    private static final SidebarLayout.TextMeasure MEASURE = s -> s.length() * 6;

    private static SidebarLayout.Computed at(float scale, int shortH, int rowPitch) {
        int w = Math.round(MapLayout.SIDEBAR_W * scale);
        int h = Math.round(MapLayout.PANEL_H * scale);
        return SidebarLayout.compute(w, h, scale, shortH, MEASURE, rowPitch);
    }

    @Test
    void fullSizeSidebarShowsStatusAndList() {
        SidebarLayout.Computed c = at(1.0f, 166, 13);
        assertEquals(14, c.tabH());
        assertEquals(14, c.searchH());
        assertTrue(c.listHeight() >= 52, "4+ rows at full size: " + c.listHeight());
        assertTrue(c.statusVisible(), "status fits at full size");
        // Stack order: tabs -> search -> list -> status.
        assertTrue(c.listTop() + c.listHeight() <= c.statusTop(), "list above status");
    }

    @Test
    void rowHeightsNeverDropBelowGlyphSizeAtAnyScale() {
        for (float s = 0.15f; s <= 1.0f; s += 0.05f) {
            int h = Math.round(MapLayout.PANEL_H * s);
            SidebarLayout.Computed c = at(s, h, Math.max(10, Math.round(12 * s)));
            String ctx = "scale=" + s;
            assertTrue(c.tabH() >= 11, "tab row >= glyph: " + ctx);
            assertTrue(c.searchH() >= 11, "search row >= glyph: " + ctx);
            assertTrue(c.statusLineH() >= 6, "status line: " + ctx);
        }
    }

    @Test
    void blocksNeverOverlapOnPathologicalViewports() {
        for (float s = 0.15f; s <= 1.0f; s += 0.05f) {
            int fullH = Math.round(MapLayout.PANEL_H * s);
            for (int shortH = 40; shortH <= fullH; shortH += 17) {
                SidebarLayout.Computed c = at(s, shortH, Math.max(10, Math.round(12 * s)));
                String ctx = "scale=" + s + " shortH=" + shortH;
                assertTrue(c.listHeight() >= 0, "list height sane: " + ctx);
                assertTrue(c.listTop() + c.listHeight() <= c.statusTop(),
                        "list never enters status zone: " + ctx
                                + " listBottom=" + (c.listTop() + c.listHeight())
                                + " statusTop=" + c.statusTop());
                if (c.statusVisible()) {
                    assertTrue(c.statusTop() + c.statusHeight() <= shortH,
                            "visible status inside sidebar: " + ctx);
                }
                assertTrue(c.listTop() >= 0, "list top sane: " + ctx);
                assertTrue(c.tabW() > 0, "tab width sane: " + ctx);
            }
        }
    }

    @Test
    void tabLabelsFitAtRealisticSidebarWidths() {
        for (float s = 0.8f; s <= 1.0f; s += 0.05f) {
            SidebarLayout.Computed c = at(s, 166, Math.max(10, Math.round(12 * s)));
            int w = Math.round(MapLayout.SIDEBAR_W * s);
            if (w >= 140) {
                assertTrue(MEASURE.width("Villagers") <= c.tabW() - 8,
                        "Villagers fits tab at sidebarW=" + w + " tabW=" + c.tabW());
                assertTrue(MEASURE.width("Areas") <= c.tabW() - 8,
                        "Areas fits tab at sidebarW=" + w);
            }
        }
    }
}
