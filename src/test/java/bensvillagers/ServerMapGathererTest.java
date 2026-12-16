package bensvillagers;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pure-logic tests for split-fragment naming helpers (no Minecraft runtime). */
class ServerMapGathererTest {

    @Test
    void directionSuffixCompass() {
        assertEquals("East", ServerMapGatherer.directionSuffix(10, 0));
        assertEquals("West", ServerMapGatherer.directionSuffix(-10, 0));
        assertEquals("South", ServerMapGatherer.directionSuffix(0, 10));
        assertEquals("North", ServerMapGatherer.directionSuffix(0, -10));
        assertEquals("Southeast", ServerMapGatherer.directionSuffix(10, 10));
        assertEquals("Northwest", ServerMapGatherer.directionSuffix(-10, -10));
    }

    @Test
    void fragmentNameIsParentPlusDirection() {
        // The 2026-12-13 split must name the loser half from the PARENT plus a
        // direction — never the parent name verbatim (uniqueness then appends
        // " (2)", which is what the user saw on both halves).
        String frag = "torta ville" + " · " + ServerMapGatherer.directionSuffix(-133, -7);
        assertEquals("torta ville · West", frag);
        assertFalse(frag.equalsIgnoreCase("torta ville"));
    }

    @Test
    void nameOwnedByOtherBlocksSteal() {
        UUID torta = UUID.randomUUID();
        UUID village3 = UUID.randomUUID();
        List<VillageRecord> records = List.of(
                new VillageRecord(torta, "torta ville", 488, 610, 100),
                new VillageRecord(village3, "Village 3", 573, 599, 48));
        // Village 3's record must never heal its auto name INTO "torta ville".
        assertTrue(ServerMapGatherer.nameOwnedByOther(records, "torta ville", village3));
        assertTrue(ServerMapGatherer.nameOwnedByOther(records, "TORTA VILLE", village3));
        // Its own name is fine, and the owner itself is excluded.
        assertFalse(ServerMapGatherer.nameOwnedByOther(records, "Village 3", village3));
        assertFalse(ServerMapGatherer.nameOwnedByOther(records, "torta ville", torta));
        assertFalse(ServerMapGatherer.nameOwnedByOther(records, "brand new name", village3));
    }

    @Test
    void searchMatchIsCaseInsensitiveSubstring() {
        // Sidebar search (UX batch 2026-12-14): empty matches all; otherwise
        // case-insensitive substring on villager/group names.
        org.junit.jupiter.api.Assertions.assertTrue(MapScreen.matchesSearch("torta ville", ""));
        org.junit.jupiter.api.Assertions.assertTrue(MapScreen.matchesSearch("torta ville", "TORTA"));
        org.junit.jupiter.api.Assertions.assertTrue(MapScreen.matchesSearch("Farmer", "arm"));
        org.junit.jupiter.api.Assertions.assertFalse(MapScreen.matchesSearch("Farmer", "librarian"));
        org.junit.jupiter.api.Assertions.assertFalse(MapScreen.matchesSearch(null, "x"));
        org.junit.jupiter.api.Assertions.assertTrue(MapScreen.matchesSearch(null, ""));
    }

    @Test
    void lensContainmentIsCircularWithMargin() {
        // Telescope rule (2026-12-15): elements render only inside the glass.
        // Panel 100..620 x 50..450 -> center (360,250), lensR = 400/2-6 = 194.
        assertTrue(MapScreen.insideLens(100, 50, 620, 450, 360, 250, 0));
        assertTrue(MapScreen.insideLens(100, 50, 620, 450, 360 + 190, 250, 0));
        assertFalse(MapScreen.insideLens(100, 50, 620, 450, 360 + 200, 250, 0));
        // Corner of the panel rect is OUTSIDE the circle even though inside the rect.
        assertFalse(MapScreen.insideLens(100, 50, 620, 450, 610, 60, 0));
        // Margin shrinks the usable radius (ring must fit entirely).
        assertFalse(MapScreen.insideLens(100, 50, 620, 450, 360 + 190, 250, 10));
        assertTrue(MapScreen.insideLens(100, 50, 620, 450, 360 + 180, 250, 10));
    }

    @Test
    void settleProgressStartsAtZeroWithNoData() {
        // Loading card (2026-12-15): no villages -> no progress, never NaN.
        var data = new ClientMapData();
        org.junit.jupiter.api.Assertions.assertEquals(0.0, data.settleProgress(), 0.001);
        org.junit.jupiter.api.Assertions.assertEquals(0, data.villageCount());
    }
}
