package bensvillagers.ui;

import bensvillagers.MapCanvas;
import net.minecraft.client.gui.Font;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Headless tests for the slim icon-button archetype (density pass). */
class SlimIconButtonTest {

    static final class Rec implements MapCanvas {
        final List<int[]> fills = new ArrayList<>();
        public void fill(int x1, int y1, int x2, int y2, int color) { fills.add(new int[]{x1, y1, x2, y2, color}); }
        public void outline(int x1, int y1, int x2, int y2, int color) {}
        public void text(Font f, String t, int x, int y, int c, boolean s) {}
        public void textScaled(Font f, String t, int x, int y, int c, boolean s, float sc) {}
        public void blit(Identifier t, int l, int tp, int r, int b) {}
        public void item(ItemStack stack, int x, int y) {}
        boolean filledWith(int color) { return fills.stream().anyMatch(f -> f[4] == color); }
    }

    @Test
    void faceSizeIsSlimAndFloored() {
        assertEquals(18, SlimIconButton.faceSize(1.0f));
        assertEquals(18, SlimIconButton.faceSize(2.0f)); // never above design
        assertEquals(14, SlimIconButton.faceSize(0.5f)); // floor: round(9)->14
        assertEquals(12, SlimIconButton.glyphSize(18)); // ~70% fill (18*7/10)
        assertEquals(8, SlimIconButton.glyphSize(10));  // glyph floor
    }

    @Test
    void hitboxExtendsBeyondFaceByPad() {
        SlimIconButton b = new SlimIconButton(10, 10, 18, UiIcons::drawPencil).withHitPad(3);
        assertTrue(b.contains(28, 19), "right pad zone hits");
        assertTrue(b.contains(7, 7), "corner pad zone hits");
        assertFalse(b.contains(32, 19), "beyond pad misses");
        assertEquals(18, b.width());
        assertEquals(18, b.height());
    }

    @Test
    void rendersFaceGlyphAndActiveUnderline() {
        Rec c = new Rec();
        new SlimIconButton(0, 0, 18, UiIcons::drawTrash).asDanger().asActive(true)
                .render(c, null, false);
        assertTrue(c.filledWith(UiTheme.DANGER), "danger face");
        assertTrue(c.filledWith(UiTheme.ACCENT), "active accent underline");
        assertTrue(c.fills.size() >= 6, "bevel + glyph fills recorded: " + c.fills.size());
    }

    @Test
    void trashGlyphIsDistinctFromClose() {
        // Regression (user 2026-12-15): delete reused the close X glyph.
        Rec trash = new Rec();
        UiIcons.drawTrash(trash, 0, 0, 14, 0xFFFFFFFF);
        Rec close = new Rec();
        UiIcons.drawClose(close, 0, 0, 14, 0xFFFFFFFF);
        assertFalse(trash.fills.isEmpty(), "trash draws");
        assertFalse(close.fills.isEmpty(), "close draws");
        // Trash has a full-width lid bar at ~1/5 height; close is diagonal-only.
        boolean trashLid = trash.fills.stream().anyMatch(f -> f[2] - f[0] >= 12 && f[1] >= 2 && f[1] <= 4);
        boolean closeLid = close.fills.stream().anyMatch(f -> f[2] - f[0] >= 12);
        assertTrue(trashLid, "trash lid bar present");
        assertFalse(closeLid, "close has no lid bar");
    }
}
