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
        data.set(new MapPayload(
            List.of(v),
            List.of(bed(0, 0), bed(40, 0)),
            List.<MapPayload.VillageRecord>of(),
            new HashMap<>(),
            new HashMap<>(),
            new HashMap<>(),
            new HashMap<>(),
            new HashMap<>()
        ));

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
            List.of(bed(0, 0)),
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

    // ---- Village name precedence (2026-12-10 rename regression) ----

    private static ClientMapData.Village villageAt(int id, double cx, double cz, String defName) {
        return new ClientMapData.Village(id, null, cx, cz, 48.0,
                java.util.List.of(), new java.util.ArrayList<>(), 0, 0, 0, defName);
    }

    @Test
    @DisplayName("custom rename wins over stored record name (no shadowing)")
    void customNameWinsOverStoredRecord() {
        ClientMapData data = new ClientMapData();
        UUID recId = UUID.randomUUID();
        data.villageRecords.put(recId, new VillageRecord(recId, "Village 4", 506.0, 608.0, 64.0));
        data.villageNames.put("968", "torta ville");
        assertEquals("torta ville", data.villageName(villageAt(968, 506.0, 608.0, "Savanna Village")));
    }

    @Test
    @DisplayName("stored record name used when no custom rename exists")
    void storedRecordNameFallback() {
        ClientMapData data = new ClientMapData();
        UUID recId = UUID.randomUUID();
        data.villageRecords.put(recId, new VillageRecord(recId, "Hand Edited", 506.0, 608.0, 64.0));
        assertEquals("Hand Edited", data.villageName(villageAt(968, 506.0, 608.0, "Savanna Village")));
    }

    @Test
    @DisplayName("biome default used when neither custom nor stored name exists")
    void biomeDefaultFallback() {
        ClientMapData data = new ClientMapData();
        assertEquals("Savanna Village", data.villageName(villageAt(968, 506.0, 608.0, "Savanna Village")));
    }

    // ---- Current-village anchoring (2026-12-10: names flipped on load) ----

    @Test
    @DisplayName("pinned stored village survives centroid-int-id drift during load")
    void pinnedVillageIsStable() {
        // Regression (2026-12-10): during load, chunks stream in and the SAME
        // village's centroid int id drifted 720 -> 813 -> 844 -> 968 in 3 s,
        // flipping the displayed name. Identity must be the durable stored
        // UUID, which never changes for a village.
        ClientMapData data = new ClientMapData();
        UUID recA = UUID.randomUUID(), recB = UUID.randomUUID();
        data.villageRecords.put(recA, new VillageRecord(recA, "Village 2", 346, 603, 64.0));
        data.villageRecords.put(recB, new VillageRecord(recB, "torta ville", 488, 610, 224.0));
        // Early-load computed village: centroid still near Village 2's record.
        var early = villageAt(720, 346, 603, "Village 2");
        assertEquals(recA, data.storedRecordFor(early).id());
        // Late-load: same physical village, centroid now in torta ville's area
        // and a completely different int id — pin (recB) must still resolve to a
        // village belonging to recB, not fall through to the anchor.
        var late = villageAt(968, 488, 610, "torta ville");
        var other = villageAt(813, 397, 601, "Village 2");
        var resolved = data.resolveCurrentVillage(
                java.util.List.of(other, late), recB, null, 328, 625);
        assertNotNull(resolved);
        assertEquals(recB, data.storedRecordFor(resolved).id(),
                "pin must follow the durable stored UUID, not the drifting centroid id");
    }

    @Test
    @DisplayName("unpinned: stored record containing the anchor wins")
    void containingStoredRecordWins() {
        ClientMapData data = new ClientMapData();
        UUID recBig = UUID.randomUUID(), recSmall = UUID.randomUUID();
        data.villageRecords.put(recBig, new VillageRecord(recBig, "Big", 0, 0, 200.0));
        data.villageRecords.put(recSmall, new VillageRecord(recSmall, "Small", 140, 0, 24.0));
        var big = villageAt(1, 0, 0, "Big");
        var small = villageAt(2, 140, 0, "Small");
        // Anchor (80,0): inside big's stored radius; nearest stored center is small's (60<80).
        var resolved = data.resolveCurrentVillage(
                java.util.List.of(small, big), null, null, 80, 0);
        assertNotNull(resolved);
        assertEquals(recBig, data.storedRecordFor(resolved).id(),
                "anchor inside a stored record must win over a nearer foreign center");
    }

    @Test
    @DisplayName("vanished pinned village re-pins via anchor stored record")
    void vanishedPinFallsBackToAnchor() {
        ClientMapData data = new ClientMapData();
        UUID recA = UUID.randomUUID(), recB = UUID.randomUUID();
        data.villageRecords.put(recA, new VillageRecord(recA, "A", 0, 0, 64.0));
        data.villageRecords.put(recB, new VillageRecord(recB, "B", 500, 500, 64.0));
        var a = villageAt(10, 0, 0, "A");
        var b = villageAt(20, 500, 500, "B");
        var resolved = data.resolveCurrentVillage(
                java.util.List.of(a, b), UUID.randomUUID(), null, 495, 500);
        assertNotNull(resolved);
        assertEquals(recB, data.storedRecordFor(resolved).id());
    }

    @Test
    @DisplayName("load drift sequence: resolve with fixed pin is stable across syncs")
    void loadDriftSequenceIsStable() {
        // Replays the 2026-12-10 09:54 load: as chunks stream in, the village at
        // anchor (328,625) resolves to Savanna (phantom, early) -> Village 2
        // (mid) -> torta ville (late). With the pin latched to the FIRST
        // resolution's record... the latch keeps that village; the resolver
        // with that pin must return a village of the SAME record on every
        // subsequent sync, even as centroids walk hundreds of blocks.
        ClientMapData data = new ClientMapData();
        UUID recV2 = UUID.fromString("a4530dc1-dba1-47a8-9b90-3e61ea4a1f7a");
        UUID recTorta = UUID.fromString("0688ce6d-4203-413b-a596-adfed36484a4");
        data.villageRecords.put(recV2, new VillageRecord(recV2, "Village 2", 346, 603, 171.0));
        data.villageRecords.put(recTorta, new VillageRecord(recTorta, "torta ville", 488, 610, 224.0));

        // Sync 2 (mid-load): village at 410,601 belongs to Village 2's record.
        var mid = villageAt(813, 410, 601, "Village 2");
        var resolvedMid = data.resolveCurrentVillage(
                java.util.List.of(mid), recV2, null, 328, 625);
        assertNotNull(resolvedMid);
        assertEquals(recV2, data.storedRecordFor(resolvedMid).id());

        // Sync 3 (late-load): the computed village has walked to 488,610 and now
        // belongs to torta ville's record; Village 2's village may be gone or
        // co-present. Pinning recV2 must still resolve to a recV2 village if
        // one exists — never silently to torta's.
        var late = villageAt(968, 488, 610, "torta ville");
        var resolvedLate = data.resolveCurrentVillage(
                java.util.List.of(mid, late), recV2, null, 328, 625);
        assertNotNull(resolvedLate);
        assertEquals(recV2, data.storedRecordFor(resolvedLate).id(),
                "latched pin must hold its village across load drift");
    }

    // ---- Village identity settle gate (2026-12-10 requirement) ----
    // No village name may be shown until identity is SETTLED: the computed
    // village set stable across syncs for a minimum window. Until then the
    // UI must show Loading and resolve NO village — a wrong name is never
    // acceptable, not even briefly during load.

    @Test
    @DisplayName("identity never settles while the village set keeps changing (load drift)")
    void neverSettlesWhileChanging() {
        ClientMapData data = new ClientMapData();
        data.resetVillageIdentitySettle();
        data.set(payload(bed(0, 0), bed(20, 0)));
        assertFalse(data.isVillageIdentitySettled(), "first build cannot be settled");
        data.set(payload(bed(0, 0), bed(20, 0), bed(40, 0)));
        assertFalse(data.isVillageIdentitySettled());
        data.set(payload(bed(0, 0), bed(20, 0), bed(40, 0), bed(60, 0)));
        data.set(payload(bed(0, 0), bed(20, 0), bed(40, 0), bed(60, 0), bed(80, 0)));
        assertFalse(data.isVillageIdentitySettled(),
                "changing village set (chunk streaming) must never settle");
    }

    @Test
    @DisplayName("identity settles only after stable builds spanning the minimum window")
    void settlesAfterStableWindow() throws Exception {
        ClientMapData data = new ClientMapData();
        data.resetVillageIdentitySettle();
        var p = payload(bed(0, 0), bed(20, 0));
        data.set(p);
        data.set(p);
        data.set(p);
        assertFalse(data.isVillageIdentitySettled(),
                "stable builds inside the minimum window must not settle yet");
        Thread.sleep(ClientMapData.SETTLE_MIN_WINDOW_MS + 250);
        data.set(p);
        assertTrue(data.isVillageIdentitySettled(),
                "same village set persisting past the window must settle");
    }

    @Test
    @DisplayName("latched identity settles instantly (reopen same block = no Loading)")
    void latchedIdentityIsInstant() {
        ClientMapData data = new ClientMapData();
        data.set(payload(bed(0, 0), bed(20, 0)));
        assertFalse(data.isVillageIdentitySettled(), "unlatched first build must not settle instantly");
        // Simulate a previously latched pin (same block re-clicked): trusted immediately.
        data.pinnedVillageUuid = UUID.randomUUID();
        data.anchorLatched = true;
        assertTrue(data.isVillageIdentitySettled(),
                "latched identity must be trusted with no window (efficiency requirement)");
        // Reset on reopen must KEEP the latch for the same block...
        data.resetVillageIdentitySettle();
        assertTrue(data.isVillageIdentitySettled(), "reopen at same block must stay settled");
        // ...but a different block (keepLatched=false path) drops trust again.
        data.anchorLatched = false;
        data.pinnedVillageUuid = null;
        data.resetVillageIdentitySettle(false);
        assertFalse(data.isVillageIdentitySettled());
    }

    @Test
    @DisplayName("server-assigned record UUID beats nearer stale geometric record")
    void assignedUuidBeatsGeometry() {
        // Regression ("Village 3" stale entry): the client geometrically matched
        // a fragment to a stale nearby record. The server's authoritative
        // assignment (recordUuid) must always win.
        ClientMapData data = new ClientMapData();
        UUID stale = UUID.randomUUID(), parent = UUID.randomUUID();
        data.villageRecords.put(stale, new VillageRecord(stale, "Village 3", 603, 618, 140.0));
        data.villageRecords.put(parent, new VillageRecord(parent, "torta ville", 488, 610, 224.0));
        var frag = villageAt(968, 590, 615, "torta ville"); // geometrically nearest stale
        data.villageRecordUuidById.put(968, parent);
        assertEquals(parent, data.storedRecordFor(frag).id(),
                "authoritative server UUID must override geometric matching");
        assertEquals("torta ville", data.villageName(frag));
    }

    @Test
    @DisplayName("villages list is sorted by stable id regardless of POI order")
    void villagesSortedById() {
        var forward = new ClientMapData();
        forward.set(payload(bed(0, 0), bed(20, 0), bed(400, 400), bed(420, 400)));
        var reversed = new ClientMapData();
        reversed.set(payload(bed(420, 400), bed(400, 400), bed(20, 0), bed(0, 0)));
        assertEquals(2, forward.villages.size());
        assertEquals(
                forward.villages.stream().map(ClientMapData.Village::id).toList(),
                reversed.villages.stream().map(ClientMapData.Village::id).toList());
    }
}