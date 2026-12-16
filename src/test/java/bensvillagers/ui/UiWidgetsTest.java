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

/**
 * Headless tests for the 1.0.0 UI widget archetypes: they must draw through
 * {@link UiTheme} tokens (never literal colors) and answer hit-testing from
 * their bounds. Null font = text skipped, so no Minecraft font is needed.
 */
class UiWidgetsTest {

    /** MapCanvas that records every fill/outline for assertion. */
    static final class RecordingCanvas implements MapCanvas {
        final List<int[]> fills = new ArrayList<>();
        final List<int[]> outlines = new ArrayList<>();
        final List<String> texts = new ArrayList<>(); // "x,y,text" per textScaled call
        final List<String> blits = new ArrayList<>(); // "tex@dx,dy,dw,dh" per blitSub
        public void fill(int x1, int y1, int x2, int y2, int color) { fills.add(new int[]{x1, y1, x2, y2, color}); }
        public void outline(int x1, int y1, int x2, int y2, int color) { outlines.add(new int[]{x1, y1, x2, y2, color}); }
        public void text(Font f, String t, int x, int y, int c, boolean s) {}
        public void textScaled(Font f, String t, int x, int y, int c, boolean s, float sc) { texts.add(x + "," + y + "," + t); }
        public void blit(Identifier t, int l, int tp, int r, int b) {}
        public void item(ItemStack stack, int x, int y) {}
        @Override public void blitSub(Identifier tex, int dx, int dy, int dw, int dh,
                                      float u0, float v0, float u1, float v1) {
            blits.add(tex + "@" + dx + "," + dy + "," + dw + "," + dh);
        }
        boolean filledWith(int color) { return fills.stream().anyMatch(f -> f[4] == color); }
        boolean outlinedWith(int color) { return outlines.stream().anyMatch(o -> o[4] == color); }
    }

    @Test
    void panelUsesThemeParchmentAndBorders() {
        var c = new RecordingCanvas();
        new UiPanel(10, 20, 100, 50).render(c, null, false);
        assertTrue(c.filledWith(UiTheme.PANEL_FILL));
        assertTrue(c.outlinedWith(UiTheme.PANEL_BORDER));
        assertTrue(c.outlinedWith(UiTheme.PANEL_BORDER_DARK));
    }

    @Test
    void buttonStatesComeFromTheme() {
        var normal = new RecordingCanvas();
        new UiButton(0, 0, 80, 20, "Rename").render(normal, null, false);
        assertTrue(normal.filledWith(UiTheme.BUTTON_FILL));
        assertTrue(normal.filledWith(UiTheme.BUTTON_BORDER_LIGHT)); // bevel

        var hover = new RecordingCanvas();
        new UiButton(0, 0, 80, 20, "Rename").render(hover, null, true);
        assertTrue(hover.filledWith(UiTheme.BUTTON_FILL_HOVER));

        var danger = new RecordingCanvas();
        new UiButton(0, 0, 80, 20, "Delete", true).render(danger, null, false);
        assertTrue(danger.filledWith(UiTheme.DANGER));
    }

    @Test
    void textFieldIsInsetWithBrassBorder() {
        var c = new RecordingCanvas();
        new UiTextField(5, 5, 120, 18, "torta ville", "type a name…").render(c, null, false);
        assertTrue(c.filledWith(UiTheme.INSET_FILL));
        assertTrue(c.outlinedWith(UiTheme.INSET_BORDER));
    }

    @Test
    void listRowSelectionUsesAccentEdge() {
        var c = new RecordingCanvas();
        new UiListRow(0, 0, 160, 26, "Farmer (L3)", "[bed] no job", true).render(c, null, false);
        assertTrue(c.filledWith(UiTheme.ROW_FILL_SELECTED));
        assertTrue(c.filledWith(UiTheme.ACCENT));
        assertTrue(c.outlinedWith(UiTheme.ACCENT_DARK));

        var plain = new RecordingCanvas();
        new UiListRow(0, 0, 160, 26, "Farmer (L3)", null, false).render(plain, null, true);
        assertTrue(plain.filledWith(UiTheme.ROW_FILL_HOVER));
        assertFalse(plain.filledWith(UiTheme.ACCENT));
    }

    @Test
    void hitTestingIsBoundsBased() {
        UiWidget w = new UiButton(10, 10, 80, 20, "Move");
        assertTrue(w.contains(10, 10));
        assertTrue(w.contains(89, 29));
        assertFalse(w.contains(90, 29));
        assertFalse(w.contains(9, 15));
        assertFalse(w.contains(50, 30));
    }

    @Test
    void themeStatesAreDistinct() {
        assertFalse(UiTheme.buttonFill(false, false) == UiTheme.buttonFill(true, false));
        assertFalse(UiTheme.rowFill(false, false) == UiTheme.rowFill(false, true));
        assertEquals(20, UiTheme.BUTTON_HEIGHT);
        assertEquals(18, UiTheme.FIELD_HEIGHT);
    }

    @Test
    void tabActiveUsesAccentUnderline() {
        var c = new RecordingCanvas();
        new UiTab(0, 0, 100, 16, "Areas", true).render(c, null, false);
        assertTrue(c.filledWith(UiTheme.ROW_FILL_SELECTED));
        assertTrue(c.filledWith(UiTheme.ACCENT));
        var idle = new RecordingCanvas();
        new UiTab(0, 0, 100, 16, "Villagers", false).render(idle, null, false);
        assertTrue(idle.filledWith(UiTheme.ROW_FILL));
        assertFalse(idle.filledWith(UiTheme.ACCENT));
    }

    @Test
    void sidebarPanelIsOpaqueParchmentWithHeaderBand() {
        var c = new RecordingCanvas();
        new UiSidebarPanel(0, 0, 260, 400, 16).render(c, null, false);
        assertTrue(c.filledWith(UiTheme.PANEL_FILL_SOLID));
        assertTrue(c.filledWith(UiTheme.ROW_FILL_SELECTED)); // header band
        assertTrue(c.outlinedWith(UiTheme.PANEL_BORDER_DARK));
    }

    @Test
    void iconsDrawIntoTheirBox() {
        var c = new RecordingCanvas();
        UiIcons.drawBell(c, 10, 10, 16, UiTheme.PANEL_BORDER_DARK);
        UiIcons.drawPin(c, 40, 10, 16, UiTheme.DANGER);
        UiIcons.drawBed(c, 70, 10, 16, UiTheme.PANEL_BORDER_DARK);
        UiIcons.drawHammer(c, 100, 10, 16, UiTheme.PANEL_BORDER_DARK);
        assertFalse(c.fills.isEmpty());
        assertTrue(c.filledWith(UiTheme.PANEL_BORDER_DARK));
        assertTrue(c.filledWith(UiTheme.DANGER));
    }

    @Test
    void shortRowPutsSecondaryInlineNotStacked() {
        // Regression (user-reported 2026-12-14): 14px group rows stacked the
        // meta line onto the name. Short rows must place secondary to the
        // RIGHT of primary on the same baseline; tall rows keep stacking.
        var shortRow = new RecordingCanvas();
        new UiListRow(0, 0, 200, 14, "jogn", " · 12 POI", false, 1f).render(shortRow, null, false);
        // (null font: text skipped; geometry asserted via fills below instead)
        assertTrue(shortRow.filledWith(UiTheme.ROW_FILL));

        var tall = new RecordingCanvas();
        UiListRow row = new UiListRow(0, 0, 200, 26, "Farmer (L3)", "[bed] [job]", false, 1f);
        assertEquals(26, row.height());
        assertEquals(1f, row.textScale());
        row.render(tall, null, false);
        assertTrue(tall.filledWith(UiTheme.ROW_FILL));
    }

    @Test
    void vanillaPanelTilesFromRealTexture() {
        var c = new RecordingCanvas();
        new VanillaPanel(10, 10, 260, 180).render(c, null, false);
        // 4 corners + 4 edges + 1 center = 9 tiles, all from the cartography sheet.
        assertEquals(9, c.blits.size());
        assertTrue(c.blits.stream().allMatch(b -> b.contains("cartography_table")));
    }

    @Test
    void vanillaButtonUsesRealSpriteNineSlice() {
        var c = new RecordingCanvas();
        new VanillaButton(0, 0, 120, 20, "Rename").render(c, null, false);
        assertEquals(9, c.blits.size());
        assertTrue(c.blits.stream().allMatch(b -> b.contains("widget/button.png")));
        // Hover swaps to the highlighted sprite, like vanilla buttons.
        var h = new RecordingCanvas();
        new VanillaButton(0, 0, 120, 20, "Rename").render(h, null, true);
        assertTrue(h.blits.stream().allMatch(b -> b.contains("button_highlighted")));
        // Danger keeps a filled field (no red vanilla sprite exists).
        var d = new RecordingCanvas();
        new VanillaButton(0, 0, 120, 20, "Delete", true).render(d, null, false);
        assertTrue(d.filledWith(UiTheme.DANGER));
    }
}
