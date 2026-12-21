package bensvillagers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bensvillagers.Settlement.Spot;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SettlementTest {
    private static final UUID ANN = new UUID(1, 1), BOB = new UUID(1, 2);

    @TempDir Path dir;

    private static Spot at(int x, int z) {
        return new Spot(x, 64, z, true);
    }

    @Test
    void aLongChainIsOneVillageAndAGapSplitsIt() {
        List<Spot> spots = new ArrayList<>();
        for (int x = 0; x <= 400; x += 40) spots.add(at(x, 0));
        spots.add(at(449, 0));
        List<Settlement> villages = Settlement.group(spots);
        assertEquals(List.of(1, 11), villages.stream().map(s -> s.spots.size()).sorted().toList());
    }

    @Test
    void aSpareBedDeepBelowIsNotPartOfTown() {
        Spot house = new Spot(0, 64, 0, true), spare = new Spot(3, 66, 2, true), cellar = new Spot(5, -7, 5, true);
        Settlement village = new Settlement(List.of(house, spare, cellar));
        village.used = Set.of(house);
        assertTrue(village.isInTown(spare));
        assertFalse(village.isInTown(cellar));
    }

    @Test
    void residentsAndUndeliveredDeedsSurviveARestart() {
        VillageStore store = new VillageStore(dir.resolve(VillageStore.FILE_NAME));
        Resident ann = new Resident(ANN, -5, 64, 9, true, false, false, 12, "Ann, the Elder");
        Resident bob = new Resident(BOB, 1, 2, 3, false, true, false, -1, "");
        store.putResident(ann);
        store.putResident(bob);
        store.saveResidents();
        Deed waiting = new Deed(1, 2, 3, Deed.Kind.JOB, ANN, "Ann", false);
        store.setDeed(waiting, null);
        VillageStore again = new VillageStore(dir.resolve(VillageStore.FILE_NAME));
        assertEquals(Set.of(ann, bob), Set.copyOf(again.allResidents()));
        assertEquals(List.of(waiting), again.allDeeds());
    }

    @Test
    void deedsFromBeforeDeliveriesAreInForce() throws Exception {
        Files.writeString(dir.resolve(VillageStore.FILE_NAME), "deed.0=1,2,3,BED," + ANN + ",Ann\n");
        Deed deed = new VillageStore(dir.resolve(VillageStore.FILE_NAME)).allDeeds().getFirst();
        assertTrue(deed.delivered());
    }

    @Test
    void onlyAChangeWorthSavingCounts() {
        Resident ann = new Resident(ANN, 0, 64, 0, true, false, false, 3, "Ann");
        assertTrue(new Resident(ANN, 50, 70, 9, true, false, false, 3, "Ann").sameAs(ann));
        assertFalse(ann.seenOn(4).sameAs(ann));
        assertFalse(ann.sameAs(null));
    }
}
