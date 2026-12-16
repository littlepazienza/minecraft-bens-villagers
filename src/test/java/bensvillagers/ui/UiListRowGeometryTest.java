package bensvillagers.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Regression tests for the two-line row stack: line 2 must never overlap
 * line 1 and never spill past the row bottom, at any height/textScale.
 * (Pre-fix: {@code height - 10} overlapped line 1 by ~3px at the 20px
 * minimum card height — found by the headless layout audit.)
 */
class UiListRowGeometryTest {

    @Test
    void secondaryLineNeverOverlapsPrimary() {
        for (float ts = 1.0f; ts <= 1.35f; ts += 0.05f) {
            int glyph = Math.round(UiListRow.GLYPH_H * ts);
            for (int h = 8; h <= 60; h++) {
                if (!UiListRow.linesFit(h, ts)) continue;
                int y2 = UiListRow.secondaryY(h, ts);
                String ctx = "h=" + h + " ts=" + ts + " y2=" + y2;
                assertTrue(y2 >= UiTheme.PAD_SM + glyph + 1, "below line1: " + ctx);
                assertTrue(y2 + glyph <= h - 1, "inside row bottom: " + ctx);
            }
        }
    }

    @Test
    void tooShortRowsRefuseToStack() {
        // 20px at text factor 1.3 needs 4+12+1+12+1=30px — must not stack.
        assertTrue(!UiListRow.linesFit(20, 1.3f), "20px @1.3 cannot stack two lines");
        assertTrue(!UiListRow.linesFit(19, 1.0f), "19px @1.0 cannot stack (needs 24)");
        assertTrue(UiListRow.linesFit(24, 1.0f), "24px @1.0 exactly fits the stack");
        assertTrue(UiListRow.linesFit(26, 1.0f), "26px design card stacks");
    }

    @Test
    void secondaryYIsBottomAnchoredWhenRoomy() {
        // Roomy rows keep the meta line hugging the bottom (1px pad).
        assertTrue(UiListRow.secondaryY(26, 1.0f) + 9 <= 26 - 1, "26px row: meta inside");
        assertTrue(UiListRow.secondaryY(40, 1.0f) >= 14, "40px row: meta below line1");
    }
}
