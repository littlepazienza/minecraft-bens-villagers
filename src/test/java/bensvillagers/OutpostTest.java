package bensvillagers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The keepsake a raider got away with. */
class OutpostTest {
    private static final UUID DEAD = new UUID(0, 1), RAIDER = new UUID(0, 2);

    @TempDir Path dir;

    private static Death carried() {
        return new Death(DEAD, "Ann", Death.Cause.RAID, Death.State.CARRIED, 1, 64, -3, 0, Death.NO_BED, 0, 12,
                false, false, false, RAIDER, null, null, -1, false, true, 1, 64, -3);
    }

    @Test
    void howLongTheyHaveBeenAloneIsSaved() {
        VillageStore store = new VillageStore(dir.resolve("names.properties"));
        store.setDeath(carried());
        store.setAloneSince(DEAD, 5000);
        VillageStore again = new VillageStore(dir.resolve("names.properties"));
        assertEquals(5000L, again.aloneSince(DEAD));
        again.setDeath(carried().heldBy(null).with(Death.State.TAKEN, 400, 0, 800));
        assertNull(new VillageStore(dir.resolve("names.properties")).aloneSince(DEAD));
    }

    @Test
    void theRaiderNoLongerHasItAndItCanBeFound() {
        Death taken = carried().heldBy(null).with(Death.State.TAKEN, 400, 0, 800);
        assertNull(taken.holder());
        assertTrue(taken.open());
        assertTrue(taken.with(Death.State.OUTPOST, 409, 80, 810).open());
        assertEquals(taken, Death.parse(DEAD, taken.write()));
        assertEquals(1, taken.sceneX());
    }
}
