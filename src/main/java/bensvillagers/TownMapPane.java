package bensvillagers;

import bensvillagers.MapLayout.Rect;

/**
 * Geometry of the Town Map block's container window, in pixels from the window's
 * top-left corner. Pure numbers, so overlaps are unit-testable without a game.
 *
 * <p>Slots and labels sit where the loom has them. The book button mirrors the crafting
 * table's recipe button (5px in from the edge, 34px down) on the right-hand side.
 */
final class TownMapPane {
    static final int WIDTH = 176;
    static final int HEIGHT = 166;

    static final int TITLE_X = 8;
    static final int TITLE_Y = 6;
    static final int TITLE_MAX_W = 138;

    static final Rect NAME_FIELD = new Rect(8, 20, 110, 16);
    static final Rect MAP_BUTTON = new Rect(151, 14, 20, 18);
    static final Rect BOOK_BUTTON = new Rect(151, 34, 20, 18);

    /** The block's own slots, under the name field: a book, an arrow, and the deed book. */
    static final int SLOTS_Y = 48;
    static final int INPUT_X = 24;
    static final int RESULT_X = 86;
    static final Rect ARROW = new Rect(52, 49, 22, 15);

    /** First row of the player's inventory; armor, crafting and offhand slots are all above it. */
    static final int INVENTORY_Y = 84;

    // ---- Side panel, in pixels from the panel's own top-left corner. Vanilla recipe book numbers. ----

    static final int PANEL_WIDTH = 147;
    /** Below this screen width vanilla shows the book in place of the window instead of beside it. */
    static final int SIDE_BY_SIDE_MIN_WIDTH = 379;

    static final Rect SEARCH = new Rect(25, 13, 81, 14);
    static final Rect PAGE_BACK = new Rect(38, 137, 12, 17);
    static final Rect PAGE_FORWARD = new Rect(93, 137, 12, 17);
    static final int PAGE_TEXT_X = 73;
    static final int PAGE_TEXT_Y = 141;
    /** Vanilla has five squares across; here one square plus the entry's name fills that width. */
    static final int ROWS = 4;
    static final int ROW_TEXT_X = 29;

    static Rect tab(int index) {
        return new Rect(-30, 3 + 27 * index, 35, 27);
    }

    static Rect row(int index) {
        return new Rect(11, 31 + 25 * index, 125, 25);
    }

    static int pageCount(int entries) {
        return Math.max(1, (entries + ROWS - 1) / ROWS);
    }

    static boolean sideBySide(int screenWidth) {
        return screenWidth >= SIDE_BY_SIDE_MIN_WIDTH;
    }

    static int windowLeft(int screenWidth, boolean panelOpen) {
        return panelOpen && sideBySide(screenWidth)
                ? 177 + (screenWidth - WIDTH - 200) / 2 : (screenWidth - WIDTH) / 2;
    }

    static int panelLeft(int screenWidth) {
        return (screenWidth - PANEL_WIDTH) / 2 - (sideBySide(screenWidth) ? 86 : 0);
    }

    private TownMapPane() {}

    /** @param atBlock false when opened away from a block, where the menu is the player's own inventory */
    static boolean showsSlotAt(int slotY, boolean atBlock) {
        return atBlock || slotY >= INVENTORY_Y;
    }
}
