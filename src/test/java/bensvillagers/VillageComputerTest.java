package bensvillagers;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Requirement tests for {@link VillageComputer} (2026-12-10):
 * village radius is COMPUTED as max POI distance from centroid + 8 (min 24),
 * and the village list order is DETERMINISTIC (stable ids) regardless of POI
 * input order — HashMap iteration order must never leak into consumers.
 */
@DisplayName("VillageComputer determinism + computed radius")
class VillageComputerTest {

    private static MapPayload.PoiRecord bed(double x, double z) {
        return new MapPayload.PoiRecord("bed", x, z, 1);
    }

    private static List<Integer> ids(List<VillageComputer.Village> villages) {
        return villages.stream().map(VillageComputer.Village::id).toList();
    }

    @Test
    void radiusIsComputedFromPois() {
        // Two beds 40 apart: centroid midway, max dist 20 -> radius max(20+8, 24) = 28.
        var villages = VillageComputer.compute(
                List.of(bed(0, 0), bed(40, 0)), List.of(), true);
        assertEquals(1, villages.size());
        assertEquals(28.0, villages.get(0).radius(), 0.001);

        // Single bed: dist 0 -> radius floor 24.
        var single = VillageComputer.compute(List.of(bed(0, 0)), List.of(), true);
        assertEquals(1, single.size());
        assertEquals(24.0, single.get(0).radius(), 0.001);
    }

    @Test
    void orderIsDeterministicUnderInputPermutation() {
        List<MapPayload.PoiRecord> pois = new ArrayList<>(List.of(
                bed(0, 0), bed(20, 0),                 // village A
                bed(200, 200), bed(220, 200),          // village B
                bed(500, 100), bed(520, 120)));        // village C
        var forward = VillageComputer.compute(pois, List.of(), true);
        assertEquals(3, forward.size());

        List<MapPayload.PoiRecord> shuffled = new ArrayList<>(pois);
        Collections.reverse(shuffled);
        var reversed = VillageComputer.compute(shuffled, List.of(), true);

        assertEquals(ids(forward), ids(reversed),
                "village order must not depend on POI input order");
        // And it must be sorted by stable id.
        List<Integer> sorted = new ArrayList<>(ids(forward));
        Collections.sort(sorted);
        assertEquals(sorted, ids(forward));
    }

    @Test
    void unclaimedPoisDoNotLink() {
        var villages = VillageComputer.compute(List.of(
                new MapPayload.PoiRecord("bed", 0, 0, 1),
                new MapPayload.PoiRecord("bed", 20, 0, 0)), List.of(), true);
        assertEquals(1, villages.size());
        assertEquals(1, villages.get(0).pois().size(), "unclaimed POI must be excluded");
    }
}
