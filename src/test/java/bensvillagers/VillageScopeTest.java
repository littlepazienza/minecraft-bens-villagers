package bensvillagers;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pure-logic tests for the extracted village-scope rules (Phase 3). */
class VillageScopeTest {

    private static MapPayload.PoiRecord bed(int x, int z) {
        return new MapPayload.PoiRecord("bed", x, z, 1);
    }

    private static MapPayload.PoiRecord job(int x, int z) {
        return new MapPayload.PoiRecord("job", x, z, 1);
    }

    @Test
    void emptyScopeAdmitsNothing() {
        var s = VillageScope.EMPTY;
        assertFalse(s.hasVillage());
        assertFalse(s.containsPoi(bed(0, 0)));
        assertFalse(s.regionInScope(List.of(bed(0, 0), bed(1, 0))));
    }

    @Test
    void containsExactVillagePoisOnly() {
        var s = VillageScope.of(968, List.of(bed(0, 0), job(10, 5)));
        assertTrue(s.containsPoi(bed(0, 0)));
        assertTrue(s.containsPoi(job(10, 5)));
        assertFalse(s.containsPoi(bed(1, 0)));      // nearby but not a member
        assertFalse(s.containsPoi(job(0, 0)));      // same spot, wrong type
        assertFalse(s.containsPoi(null));
    }

    @Test
    void regionMajorityRuleIsStrict() {
        // 4 member POIs: 3 in scope -> in; 2 in scope -> OUT (tie is not majority).
        var s = VillageScope.of(968, List.of(bed(0, 0), bed(2, 0), bed(4, 0), bed(6, 0)));
        assertTrue(s.regionInScope(List.of(bed(0, 0), bed(2, 0), bed(4, 0), bed(100, 0))));
        assertFalse(s.regionInScope(List.of(bed(0, 0), bed(2, 0), bed(100, 0), bed(101, 0))));
        assertFalse(s.regionInScope(List.of()));
        assertFalse(s.regionInScope(null));
    }

    @Test
    void admittedRegionsAreTrackedPerScope() {
        var s = VillageScope.of(968, List.of(bed(0, 0)));
        var id = UUID.randomUUID();
        assertFalse(s.admitsRegion(id));
        s.noteRegionAdmitted(id);
        assertTrue(s.admitsRegion(id));
        s.clearRegions();
        assertFalse(s.admitsRegion(id));
    }
}
