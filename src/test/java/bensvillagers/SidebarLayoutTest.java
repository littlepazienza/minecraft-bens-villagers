package bensvillagers;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * UX stress tests for the sidebar's internal vertical layout. Sweeps
 * SidebarLayout across fit scales and viewport heights (including
 * pathological ones) asserting the density and no-overlap invariants the
 * player sees: minimum row heights at glyph size, a usable list region,
 * legend pinned inside the panel, status never colliding with the legend.
 */
class SidebarLayoutTest {

    /** ~Minecraft font average: 6px per char at text factor 1.0. */
    private static final SidebarLayout.TextMeasure MEASURE = s -> s.length() * 6;

    private static SidebarLayout.Computed at(float scale, int shortH, boolean legend) {
        int w = Math.round(MapLayout.SIDEBAR_W * scale);
        int h = Math.round(MapLayout.SIDEBAR_H * scale);
        return SidebarLayout.compute(w, h, scale, shortH, MEASURE, legend,
                legend ? "hide" : "show", false);
    }

    @Test
    void fullSizeSidebarMatchesVanilla166() {
        SidebarLayout.Computed c = at(1.0f, 166, true);
        assertEquals(13, c.brandH()); // slimmed brand band (was 16)
        assertEquals(14, c.tabH());
        assertEquals(14, c.searchH());
        assertEquals(8, c.legendLineH());
        assertEquals(2, c.legendVisibleLines()); // yields one line to the list (adaptive)
        // listTop = brand13 + tab14 + gap4 + 3 + search14 + 4
        assertEquals(52, c.listTop());
        assertTrue(c.listHeight() >= 52, "4+ rows at full size (density pass): " + c.listHeight());
        assertTrue(c.statusVisible(), "status fits at full size");
        assertEquals(166 - c.legendTitleH() - 2 * c.legendLineH() - 6, c.legendTop(),
                "legend pinned to panel bottom");
        // Blocks stack without overlap: list -> status -> legend.
        assertTrue(c.listTop() + c.listHeight() <= c.legendTop(), "list above legend");
        assertTrue(c.statusTop() >= c.listTop() + c.listHeight(), "status below list");
        assertTrue(c.statusTop() + c.statusHeight() <= c.legendTop(), "status above legend");
    }

    @Test
    void rowHeightsNeverDropBelowGlyphSizeAtAnyScale() {
        for (float s = 0.15f; s <= 1.0f; s += 0.05f) {
            int h = Math.round(MapLayout.SIDEBAR_H * s);
            SidebarLayout.Computed c = at(s, h, true);
            String ctx = "scale=" + s;
            assertTrue(c.tabH() >= 11, "tab row >= glyph: " + ctx);
            assertTrue(c.searchH() >= 11, "search row >= glyph: " + ctx);
            assertTrue(c.legendLineH() >= 5, "legend line: " + ctx);
            assertTrue(c.settingsBtnH() >= 10, "gear button: " + ctx);
            assertTrue(c.legendBtnH() >= 9, "legend chip: " + ctx);
        }
    }

    @Test
    void blocksNeverOverlapEvenOnPathologicalViewports() {
        for (float s = 0.15f; s <= 1.0f; s += 0.05f) {
            int fullH = Math.round(MapLayout.SIDEBAR_H * s);
            for (int shortH = 40; shortH <= fullH; shortH += 17) {
                for (boolean legend : new boolean[]{true, false}) {
                    SidebarLayout.Computed c = at(s, shortH, legend);
                    String ctx = "scale=" + s + " shortH=" + shortH + " legend=" + legend;
                    assertTrue(c.listHeight() >= 0, "list height sane: " + ctx);
                    // No overlap whenever the header itself fits the viewport;
                    // below that the header is unavoidably taller than the
                    // viewport (documented degenerate case, list collapses).
                    if (c.listTop() <= c.legendTop()) {
                        assertTrue(c.listTop() + c.listHeight() <= c.legendTop(),
                                "list never enters legend zone: " + ctx
                                        + " listBottom=" + (c.listTop() + c.listHeight())
                                        + " legendTop=" + c.legendTop());
                    }
                    if (c.statusVisible()) {
                        assertTrue(c.statusTop() + c.statusHeight() <= c.legendTop(),
                                "visible status above legend: " + ctx);
                    }
                    assertTrue(c.legendTop() <= shortH, "legend top inside effective height: " + ctx);
                    assertTrue(c.listTop() >= 0, "list top sane: " + ctx);
                }
            }
        }
    }

    @Test
    void hiddenLegendFreesItsSpaceForTheList() {
        int h = 166;
        SidebarLayout.Computed shown = SidebarLayout.compute(177, h, 1.0f, h, MEASURE, true, "hide", false);
        SidebarLayout.Computed hidden = SidebarLayout.compute(177, h, 1.0f, h, MEASURE, false, "show", false);
        assertEquals(0, hidden.legendVisibleLines());
        assertTrue(hidden.listHeight() >= shown.listHeight(),
                "hiding legend never shrinks the list: shown=" + shown.listHeight()
                        + " hidden=" + hidden.listHeight());
        assertTrue(hidden.legendTop() > shown.legendTop(),
                "hidden legend reserves only its title row");
    }

    @Test
    void tabLabelsFitAtRealisticSidebarWidths() {
        // Documented limit: below ~140px fitted sidebar width the 9-char
        // "Villagers" label overflows its tab (vanilla hides the recipe
        // book entirely there — widthTooNarrow). Realistic displays at any
        // GUI scale keep the 177px panel at uiScale 1, so this only bites
        // on sub-368px-wide windows with the sidebar forced open.
        for (float s = 0.8f; s <= 1.0f; s += 0.05f) {
            SidebarLayout.Computed c = at(s, 166, true);
            int w = Math.round(MapLayout.SIDEBAR_W * s);
            if (w >= 140) {
                assertTrue(MEASURE.width("Villagers") <= c.tabW() - 8,
                        "Villagers fits tab at sidebarW=" + w + " tabW=" + c.tabW());
                assertTrue(MEASURE.width("Areas") <= c.tabW() - 8,
                        "Areas fits tab at sidebarW=" + w);
            }
        }
        // Toggle chip always fits its label.
        SidebarLayout.Computed c = at(1.0f, 166, true);
        assertTrue(c.legendBtnW() >= MEASURE.width("hide") + 8, "legend chip fits label");
        assertTrue(c.settingsBtnW() >= 18, "gear button touchable");
    }
}
