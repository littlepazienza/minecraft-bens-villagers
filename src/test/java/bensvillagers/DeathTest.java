package bensvillagers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import org.junit.jupiter.api.Test;

class DeathTest {
    private static final UUID ANN = UUID.fromString("00000000-0000-0000-0000-000100000002");
    private static final UUID ZOMBIE = UUID.fromString("00000000-0000-0000-0000-000300000002");
    private static final UUID PLAYER = UUID.fromString("e4ac7d31-0311-3306-bf41-92ae317dd453");

    private static Death ann() {
        return new Death(ANN, "Ann, of the mill", Death.Cause.ZOMBIE, Death.State.CARRIED, 1, 64, -3,
                5, 65, 7, 12, false, false, false, ZOMBIE, null, null, -1);
    }

    @Test
    void savesAndLoadsEverything() {
        Death death = ann().markNoted().markMapped();
        assertEquals(death, Death.parse(ANN, death.write()));
        Death killed = new Death(ANN, "Ann", Death.Cause.PLAYER, Death.State.REMAINS, 1, 2, 3,
                0, Death.NO_BED, 0, 4, true, false, true, null, PLAYER, "DevTester", 9);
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

    @Test
    void rejectsOtherLines() {
        assertThrows(IllegalArgumentException.class, () -> Death.parse(ANN, "1,2,3,BED,-,Ann"));
    }
}
