package bensvillagers;

/**
 * Pure vertical layout of the sidebar (crafting recipe-book style):
 * tabs, search field, scrolling list, and a one-line status block at the
 * bottom. Legend is OFF this view (the crafting recipe book has none).
 * Extracted from the render path so density/overlap invariants can be
 * stress-tested headlessly ({@code SidebarLayoutTest}).
 */
public final class SidebarLayout {

    private SidebarLayout() {
    }

    /** Measures a string's width in GUI px at the CURRENT text factor. */
    @FunctionalInterface
    public interface TextMeasure {
        int width(String s);
    }

    public record Computed(
            int tabH, int tabGap, int tabW,
            int searchH,
            int listTop,         // absolute Y (relative to sidebar top)
            int listHeight,      // >= minimum list sliver
            int statusTop,       // absolute Y
            int statusHeight,
            int statusLineH,
            boolean statusVisible) {
    }

    public static Computed compute(int sidebarWpx, int sidebarHpx, float uiScale, int shortScreenHpx,
                                   TextMeasure measure, int rowPitchPx) {
        int tabH = Math.max(11, Math.round(14 * uiScale));
        int tabGap = Math.max(2, Math.round(4 * uiScale));
        int tabW = Math.max(10, (sidebarWpx - 12 - tabGap) / 2);
        int searchH = Math.max(11, Math.round(14 * uiScale));

        int statusLineH = Math.max(6, Math.round(8 * uiScale));
        int chipH = Math.max(10, Math.round(12 * uiScale));
        // TRUE drawn height: title line + chip row + pad [+ dead-ends line].
        int statusTotal = statusLineH + chipH + Math.round(2 * uiScale);

        int effectiveH = Math.min(sidebarHpx, shortScreenHpx);
        int listTop = tabH + tabGap + Math.max(1, Math.round(3 * uiScale))
                + searchH + Math.max(3, Math.round(4 * uiScale));
        int wantList = Math.max(4 * rowPitchPx, Math.round(30 * uiScale));
        int listBottom = Math.max(listTop + Math.round(30 * uiScale),
                effectiveH - statusTotal - Math.round(4 * uiScale));
        listBottom = Math.min(listBottom, effectiveH); // never into status zone
        int listHeight = Math.max(0, listBottom - listTop);

        int statusTop = listBottom;
        int statusHeight = statusTotal;
        boolean statusVisible = statusTop + statusHeight <= effectiveH - Math.round(4 * uiScale);

        return new Computed(tabH, tabGap, tabW, searchH,
                listTop, listHeight, statusTop, statusHeight, statusLineH, statusVisible);
    }
}
