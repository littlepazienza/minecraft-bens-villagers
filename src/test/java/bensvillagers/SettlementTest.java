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
    void theRouteNeverNeedsALongWalk() {
        List<Spot> spots = new ArrayList<>();
        for (int x = 0; x <= 360; x += 15) spots.add(at(x, (x / 15) % 3 * 10));
        List<Spot> way = new Settlement(spots).route(2, 1, 358, 1, Set.of());
        assertEquals(spots.getFirst(), way.getFirst());
        assertEquals(spots.getLast(), way.getLast());
        for (int i = 1; i < way.size(); i++) {
            assertTrue(way.get(i).distance(way.get(i - 1).x(), way.get(i - 1).z()) <= 48);
        }
    }

    @Test
    void theRouteGoesAroundABlockedSpotOrEndsIfItCannot() {
        Spot a = at(0, 0), direct = at(40, 0), around1 = at(20, 40), around2 = at(60, 40), b = at(80, 0);
        Settlement village = new Settlement(List.of(a, direct, around1, around2, b));
        assertEquals(List.of(a, direct, b), village.route(0, 0, 80, 0, Set.of()));
        assertEquals(List.of(a, around1, around2, b), village.route(0, 0, 80, 0, Set.of(direct)));
        assertEquals(List.of(), village.route(0, 0, 80, 0, Set.of(direct, around2)));
    }

    @Test
    void nothingToWalkByGivesNoRoute() {
        assertEquals(List.of(), new Settlement(List.of(at(0, 0))).route(0, 0, 9, 9, Set.of(at(0, 0))));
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
