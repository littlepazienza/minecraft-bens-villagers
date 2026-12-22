package bensvillagers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Who knows of a death, until it is in the book with its cause. */
class NewsTest {
    private static final UUID DEAD = new UUID(0, 1), SAW = new UUID(0, 2), HEARD = new UUID(0, 3), THIRD = new UUID(0, 4);

    @TempDir Path dir;

    private VillageStore store() {
        return new VillageStore(dir.resolve("names.properties"));
    }

    private static Death death() {
        return new Death(DEAD, "Ann", Death.Cause.FELL, Death.State.REMAINS, 1, 64, -3, 0, Death.NO_BED, 0, 12,
                false, false, false, null, null, null, -1, false, true, 1, 64, -3);
    }

    @Test
    void newsPassesOnBothWaysAndIsSaved() {
        VillageStore store = store();
        store.setWitnesses(DEAD, Set.of(SAW));
        store.setDeath(death());
        store.shareNews(HEARD, SAW);
        store.shareNews(HEARD, THIRD);
        assertEquals(List.of(DEAD), store().newsOf(THIRD));
        assertEquals(List.of(DEAD), store().newsOf(SAW));
        assertTrue(store().newsOf(DEAD).isEmpty());
    }

    @Test
    void nobodyKnowsWhatNobodySaw() {
        VillageStore store = store();
        store.setWitnesses(DEAD, Set.of());
        store.setDeath(death());
        store.shareNews(SAW, HEARD);
        assertTrue(store.newsOf(SAW).isEmpty() && store.newsOf(HEARD).isEmpty());
    }

    /** Found at the bed the cause is still open, so a witness can still tell. */
    @Test
    void newsLastsUntilTheCauseIsInTheBook() {
        VillageStore store = store();
        store.setWitnesses(DEAD, Set.of(SAW));
        store.setDeath(death().markNoted());
        assertEquals(List.of(DEAD), store.newsOf(SAW));
        store.setDeath(death().markNoted().markKnown());
        assertTrue(store.newsOf(SAW).isEmpty());
        assertTrue(store().newsOf(SAW).isEmpty());
    }

    @Test
    void aReportIsSoldOnceToEachPlayer() {
        VillageStore store = store();
        store.setDeath(death());
        store.setSoldTo(DEAD, SAW);
        assertTrue(store().isSoldTo(DEAD, SAW));
        assertTrue(!store().isSoldTo(DEAD, HEARD));
        store.setSoldTo(DEAD, HEARD);
        assertTrue(store().isSoldTo(DEAD, SAW) && store().isSoldTo(DEAD, HEARD));
        store.clearSold(DEAD);
        assertTrue(!store.isSoldTo(DEAD, SAW));
    }

    @Test
    void whoeverIsBackIsNoLongerNews() {
        VillageStore store = store();
        store.setWitnesses(DEAD, Set.of(SAW));
        store.setDeath(death().with(Death.State.BACK));
        assertTrue(store.newsOf(SAW).isEmpty());
    }
}
