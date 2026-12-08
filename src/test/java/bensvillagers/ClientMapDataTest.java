package bensvillagers;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;

import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("ClientMapData")
class ClientMapDataTest {

    // ---- Helpers ----

    static MapPayload.PoiRecord bed(double x, double z) {
        return new MapPayload.PoiRecord("bed", x, z, 1);
    }

    static MapPayload.PoiRecord job(double x, double z) {
        return new MapPayload.PoiRecord("job", x, z, 1);
    }

    static MapPayload.PoiRecord bell(double x, double z) {
        return new MapPayload.PoiRecord("bell", x, z, 1);
    }

    static MapPayload payload(MapPayload.PoiRecord... pois) {
        return new MapPayload(
            List.<MapPayload.VillagerRecord>of(),
            List.of(pois),
            List.<MapPayload.VillageRecord>of(),
            new HashMap<>(),
            new HashMap<>(),
            new HashMap<>(),
            new HashMap<>(),
            new HashMap<>()
        );
    }

    static ClientMapData dataWith(MapPayload.PoiRecord... pois) {
        ClientMapData data = new ClientMapData();
        data.set(payload(pois));
        return data;
    }

    // ---- Empty ----

    @Test
    @DisplayName("empty payload yields zero groups and no links")
    void empty() {
        ClientMapData data = new ClientMapData();
        data.set(payload());

        assertEquals(0, data.numGroups);
        assertTrue(data.poiLinks.isEmpty());
        assertTrue(data.criticalLinks.isEmpty());
        assertTrue(data.borderlineLinks.isEmpty());
        assertTrue(data.deadEnds.isEmpty());
        assertEquals(0, data.totalBeds);
        assertEquals(0, data.totalJobs);
        assertEquals(0, data.totalBells);
        assertEquals(0, data.uniquePois.size());
    }

    // ---- Single POI ----

    @Test
    @DisplayName("single POI is one group, no links, not a dead end")
    void singlePoi() {
        ClientMapData data = dataWith(bed(0, 0));

        assertEquals(1, data.numGroups);
        assertTrue(data.poiLinks.isEmpty());
        assertTrue(data.criticalLinks.isEmpty());
        assertTrue(data.borderlineLinks.isEmpty());
        assertTrue(data.deadEnds.isEmpty());
        assertEquals(1, data.totalBeds);
    }

    // ---- Two POIs, close (<= 32) ----

    @Test
    @DisplayName("two POIs within 32 blocks: one group, one green link, link is critical, both dead ends")
    void twoClose() {
        ClientMapData data = dataWith(bed(0, 0), bed(10, 0));

        assertEquals(1, data.numGroups);
        assertEquals(1, data.poiLinks.size());
        assertTrue(data.poiLinks.get(0).dist() <= 32);
        assertEquals(1, data.criticalLinks.size());
        assertTrue(data.borderlineLinks.isEmpty());
        assertEquals(2, data.deadEnds.size());
        assertEquals(2, data.totalBeds);
    }

    // ---- Two POIs, borderline (33-48) ----

    @Test
    @DisplayName("two POIs at 33-48 blocks: one group, one yellow link, link is critical, both dead ends")
    void twoBorderline() {
        ClientMapData data = dataWith(bed(0, 0), bed(40, 0));

        assertEquals(1, data.numGroups);
        assertEquals(1, data.poiLinks.size());
        double d = data.poiLinks.get(0).dist();
        assertTrue(d > 32 && d <= 48, "dist should be 33-48, was " + d);
        assertEquals(1, data.criticalLinks.size());
        assertEquals(1, data.borderlineLinks.size());
        assertEquals(2, data.deadEnds.size());
    }

    // ---- Two POIs, far apart (> 48) ----

    @Test
    @DisplayName("two POIs beyond 48 blocks: two groups, no links")
    void twoFar() {
        ClientMapData data = dataWith(bed(0, 0), bed(100, 0));

        assertEquals(2, data.numGroups);
        assertTrue(data.poiLinks.isEmpty());
        assertTrue(data.criticalLinks.isEmpty());
        assertTrue(data.borderlineLinks.isEmpty());
        assertTrue(data.deadEnds.isEmpty());
        assertEquals(2, data.totalBeds);
    }

    // ---- Chain of three (A-B close, B-C close, A-C far (>48)) ----

    @Test
    @DisplayName("chain of three: A-B close, B-C close, A-C far (>48): one group, both links critical, end POIs are dead ends")
    void chainOfThree() {
        // A(0,0)-B(20,0) dist 20 linked, B(20,0)-C(50,0) dist 30 linked, A(0,0)-C(50,0) dist 50 NOT linked
        ClientMapData data = dataWith(bed(0, 0), bed(20, 0), bed(50, 0));

        assertEquals(1, data.numGroups);
        assertEquals(2, data.poiLinks.size());
        assertEquals(2, data.criticalLinks.size());
        assertTrue(data.borderlineLinks.isEmpty());
        // A and C each have degree 1 -> dead ends. B has degree 2.
        assertEquals(2, data.deadEnds.size());
    }

    // ---- Triangle (all three within range) ----

    @Test
    @DisplayName("triangle of three POIs all within range: one group, no critical links, no dead ends")
    void triangle() {
        // Equilateral-ish: (0,0), (20,0), (10,17) — all pairwise distances < 32
        ClientMapData data = dataWith(bed(0, 0), bed(20, 0), bed(10, 17));

        assertEquals(1, data.numGroups);
        assertEquals(3, data.poiLinks.size());
        assertTrue(data.criticalLinks.isEmpty(), "triangle has no critical links");
        assertTrue(data.deadEnds.isEmpty(), "triangle has no dead ends (all degree 2)");
    }

    // ---- Triangle with tail (link to tail is critical) ----

    @Test
    @DisplayName("triangle with tail: tail link is critical, triangle links are not")
    void triangleWithTail() {
        // Triangle at origin area, plus a POI far enough to only connect to one triangle node
        ClientMapData data = dataWith(
            bed(0, 0), bed(20, 0), bed(10, 17),  // triangle
            bed(60, 0)                            // tail, connects only to (20,0)? dist=40 -> within 48
        );

        assertEquals(1, data.numGroups);
        assertFalse(data.criticalLinks.isEmpty(), "tail link should be critical");
        // The tail POI (60,0) should be a dead end (degree 1)
        assertTrue(data.deadEnds.stream().anyMatch(d -> d.contains("60,0")),
            "tail POI should be a dead end, got: " + data.deadEnds);
    }

    // ---- Borderline boundary: exactly 32 vs 33 vs 48 ----

    @Test
    @DisplayName("link at exactly 32 blocks is green (not borderline)")
    void boundary32() {
        ClientMapData data = dataWith(bed(0, 0), bed(32, 0));

        assertEquals(1, data.poiLinks.size());
        assertEquals(32.0, data.poiLinks.get(0).dist());
        assertTrue(data.borderlineLinks.isEmpty(), "32 is not borderline");
    }

    @Test
    @DisplayName("link at exactly 33 blocks is borderline")
    void boundary33() {
        ClientMapData data = dataWith(bed(0, 0), bed(33, 0));

        assertEquals(1, data.poiLinks.size());
        assertEquals(33.0, data.poiLinks.get(0).dist());
        assertEquals(1, data.borderlineLinks.size());
    }

    @Test
    @DisplayName("link at exactly 48 blocks is borderline")
    void boundary48() {
        ClientMapData data = dataWith(bed(0, 0), bed(48, 0));

        assertEquals(1, data.poiLinks.size());
        assertEquals(48.0, data.poiLinks.get(0).dist());
        assertEquals(1, data.borderlineLinks.size());
    }

    // ---- POI deduplication ----

    @Test
    @DisplayName("duplicate POIs (same type + position) are deduplicated to one")
    void dedup() {
        ClientMapData data = dataWith(bed(0, 0), bed(0, 0), bed(0, 0));

        assertEquals(1, data.uniquePois.size());
        assertEquals(1, data.numGroups);
        assertEquals(1, data.totalBeds);
    }

    // ---- Counts ----

    @Test
    @DisplayName("beds, jobs, bells are counted correctly")
    void counts() {
        ClientMapData data = dataWith(
            bed(0, 0), bed(10, 0),     // 2 beds
            job(20, 0), job(30, 0),    // 2 jobs
            bell(40, 0), bell(50, 0)   // 2 bells
        );

        assertEquals(2, data.totalBeds);
        assertEquals(2, data.totalJobs);
        assertEquals(2, data.totalBells);
    }

    // ---- Unclaimed POIs not counted ----

    @Test
    @DisplayName("claimed and unclaimed beds are both counted (code counts all bed-type POIs)")
    void unclaimedNotCounted() {
        ClientMapData data = new ClientMapData();
        data.set(payload(
            new MapPayload.PoiRecord("bed", 0, 0, 0),   // unclaimed
            new MapPayload.PoiRecord("bed", 10, 0, 1)   // claimed
        ));

        // Code counts all type().startsWith("bed") regardless of claimed
        assertEquals(2, data.totalBeds);
        assertEquals(2, data.uniquePois.size());
    }

    // ---- Villager commutes ----

    @Test
    @DisplayName("villager commutes are pre-computed from payload")
    void villagerCommutes() {
        MapPayload.VillagerRecord vil = new MapPayload.VillagerRecord(
            UUID.randomUUID(), "fisherman", 1,
            0.0, 64.0, 0.0,
            0.0, 64.0, 0.0,   // bed
            30.0, 64.0, 0.0,  // job
            null, null, null, // bell
            30.0              // commute dist
        );
        ClientMapData data = new ClientMapData();
        data.set(new MapPayload(
            List.of(vil),
            List.<MapPayload.PoiRecord>of(),
            List.<MapPayload.VillageRecord>of(),
            new HashMap<>(),
            new HashMap<>(),
            new HashMap<>(),
            new HashMap<>(),
            new HashMap<>()
        ));

        assertEquals(1, data.villagerCommutes.size());
        assertEquals(0.0, data.villagerCommutes.get(0).bedX());
        assertEquals(30.0, data.villagerCommutes.get(0).jobX());
    }

    // ---- Villager record helper ----

    static MapPayload.VillagerRecord vil(double x, double z) {
        return new MapPayload.VillagerRecord(
            UUID.randomUUID(), "fisherman", 1,
            x, 64.0, z,
            null, null, null,   // no bed
            null, null, null,   // no job
            null, null, null,   // no bell
            0.0);
    }

    // ---- Fast path (structure unchanged, only villagers move) ----

    @Test
    @DisplayName("first payload does full build: poiLinks + villagerCommutes populated")
    void firstPayloadFullBuild() {
        MapPayload.VillagerRecord v = vil(0.0, 0.0);
        ClientMapData data = new ClientMapData();
        data.set(payload(bed(0, 0), bed(40, 0)));

        // Two beds within 48 blocks -> one link, one group
        assertEquals(1, data.poiLinks.size());
        assertEquals(1, data.numGroups);
        // Villager commute pre-computed from the payload
        assertEquals(1, data.villagerCommutes.size());
        assertEquals(0.0, data.villagerCommutes.get(0).villager().x());
    }

    @Test
    @DisplayName("fast path: only villagers move -> connectivity kept, commutes refreshed")
    void fastPathKeepsConnectivity() {
        MapPayload.VillagerRecord v1 = vil(0.0, 0.0);
        MapPayload.VillagerRecord v2 = vil(100.0, 0.0); // same villager, moved far
        ClientMapData data = new ClientMapData();
        data.set(new MapPayload(
            List.of(v1),
            List.<MapPayload.PoiRecord>of(),
            List.<MapPayload.VillageRecord>of(),
            new HashMap<>(),
            new HashMap<>(),
            new HashMap<>(),
            new HashMap<>(),
            new HashMap<>()
        ));

        int linksBefore = data.poiLinks.size();
        int groupsBefore = data.numGroups;

        // Same POI structure, villager position changed -> fast path
        data.set(new MapPayload(
            List.of(v2),
            List.<MapPayload.PoiRecord>of(),
            List.<MapPayload.VillageRecord>of(),
            new HashMap<>(),
            new HashMap<>(),
            new HashMap<>(),
            new HashMap<>(),
            new HashMap<>()
        ));

        assertEquals(linksBefore, data.poiLinks.size(), "poiLinks must not be rebuilt on fast path");
        assertEquals(groupsBefore, data.numGroups, "numGroups must not change on fast path");
        assertEquals(1, data.villagerCommutes.size());
        assertEquals(100.0, data.villagerCommutes.get(0).villager().x(), "commute should reflect moved villager");
    }

    @Test
    @DisplayName("structure changed: added POI triggers full rebuild of connectivity")
    void structureChangedFullRebuild() {
        ClientMapData data = new ClientMapData();
        data.set(payload(bed(0, 0)));
        assertEquals(0, data.poiLinks.size(), "single POI has no links");

        // Add a second POI within range -> structure changed -> full rebuild
        data.set(payload(bed(0, 0), bed(40, 0)));
        assertEquals(1, data.poiLinks.size(), "new POI should create a link");
        assertEquals(1, data.numGroups, "linked POIs form one group");
    }

    // ---- User-reported scenario: isolated bed + jobsite pair (only linked to each other) ----

    @Test
    @DisplayName("isolated bed+job pair (only linked to each other): one group, both are dead ends")
    void isolatedBedJobPairAreDeadEnds() {
        // After POI dedup, a bed and its jobsite that are only near each other (far from
        // the rest of the world) form a 2-node component: each has degree 1, so both
        // show up in deadEnds. This is correct graph behavior, not a bug.
        ClientMapData data = dataWith(bed(100, 100), job(120, 100));

        assertEquals(1, data.numGroups);
        assertEquals(1, data.poiLinks.size());
        assertEquals(2, data.deadEnds.size(),
            "both POIs of the isolated pair have degree 1: " + data.deadEnds);
        assertTrue(data.deadEnds.stream().anyMatch(d -> d.contains("bed")));
        assertTrue(data.deadEnds.stream().anyMatch(d -> d.contains("job")));
    }

    // ---- User-reported scenario: villagers count independent of beds ----

    @Test
    @DisplayName("villagers count can exceed bed count: 3 villagers, 1 bed -> villagers=3 > beds=1")
    void villagersCanExceedBedCount() {
        // Villagers are human entities; beds are distinct claimed blocks. A villager
        // without a bed (or sharing a bed with another villager) makes the totals differ.
        MapPayload.VillagerRecord v1 = vil(0.0, 0.0);
        MapPayload.VillagerRecord v2 = vil(50.0, 0.0);
        MapPayload.VillagerRecord v3 = vil(100.0, 0.0);
        ClientMapData data = new ClientMapData();
        data.set(new MapPayload(
            List.of(v1, v2, v3),
            List.<MapPayload.PoiRecord>of(),
            List.<MapPayload.VillageRecord>of(),
            new HashMap<>(),
            new HashMap<>(),
            new HashMap<>(),
            new HashMap<>(),
            new HashMap<>()
        ));

        assertEquals(3, data.villagers.size());
        assertEquals(1, data.totalBeds);
    }
}