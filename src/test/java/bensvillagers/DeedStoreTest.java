package bensvillagers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DeedStoreTest {
    private static final UUID BOB = new UUID(1, 2);

    @TempDir Path dir;

    private VillageStore open() {
        return new VillageStore(dir.resolve(VillageStore.FILE_NAME));
    }

    @Test
    void deedsSurviveARestart() {
        Deed owned = new Deed(-5, 64, 12, Deed.Kind.BED, BOB, "Bob, the Elder");
        Deed blank = new Deed(1, 2, 3, Deed.Kind.JOB, null, "");
        assertTrue(open().setDeed(owned, null));
        assertTrue(open().setDeed(blank, null));
        assertEquals(List.of(owned, blank), open().allDeeds());
    }

    @Test
    void aPlaceHasOneDeedAndAMovedDeedLeavesTheOldPlace() {
        VillageStore store = open();
        store.setDeed(new Deed(0, 64, 0, Deed.Kind.BED, BOB, "Bob"), null);
        store.setDeed(new Deed(9, 64, 9, Deed.Kind.BED, null, ""), null);
        Deed next = new Deed(9, 64, 9, Deed.Kind.BED, BOB, "Bob");
        store.setDeed(next, store.deedOf(BOB, Deed.Kind.BED));
        assertEquals(List.of(next), store.allDeeds());
        assertNull(store.deedOf(BOB, Deed.Kind.JOB));
    }

    @Test
    void removingTwiceOnlyCountsOnce() {
        VillageStore store = open();
        Deed deed = new Deed(0, 64, 0, Deed.Kind.BED, BOB, "Bob");
        store.setDeed(deed, null);
        assertTrue(store.removeDeed(deed));
        assertFalse(store.removeDeed(deed));
        assertEquals(List.of(), open().allDeeds());
    }

    @Test
    void aBadLineIsSkipped() throws Exception {
        Files.writeString(dir.resolve(VillageStore.FILE_NAME),
                "deed.0=nonsense\ndeed.1=1,2,3,CHAIR,-,\ndeed.2=1,2,3,BED,-,\n");
        assertEquals(List.of(new Deed(1, 2, 3, Deed.Kind.BED, null, "")), open().allDeeds());
    }

    @Test
    void nothingChangesWhenSavingFails() {
        VillageStore store = new VillageStore(null);
        assertFalse(store.setDeed(new Deed(0, 0, 0, Deed.Kind.BED, BOB, "Bob"), null));
        assertEquals(List.of(), store.allDeeds());
    }

    @Test
    void anotherProgramReadingTheFileForAMomentDoesNotStopASave() throws Exception {
        VillageStore store = open();
        store.setDeed(new Deed(0, 64, 0, Deed.Kind.BED, null, ""), null);
        var reader = new java.io.FileInputStream(dir.resolve(VillageStore.FILE_NAME).toFile());
        Thread closes = new Thread(() -> {
            try (reader) {
                Thread.sleep(30);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        closes.start();
        assertTrue(store.setDeed(new Deed(9, 64, 9, Deed.Kind.BED, BOB, "Bob"), null));
        closes.join();
        assertEquals(2, open().allDeeds().size());
    }

    @Test
    void villagersWithoutABedComeFirst() {
        var ann = new TownMapPanel.Entry(new UUID(0, 1), TownMapPanel.Kind.VILLAGER, "Ann", false);
        var bob = new TownMapPanel.Entry(new UUID(0, 2), TownMapPanel.Kind.VILLAGER, "bob", true);
        var cat = new TownMapPanel.Entry(new UUID(0, 3), TownMapPanel.Kind.VILLAGER, "Cat", true);
        var list = new ArrayList<>(List.of(cat, ann, bob));
        list.sort(VillageQueries.VILLAGER_ORDER);
        assertEquals(List.of(bob, cat, ann), list);
    }
}
