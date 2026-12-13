package bensvillagers;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Hardening tests for {@link VillageStore} (2026-12-10 rename regression):
 * village radius is computed and must NOT persist (region radius must), bad/
 * partial lines must be skipped (not materialized as phantom records at 0,0),
 * saves must leave a .bak and never clobber on a failed load, and
 * renameVillage must update BOTH the int-keyed custom name and the matched
 * durable record in one save.
 */
@DisplayName("VillageStore hardening")
class VillageStoreTest {

    private static final UUID V1 = UUID.fromString("11111111-2222-3333-4444-555555555555");

    @Test
    void villageRadiusIsComputedNeverPersisted(@TempDir Path dir) throws Exception {
        // REQUIREMENT (2026-12-10): village radius is computed from POIs every
        // sync and must NEVER be written to the file. Region radius IS persisted
        // (user-edited geography) — assert both sides of that distinction.
        Path file = dir.resolve("worldmap_names.properties");
        VillageStore store = new VillageStore(file);
        assertTrue(store.setVillage(new VillageRecord(V1, "Big Village", 100.0, 200.0, 205.4)));
        UUID r1 = UUID.randomUUID();
        assertTrue(store.setRegion(new RegionRecord(r1, "Area", 0.0, 0.0, 48.0)));

        String text = Files.readString(file);
        assertFalse(text.contains(V1 + ".radius"), "village radius must NOT be persisted:\n" + text);
        assertTrue(text.contains(r1 + ".radius=48.0"), "region radius MUST round-trip:\n" + text);

        VillageStore reloaded = new VillageStore(file);
        VillageRecord rec = reloaded.village(V1);
        assertNotNull(rec);
        assertEquals(VillageRecord.DEFAULT_RADIUS, rec.radius(), 0.001,
                "reloaded village radius is the loader default; the gatherer recomputes it");
        assertEquals("Big Village", rec.name());
        assertEquals(48.0, reloaded.region(r1).radius(), 0.001);
    }

    @Test
    void partialVillageRecordIsSkippedNotPhantom(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("worldmap_names.properties");
        Files.writeString(file, """
                village.%s.name=Half Written
                """.formatted(V1));
        VillageStore store = new VillageStore(file);
        assertNull(store.village(V1), "incomplete record (no cx/cz) must not materialize");
        assertEquals(0, store.villageCount());
    }

    @Test
    void badLinesDoNotAbortLoad(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("worldmap_names.properties");
        Files.writeString(file, """
                village.968=torta ville
                village.not-a-uuid.name=broken
                village.%s.cx=NaN-ish
                village.%s.name=Good Village
                village.%s.cx=506.5
                village.%s.cz=608.5
                village.%s.radius=64.0
                region.badline
                villager.%s=alice
                """.formatted(V1, V1, V1, V1, V1, UUID.randomUUID()));
        VillageStore store = new VillageStore(file);
        assertEquals("torta ville", store.villageName(968));
        VillageRecord rec = store.village(V1);
        assertNotNull(rec, "good lines after bad lines must still load");
        assertEquals("Good Village", rec.name());
        assertEquals(506.5, rec.centerX(), 0.001);
    }

    @Test
    void saveLeavesBackupOfPreviousGoodFile(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("worldmap_names.properties");
        VillageStore store = new VillageStore(file);
        assertTrue(store.setVillageName(1, "first"));
        assertTrue(store.setVillageName(1, "second"));
        Path bak = dir.resolve("worldmap_names.properties.bak");
        assertTrue(Files.isRegularFile(bak), ".bak must exist after second save");
        assertTrue(Files.readString(bak).contains("=first"), ".bak holds the previous good state");
        assertTrue(Files.readString(file).contains("=second"));
    }

    @Test
    void missingMainFileFallsBackToBackup(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("worldmap_names.properties");
        VillageStore store = new VillageStore(file);
        assertTrue(store.setVillageName(7, "from backup"));
        assertTrue(store.setVillageName(7, "from backup")); // ensure .bak exists
        Files.delete(file);
        VillageStore reloaded = new VillageStore(file);
        assertEquals("from backup", reloaded.villageName(7));
    }

    @Test
    void renameVillageUpdatesBothStores(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("worldmap_names.properties");
        VillageStore store = new VillageStore(file);
        assertTrue(store.setVillage(new VillageRecord(V1, "Village 4", 506.0, 608.0, 64.0)));
        store.linkComputedVillage(968, V1);

        assertTrue(store.renameVillage(968, "torta ville"));
        assertEquals("torta ville", store.villageName(968));
        assertEquals("torta ville", store.village(V1).name());

        String text = Files.readString(file);
        assertTrue(text.contains("village.968=torta ville"), text);
        assertTrue(text.contains(V1 + ".name=torta ville"), text);
        assertFalse(text.contains(V1 + ".radius="), "village radius is computed, never persisted: " + text);

        // Clearing the rename clears both stores (display falls back to biome default).
        assertTrue(store.renameVillage(968, ""));
        assertNull(store.villageName(968));
        assertEquals("", store.village(V1).name());
    }

    @Test
    void renameWithoutLinkStillPersistsIntName(@TempDir Path dir) {
        Path file = dir.resolve("worldmap_names.properties");
        VillageStore store = new VillageStore(file);
        assertTrue(store.renameVillage(42, "lonely rename"));
        assertEquals("lonely rename", new VillageStore(file).villageName(42));
    }

    @Test
    void splitFragmentIsTransientAndPromotionPersists(@TempDir Path dir) throws Exception {
        // 2026-12-12 split requirement: a split-off half inherits the parent
        // NAME via a transient record that must NEVER reach the file; only a
        // user rename promotes it to a durable record.
        Path file = dir.resolve("worldmap_names.properties");
        VillageStore store = new VillageStore(file);
        assertTrue(store.setVillage(new VillageRecord(V1, "torta ville", 488.0, 610.0, 224.0)));
        store.linkComputedVillage(555, V1);

        UUID fragId = UUID.randomUUID();
        store.setTransientVillage(new VillageRecord(fragId, "torta ville", 351.0, 603.0, 61.0));
        store.linkComputedVillage(777, fragId);

        // Transient: visible to matching/payload, absent from durable set and FILE.
        assertEquals(1, store.allVillages().size());
        assertEquals(2, store.allVillagesAndFragments().size());
        assertTrue(store.isTransientVillage(fragId));
        String text = Files.readString(file);
        assertFalse(text.contains(fragId.toString()), "transient fragment must not be persisted:\n" + text);

        // User renames the fragment -> promoted to durable, persisted.
        assertTrue(store.renameVillage(777, "west torta"));
        assertFalse(store.isTransientVillage(fragId));
        assertEquals("west torta", store.village(fragId).name());
        assertTrue(Files.readString(file).contains(fragId + ".name=west torta"));

        // Dropping a transient (remerge) leaves no file trace.
        UUID frag2 = UUID.randomUUID();
        store.setTransientVillage(new VillageRecord(frag2, "torta ville", 603.0, 618.0, 140.0));
        String before = Files.readString(file);
        store.dropTransientVillage(frag2);
        assertNull(store.villageRecordAny(frag2));
        assertFalse(Files.readString(file).contains(frag2.toString()));
        assertEquals(before, Files.readString(file), "transient drop must not touch the file");
    }

    @Test
    void mergeAbsorptionDeletesSmallerRecordFromFile(@TempDir Path dir) throws Exception {
        // Requirement: bigger village absorbs smaller; only the smaller
        // village's saved fields are deleted.
        Path file = dir.resolve("worldmap_names.properties");
        VillageStore store = new VillageStore(file);
        UUID smaller = UUID.fromString("57a7c94e-1b24-40ae-8af4-083d1975ea56");
        assertTrue(store.setVillage(new VillageRecord(V1, "torta ville", 488.0, 610.0, 224.0)));
        assertTrue(store.setVillage(new VillageRecord(smaller, "Village 3", 603.0, 618.0, 140.0)));
        String k = VillageStore.poiKey("bed", 603, 618);
        store.assignPoiToVillage(k, smaller);
        assertEquals(smaller, store.villageForPoi(k));
        // Legacy int-keyed name linked to the smaller record must die with it —
        // merge absorption is irreversible, no resurrection vectors.
        store.linkComputedVillage(1030, smaller);
        assertTrue(store.setVillageName(1030, "Village 3"));

        assertTrue(store.deleteVillageRecord(smaller));
        assertNull(store.villageName(1030), "absorbed village's int-keyed name must be deleted too");
        assertNull(store.village(smaller));
        assertNull(store.villageForPoi(k), "absorbed village lineage must be cleared");
        String text = Files.readString(file);
        assertFalse(text.contains(smaller.toString()), "absorbed record must leave the file:\n" + text);
        assertTrue(text.contains(V1 + ".name=torta ville"), "survivor record untouched:\n" + text);
    }

    @Test
    void villageNamesAreUnique(@TempDir Path dir) throws Exception {
        // Requirement (2026-12-12): two villages can never share a name.
        Path file = dir.resolve("worldmap_names.properties");
        VillageStore store = new VillageStore(file);
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID();
        assertTrue(store.setVillage(new VillageRecord(a, "torta ville", 0, 0, 64.0)));
        assertTrue(store.setVillage(new VillageRecord(b, "torta ville", 100, 0, 64.0)));
        assertEquals("torta ville (2)", store.village(b).name());
        // Case-insensitive collision also suffixed.
        assertTrue(store.setVillage(new VillageRecord(c, "TORTA VILLE", 200, 0, 64.0)));
        assertEquals("TORTA VILLE (3)", store.village(c).name());
        // Re-saving an unchanged name is stable (excludeId).
        assertTrue(store.setVillage(new VillageRecord(a, "torta ville", 0, 0, 64.0)));
        assertEquals("torta ville", store.village(a).name());
        // Rename onto an existing name gets suffixed, never duplicated.
        store.linkComputedVillage(42, b);
        assertTrue(store.renameVillage(42, "torta ville"));
        assertEquals("torta ville (2)", store.village(b).name());
    }

    @Test
    void staleCounterRequiresSustainedAbsenceAndResetsOnPresence(@TempDir Path dir) {
        // Stale GC must never delete on a single absent sync (chunks may still
        // be loading), and any owning sync resets the counter.
        VillageStore store = new VillageStore(dir.resolve("worldmap_names.properties"));
        UUID rec = UUID.randomUUID();
        for (int i = 1; i < VillageStore.STALE_SYNC_LIMIT; i++) {
            assertFalse(store.noteVillageAbsent(rec), "sync " + i + " must not trigger GC yet");
        }
        store.noteVillagePresent(rec);
        for (int i = 1; i < VillageStore.STALE_SYNC_LIMIT; i++) {
            assertFalse(store.noteVillageAbsent(rec), "counter must have reset on presence");
        }
        assertTrue(store.noteVillageAbsent(rec), "sustained absence must trigger GC");
    }

    @Test
    void newlineInNameCannotCorruptFile(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("worldmap_names.properties");
        VillageStore store = new VillageStore(file);
        assertTrue(store.setVillageName(5, "evil\nvillage.6=pwned"));
        List<String> lines = Files.readAllLines(file);
        assertEquals(1, lines.stream().filter(l -> l.startsWith("village.5=")).count());
        assertEquals(0, lines.stream().filter(l -> l.startsWith("village.6=")).count());
        assertEquals("evil village.6=pwned", new VillageStore(file).villageName(5));
    }
}
