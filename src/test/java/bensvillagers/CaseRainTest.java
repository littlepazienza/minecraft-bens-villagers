package bensvillagers;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class CaseRainTest {
    @Test
    void fallsHardNearHimAndNotAtAllFarAway() {
        assertEquals(1, CaseRain.strength(0));
        assertEquals(1, CaseRain.strength(24));
        assertEquals(0.5f, CaseRain.strength(44), 0.001f);
        assertEquals(0, CaseRain.strength(64));
        assertEquals(0, CaseRain.strength(500));
    }

    @Test
    void neverLessThanTheRealRain() {
        assertEquals(0.7f, CaseRain.over(0.7f, 1));
        assertEquals(0, CaseRain.over(0, 1));
    }
}
