package bensvillagers;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Regression: closing the sidebar slides the window, and the cached
 * SCREEN-space terrain rects became stale — the baked texture smeared
 * terrain outside the lens (user screenshot 2026-12-15). The predicate
 * must fire on ANY geometry change and stay quiet when nothing moved.
 */
class TerrainGeometryTest {

    @Test
    void firesOnFirstCallAndOnAnyGeometryChange() {
        int[] last = {Integer.MIN_VALUE, 0, 0, 0, 0, 0};
        assertTrue(MapScreen.terrainGeometryChanged(last, 10, 10, 170, 160, 90, 85),
                "first bake always counts as changed");
        assertFalse(MapScreen.terrainGeometryChanged(last, 10, 10, 170, 160, 90, 85),
                "identical geometry is quiet");
        // Sidebar closes: window slides right (the reported scenario).
        assertTrue(MapScreen.terrainGeometryChanged(last, 106, 10, 266, 160, 186, 85),
                "sidebar-toggle slide fires");
        assertTrue(MapScreen.terrainGeometryChanged(last, 106, 12, 266, 160, 186, 85),
                "top move fires");
        assertTrue(MapScreen.terrainGeometryChanged(last, 106, 12, 270, 160, 188, 85),
                "resize fires");
        assertTrue(MapScreen.terrainGeometryChanged(last, 106, 12, 270, 160, 186, 85),
                "center-only shift fires (wx/wz mapping changed)");
        assertFalse(MapScreen.terrainGeometryChanged(last, 106, 12, 270, 160, 186, 85),
                "settled geometry quiet again");
    }
}
