package bensvillagers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AreaEditTest {
    private final UUID id = UUID.randomUUID();
    private final ClientMapData data = new ClientMapData();

    private static RegionRecord area(UUID id, double x) {
        return new RegionRecord(id, "Farm", x, 0, 48);
    }

    private static MapPayload snapshot(RegionRecord... areas) {
        Map<UUID, RegionRecord> map = new java.util.HashMap<>();
        for (RegionRecord area : areas) map.put(area.id(), area);
        return new MapPayload(List.of(), List.of(), List.of(), Map.of(), Map.of(), Map.of(), Map.of(), map);
    }

    @AfterEach
    void clearPending() {
        NameSync.PENDING_REGIONS.clear();
    }

    @Test
    void deletedOrMovedAreasLeaveTheirSpotCleared(@TempDir Path dir) {
        Path file = dir.resolve(VillageStore.FILE_NAME);
        VillageStore store = new VillageStore(file);
        UUID other = UUID.randomUUID();
        store.setRegion(area(id, 0));
        store.setRegion(area(other, 1000));
        store.setRegion(new RegionRecord(other, "Renamed", 1000, 0, 48));
        assertFalse(store.isCleared(1000, 0, 64), "renaming clears nothing");
        assertTrue(store.removeRegion(id));
        assertTrue(store.removeRegion(id), "a repeated request still succeeds");
        store.setRegion(area(other, 2000));

        VillageStore reloaded = new VillageStore(file);
        assertTrue(reloaded.isCleared(60, 0, 64) && reloaded.isCleared(1000, 10, 64));
        assertFalse(reloaded.isCleared(70, 0, 64) || reloaded.isCleared(2000, 0, 64));
        assertEquals(1, reloaded.regionCount());
    }

    @Test
    void unconfirmedEditsSurviveAnOlderSnapshot() {
        data.set(snapshot(area(id, 0)));
        for (int i = 0; i < 2; i++) { // the first snapshot and later ones take different paths
            NameSync.setPendingRegion(id, new RegionEditPayload(id, RegionEditPayload.MOVE, "Farm", 30, 0, 48));
            data.set(snapshot(area(id, 0)));
            assertEquals(30, data.regionRecords.get(id).centerX());
            NameSync.setPendingRegion(id, new RegionEditPayload(id, RegionEditPayload.DELETE, "", 0, 0, 0));
            data.set(snapshot(area(id, 0)));
            assertTrue(data.regionRecords.isEmpty() && data.regionNames.isEmpty());
            data.reset();
        }
    }

    @Test
    void areasDeletedByOthersDisappearAndRefusedEditsComeBack() {
        data.set(snapshot(area(id, 0)));
        data.set(snapshot());
        assertTrue(data.regionRecords.isEmpty() && data.regionNames.isEmpty());
        data.set(snapshot(area(id, 0))); // the server still has it
        assertEquals(0, data.regionRecords.get(id).centerX());
    }
}
