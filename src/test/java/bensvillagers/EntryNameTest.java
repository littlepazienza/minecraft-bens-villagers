package bensvillagers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class EntryNameTest {
    private final ClientMapData data = new ClientMapData();
    private final UUID id = UUID.randomUUID();

    @Test
    void areaShowsItsNewNameUntilItIsDeleted() {
        var entry = new TownMapPanel.Entry(id, TownMapPanel.Kind.AREA, "Area 1");
        data.regionRecords.put(id, new RegionRecord(id, "Area 1", 0, 0, 48));
        assertEquals("Area 1", VillageQueries.entryName(data, entry));
        data.regionNames.put(id, "Farm");
        assertEquals("Farm", VillageQueries.entryName(data, entry));
        data.regionRecords.remove(id);
        assertNull(VillageQueries.entryName(data, entry));
    }

    @Test
    void villagerKeepsItsNameWhileUnloaded() {
        var entry = new TownMapPanel.Entry(id, TownMapPanel.Kind.VILLAGER, "Farmer (L1)");
        assertEquals("Farmer (L1)", VillageQueries.entryName(data, entry));
        data.villagerNames.put(id, "Bob");
        assertEquals("Bob", VillageQueries.entryName(data, entry));
    }
}
