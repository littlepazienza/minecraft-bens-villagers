package bensvillagers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Splits and merges through the server's own code: a large western half, a smaller eastern one
 * 79 blocks away, and one bed in between that joins them.
 */
class VillageSplitMergeTest {
    private static final UUID WEST_ID = new UUID(0, 1), EAST_ID = new UUID(0, 2);
    private static final MapPayload.PoiRecord NECK = bed(512, 600);
    private static final List<MapPayload.PoiRecord> WEST = row(332, 472), EAST = row(551, 671);

    @TempDir Path dir;
    private Path file;
    private VillageStore names;
    private ServerMapGatherer gatherer;

    @BeforeEach
    void setUp() {
        file = dir.resolve("names.properties");
        names = new VillageStore(file);
        // Stands in for the biome lookup, the only thing here that needs a world.
        Map<Integer, String> biomes = new HashMap<>() {
            @Override
            public String computeIfAbsent(Integer id, Function<? super Integer, ? extends String> lookup) {
                return "Savanna Village";
            }
        };
        gatherer = new ServerMapGatherer(null, names, biomes);
    }

    private static MapPayload.PoiRecord bed(double x, double z) {
        return new MapPayload.PoiRecord("bed", x, z, 1);
    }

    private static List<MapPayload.PoiRecord> row(int from, int to) {
        List<MapPayload.PoiRecord> out = new ArrayList<>();
        for (int x = from; x <= to; x += 20) out.add(bed(x, 600));
        return out;
    }

    @SafeVarargs
    private static List<VillageComputer.Village> villages(List<MapPayload.PoiRecord>... parts) {
        List<MapPayload.PoiRecord> all = new ArrayList<>();
        for (var part : parts) all.addAll(part);
        return VillageComputer.compute(all, List.of(), true);
    }

    /** One sync; returns the record of the village owning each given point. */
    private List<VillageRecord> sync(List<VillageComputer.Village> villages, boolean settled,
                                     MapPayload.PoiRecord... points) {
        List<VillageRecord> records = gatherer.resolveVillages(villages, settled);
        List<VillageRecord> out = new ArrayList<>();
        for (var point : points) {
            for (int i = 0; i < villages.size(); i++) {
                if (villages.get(i).pois().contains(point)) out.add(records.get(i));
            }
        }
        return out;
    }

    private void oneVillage() {
        var v = villages(WEST, List.of(NECK), EAST).getFirst();
        names.setVillage(new VillageRecord(WEST_ID, "torta ville", v.cx(), v.cz(), v.radius()));
        assertEquals(WEST_ID, sync(List.of(v), true, NECK).getFirst().id());
    }

    @Test
    void radiusCoversTheVillageAndFollowsMergeAndSplit() {
        for (var list : List.of(villages(WEST, EAST), villages(WEST, List.of(NECK), EAST))) {
            for (var v : list) {
                double farthest = 0;
                for (var p : v.pois()) farthest = Math.max(farthest, Math.hypot(p.x() - v.cx(), p.z() - v.cz()));
                assertEquals(Math.max(24, farthest + 8), v.radius(), 1e-6);
            }
        }
        assertEquals(2, villages(WEST, EAST).size());
        assertEquals(1, villages(WEST, List.of(NECK), EAST).size());
    }

    @Test
    void joiningTwoVillagesKeepsTheBiggerOne() throws Exception {
        var apart = villages(WEST, EAST);
        names.setVillage(new VillageRecord(WEST_ID, "torta ville", 402, 600, 78));
        names.setVillage(new VillageRecord(EAST_ID, "Village 1", 611, 600, 68));
        var before = sync(apart, true, WEST.getFirst(), EAST.getFirst());
        assertEquals(List.of(WEST_ID, EAST_ID), before.stream().map(VillageRecord::id).toList());

        var joined = villages(WEST, List.of(NECK), EAST);
        var after = sync(joined, true, WEST.getFirst(), EAST.getFirst());
        assertEquals(List.of(WEST_ID, WEST_ID), after.stream().map(VillageRecord::id).toList());
        assertEquals("torta ville", after.getFirst().name());
        assertEquals(joined.getFirst().radius(), after.getFirst().radius(), 1e-6);
        assertNull(names.village(EAST_ID));
        assertFalse(Files.readString(file).contains(EAST_ID.toString()));
    }

    @Test
    void splittingKeepsTheRecordOnTheBiggerHalfAndNamesTheOtherByDirection() throws Exception {
        oneVillage();
        for (int i = 0; i < 3; i++) {
            var split = sync(villages(WEST, EAST), true, WEST.getFirst(), EAST.getFirst());
            assertEquals(WEST_ID, split.get(0).id());
            assertEquals("torta ville", split.get(0).name());
            assertNotEquals(WEST_ID, split.get(1).id());
            assertEquals("torta ville · East", split.get(1).name());
            assertFalse(Files.readString(file).contains(split.get(1).id().toString()));
        }
        var joined = sync(villages(WEST, List.of(NECK), EAST), true, NECK).getFirst();
        assertEquals(WEST_ID, joined.id());
        assertEquals("torta ville", joined.name());
        assertEquals(1, names.allVillagesAndFragments().size());
    }

    @Test
    void splitHalfNeverShowsANameLeftBehindAtItsPosition() {
        oneVillage();
        var split = villages(WEST, EAST);
        for (var v : split) names.setVillageName(v.id(), "Old name"); // given to some earlier village here
        var shown = gatherer.customNames(split, gatherer.resolveVillages(split, true));
        assertEquals(java.util.Set.of("torta ville", "torta ville · East"), java.util.Set.copyOf(shown.values()));
    }

    @Test
    void halfLoadedVillagesNeverDeleteARecord() {
        names.setVillage(new VillageRecord(WEST_ID, "torta ville", 402, 600, 78));
        names.setVillage(new VillageRecord(EAST_ID, "Village 1", 611, 600, 68));
        sync(villages(WEST, EAST), true);
        sync(villages(WEST.subList(0, 3)), false);
        sync(villages(WEST, List.of(NECK), EAST), false);
        sync(villages(EAST), true); // the west is not loaded, which is not a merge
        assertNotNull(names.village(WEST_ID));
        assertNotNull(names.village(EAST_ID));
    }

    @Test
    void everyAreaBelongsToItsHalfAndToTheWholeVillage() {
        List<MapPayload.PoiRecord> everything = new ArrayList<>(WEST);
        everything.addAll(EAST);
        everything.add(NECK);
        for (double x : new double[] {340, 400, 470, 560, 610, 670}) {
            var members = everything.stream().filter(p -> Math.abs(p.x() - x) <= 48).toList();
            var whole = villages(everything).getFirst();
            assertTrue(VillageScope.of(whole.id(), whole.pois()).regionInScope(members), "joined, area at " + x);

            var apart = members.stream().filter(p -> p != NECK).toList();
            long owners = villages(WEST, EAST).stream()
                    .filter(v -> VillageScope.of(v.id(), v.pois()).regionInScope(apart)).count();
            assertEquals(1, owners, "split, area at " + x);
        }
    }
}
