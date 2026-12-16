package bensvillagers;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pure-logic tests for client settings parsing/defaults (no disk writes except toggle's save to the test cwd config dir). */
class ModSettingsTest {

    @Test
    void parseBoolAcceptsCommonSpellings() {
        assertTrue(ModSettings.parseBool("true", false));
        assertTrue(ModSettings.parseBool("TRUE", false));
        assertTrue(ModSettings.parseBool("1", false));
        assertTrue(ModSettings.parseBool(" yes ", false));
        assertTrue(ModSettings.parseBool("on", false));
        assertFalse(ModSettings.parseBool("false", true));
        assertFalse(ModSettings.parseBool("0", true));
        assertFalse(ModSettings.parseBool("off", true));
        // Garbage/missing falls back instead of guessing.
        assertTrue(ModSettings.parseBool("banana", true));
        assertFalse(ModSettings.parseBool(null, false));
        assertTrue(ModSettings.parseBool(null, true));
    }

    @Test
    void defaultsAreSensible() {
        var s = new ModSettings();
        assertFalse(s.hints()); // user 2026-12-15: hints default OFF
        assertTrue(s.groupLabels());
        assertTrue(s.hoverTooltips());
        assertFalse(s.highContrast());
        assertFalse(s.largeText());
        assertEquals(1.0f, s.textScaleFactor());
    }

    @Test
    void largeTextScalesText() {
        var s = new ModSettings();
        s.setLargeText(true);
        assertEquals(1.3f, s.textScaleFactor());
        assertTrue(s.valueOf("largeText"));
        assertFalse(s.valueOf("nope"));
    }
}
