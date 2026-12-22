package bensvillagers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import org.junit.jupiter.api.Test;

class DeathTest {
    private static Death on(long day, int n) {
        return new Death(new UUID(0, n), "V" + n, Death.Cause.FELL, Death.State.REMAINS, 1, 2, 3, 0, Death.NO_BED, 0, day,
                true, false, false, null, null, null, -1, true, true, 1, 2, 3);
    }

    @Test
    void theBookHasTheLatestDeathFirst() {
        Death a = on(4, 1), b = on(7, 2), c = on(5, 3), d = on(7, 4);
        assertEquals(java.util.List.of(d, b, c, a), Deaths.latestFirst(java.util.List.of(a, b, c, d)));
    }

    private static final UUID ANN = UUID.fromString("00000000-0000-0000-0000-000100000002");
    private static final UUID ZOMBIE = UUID.fromString("00000000-0000-0000-0000-000300000002");
    private static final UUID PLAYER = UUID.fromString("e4ac7d31-0311-3306-bf41-92ae317dd453");

    private static Death ann() {
        return new Death(ANN, "Ann, of the mill", Death.Cause.ZOMBIE, Death.State.CARRIED, 1, 64, -3,
                5, 65, 7, 12, false, false, false, ZOMBIE, null, null, -1, false, true, 1, 64, -3);
    }

    @Test
    void savesAndLoadsEverything() {
        Death death = ann().markNoted().markMapped();
        assertEquals(death, Death.parse(ANN, death.write()));
        Death killed = new Death(ANN, "Ann", Death.Cause.PLAYER, Death.State.REMAINS, 1, 2, 3,
                0, Death.NO_BED, 0, 4, true, false, true, null, PLAYER, "DevTester", 9, true, false, -40, 63, 7);
        assertEquals(killed, Death.parse(ANN, killed.write()));
        assertFalse(killed.hasBed());
    }

    @Test
    void namesMayHoldCommas() {
        assertEquals("Ann, of the mill", Death.parse(ANN, ann().write()).name());
    }

    @Test
    void onlyThingsStillToFindAreOpen() {
        assertTrue(ann().open());
        assertTrue(ann().with(Death.State.WITCH).open());
        assertFalse(ann().with(Death.State.GONE).open());
        assertFalse(ann().with(Death.State.BACK).open());
        assertFalse(ann().ritualOn(13, 0, 0, 0).open());
    }

    @Test
    void taintedRemainsLeaveTheHolder() {
        Death tainted = ann().tainted(4, 5, 6);
        assertTrue(tainted.tainted());
        assertEquals(Death.State.REMAINS, tainted.state());
        assertEquals(null, tainted.holder());
        assertEquals(4, tainted.x());
    }

    /** From before there were inspectors: what was in the book keeps its cause and its place. */
    @Test
    void readsDeathsFromTheFirstVersion() {
        String line = "DROWNED,REMAINS,65,48,173,5,65,7,12,%s,-,-,-,-1,Ann";
        Death noted = Death.parse(ANN, line.formatted("NM"));
        assertTrue(noted.noted() && noted.mapped() && noted.known() && noted.found());
        assertEquals(65, noted.sceneX());
        assertFalse(Death.parse(ANN, line.formatted("")).known());
    }

    @Test
    void theDrownedAreLostUntilFound() {
        Death gone = ann().driftedTo(30, 50, 40, 1, 62, -3).markNoted().markKnown();
        assertTrue(gone.lost());
        assertEquals(gone, Death.parse(ANN, gone.write()));
        assertFalse(gone.markFound().lost());
        assertFalse(gone.with(Death.State.RECOVERED).lost());
        assertEquals(1, gone.markFound().sceneX());
    }

    @Test
    void rejectsOtherLines() {
        assertThrows(IllegalArgumentException.class, () -> Death.parse(ANN, "1,2,3,BED,-,Ann"));
    }
}
