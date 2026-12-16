package bensvillagers;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pure-geometry tests for the placement ghost: disc sizing at zoom,
 * lens chord clipping, and the scope legality rule the ghost color
 * (accent = legal, danger = refused) depends on.
 */
class PlacementGhostTest {

    @Test
    void discRadiusScalesWithZoomAndClamps() {
        assertEquals(48, PlacementGhost.discRadiusPx(48, 1.0));
        assertEquals(96, PlacementGhost.discRadiusPx(48, 2.0));
        assertEquals(24, PlacementGhost.discRadiusPx(48, 0.5));
        assertEquals(4, PlacementGhost.discRadiusPx(48, 0.01)); // floor
        assertEquals(2000, PlacementGhost.discRadiusPx(48, 100.0)); // ceiling
        assertEquals(4, PlacementGhost.discRadiusPx(0, 1.0));
    }

    @Test
    void chordHalfWidthMatchesCircle() {
        int cx = 100, cy = 100, r = 50;
        assertEquals(50, PlacementGhost.chordHalfWidth(cx, cy, r, 100)); // center row
        assertEquals(0, PlacementGhost.chordHalfWidth(cx, cy, r, 50));   // top edge
        assertEquals(0, PlacementGhost.chordHalfWidth(cx, cy, r, 150));  // bottom edge
        assertEquals(0, PlacementGhost.chordHalfWidth(cx, cy, r, 20));   // outside
        assertEquals(0, PlacementGhost.chordHalfWidth(cx, cy, r, 200));  // far outside
        // dy=30 -> sqrt(2500-900)=40 exactly
        assertEquals(40, PlacementGhost.chordHalfWidth(cx, cy, r, 130));
        assertEquals(40, PlacementGhost.chordHalfWidth(cx, cy, r, 70));
        // Symmetric and monotonic toward the center.
        int prev = 0;
        for (int y = 60; y <= 100; y++) {
            int h = PlacementGhost.chordHalfWidth(cx, cy, r, y);
            assertTrue(h >= prev, "monotonic toward center at y=" + y);
            prev = h;
        }
    }

    @Test
    void canPlaceFollowsVillageScopeBoundary() {
        // Village center (100,100) radius 48.
        assertTrue(PlacementGhost.canPlace(100, 100, 100, 100, 48, true), "center legal");
        assertTrue(PlacementGhost.canPlace(148, 100, 100, 100, 48, true), "boundary inclusive");
        assertFalse(PlacementGhost.canPlace(149, 100, 100, 100, 48, true), "1 block out refused");
        assertFalse(PlacementGhost.canPlace(100, 149, 100, 100, 48, true), "z out refused");
        // Diagonal: (134,134) is 48.08 away — just outside.
        assertFalse(PlacementGhost.canPlace(134, 134, 100, 100, 48, true), "diagonal just out");
        assertTrue(PlacementGhost.canPlace(133, 133, 100, 100, 48, true), "diagonal just in");
        // No village resolved -> nowhere legal (ghost shows danger).
        assertFalse(PlacementGhost.canPlace(100, 100, 100, 100, 48, false), "no village");
    }
}
