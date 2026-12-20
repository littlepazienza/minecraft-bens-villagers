package bensvillagers;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bensvillagers.MapLayout.Rect;
import java.util.List;
import org.junit.jupiter.api.Test;

class TownMapPaneTest {
    private static final Rect TITLE = new Rect(TownMapPane.TITLE_X, TownMapPane.TITLE_Y, TownMapPane.TITLE_MAX_W, 9);
    private static final Rect INVENTORY_LABEL = new Rect(8, 72, 160, 9);
    private static final List<Rect> PARTS = List.of(TITLE, TownMapPane.NAME_FIELD,
            TownMapPane.MAP_BUTTON, TownMapPane.BOOK_BUTTON, INVENTORY_LABEL,
            new Rect(TownMapPane.INPUT_X - 1, TownMapPane.SLOTS_Y - 1, 18, 18), TownMapPane.ARROW,
            new Rect(TownMapPane.RESULT_X - 1, TownMapPane.SLOTS_Y - 1, 18, 18));

    @Test
    void everythingSitsInsideTheWindowAboveTheInventory() {
        for (Rect r : PARTS) {
            assertTrue(r.x() >= 4 && r.right() <= TownMapPane.WIDTH - 4, r.toString());
            assertTrue(r.y() >= 4 && r.bottom() < TownMapPane.INVENTORY_Y, r.toString());
        }
    }

    @Test
    void nothingOverlaps() {
        for (int i = 0; i < PARTS.size(); i++) {
            for (int j = i + 1; j < PARTS.size(); j++) {
                Rect a = PARTS.get(i), b = PARTS.get(j);
                assertFalse(a.x() < b.right() && b.x() < a.right() && a.y() < b.bottom() && b.y() < a.bottom(),
                        a + " overlaps " + b);
            }
        }
    }

    @Test
    void buttonsAreOnTheRightHandSide() {
        assertTrue(TownMapPane.MAP_BUTTON.x() > TownMapPane.WIDTH / 2);
        assertTrue(TownMapPane.BOOK_BUTTON.x() > TownMapPane.WIDTH / 2);
    }

    @Test
    void onlyInventoryAndHotbarSlotsShow() {
        // Vanilla InventoryMenu: armor 8-62, crafting 18-36, offhand 62, inventory 84-120, hotbar 142.
        for (int y : new int[] {8, 18, 26, 28, 36, 44, 62}) assertFalse(TownMapPane.showsSlotAt(y, false));
        for (int y : new int[] {84, 102, 120, 142}) assertTrue(TownMapPane.showsSlotAt(y, false));
    }

    @Test
    void theBlocksOwnSlotsShowOnlyAtTheBlock() {
        assertTrue(TownMapPane.showsSlotAt(TownMapPane.SLOTS_Y, true));
        assertFalse(TownMapPane.showsSlotAt(TownMapPane.SLOTS_Y, false));
    }

    @Test
    void panelPartsStayInsideItAndApart() {
        List<Rect> parts = new java.util.ArrayList<>(List.of(TownMapPane.SEARCH,
                TownMapPane.PAGE_BACK, TownMapPane.PAGE_FORWARD));
        for (int i = 0; i < TownMapPane.ROWS; i++) parts.add(TownMapPane.row(i));
        for (int i = 0; i < parts.size(); i++) {
            Rect a = parts.get(i);
            assertTrue(a.x() >= 8 && a.right() <= TownMapPane.PANEL_WIDTH - 8, a.toString());
            assertTrue(a.y() >= 8 && a.bottom() <= TownMapPane.HEIGHT - 8, a.toString());
            for (int j = i + 1; j < parts.size(); j++) {
                Rect b = parts.get(j);
                assertFalse(a.x() < b.right() && b.x() < a.right() && a.y() < b.bottom() && b.y() < a.bottom(),
                        a + " overlaps " + b);
            }
        }
    }

    @Test
    void panelSitsLeftOfTheWindowWithTabsOnScreen() {
        for (int width = TownMapPane.SIDE_BY_SIDE_MIN_WIDTH; width < 2000; width++) {
            int gap = TownMapPane.windowLeft(width, true) - TownMapPane.panelLeft(width) - TownMapPane.PANEL_WIDTH;
            assertTrue(gap >= 1 && gap <= 3, "gap " + gap + " at width " + width);
            // The selected tab shifts 2px further left; at the narrowest widths vanilla lets that run off screen too.
            assertTrue(TownMapPane.panelLeft(width) + TownMapPane.tab(0).x() >= 0, "tabs cut off at " + width);
            assertTrue(TownMapPane.windowLeft(width, true) + TownMapPane.WIDTH <= width, "window cut off at " + width);
        }
    }

    @Test
    void narrowScreensCenterThePanelInstead() {
        int width = TownMapPane.SIDE_BY_SIDE_MIN_WIDTH - 1;
        assertFalse(TownMapPane.sideBySide(width));
        assertTrue(TownMapPane.panelLeft(width) == (width - TownMapPane.PANEL_WIDTH) / 2);
    }

    @Test
    void pagesHoldEveryEntry() {
        assertTrue(TownMapPane.pageCount(0) == 1);
        assertTrue(TownMapPane.pageCount(4) == 1);
        assertTrue(TownMapPane.pageCount(5) == 2);
        assertTrue(TownMapPane.pageCount(15) == 4);
    }
}
