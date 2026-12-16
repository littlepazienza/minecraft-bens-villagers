package bensvillagers;

/**
 * Pure vertical layout of the sidebar contents: brand band, tabs, search,
 * scrolling list, status block, legend pinned to the bottom. Extracted
 * from the render path so density/overlap invariants can be stress-tested
 * headlessly ({@code SidebarLayoutTest}) across GUI scales.
 *
 * <p>Rules encoded here (each was a past in-game bug):
 * <ul>
 *   <li>row heights never drop below glyph height (9px at 1.0) — squish
 *       pushes the LEGEND out of view, never the text size;</li>
 *   <li>the list always gets at least ~30px (scaled) even when squeezed;</li>
 *   <li>status/legend blocks never overlap the list region;</li>
 *   <li>everything stays inside the sidebar rect (top-aligned with the
 *       vanilla window, height == window height).</li>
 * </ul>
 * All geometry is GUI px scaled by {@code uiScale}; text glyphs themselves
 * are drawn at the player's text factor, not this scale.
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
            int brandH,          // brand band height (settings gear row)
            int settingsBtnW, int settingsBtnH,
            int tabH, int tabGap, int tabW,
            int searchH,
            int listTop,         // absolute Y (relative to sidebar top)
            int listHeight,      // >= minimum list sliver
            int statusTop,       // absolute Y
            int statusHeight,
            int statusLineH,
            boolean statusVisible,
            int legendTop,       // absolute Y
            int legendTitleH,
            int legendLineH,
            int legendVisibleLines,
            int legendBtnW, int legendBtnH) {
    }

    public static final int LEGEND_ENTRIES = 8;
    public static final int BRAND_PAD = 6; // horizontal inset inside sidebar

    /**
     * @param sidebarHpx  scaled sidebar height (== scaled window height)
     * @param uiScale     fit scale in (0,1]
     * @param shortScreenHpx available height above screen bottom (the render
     *                       clamps the sidebar at screenH-24; pass that here)
     */
    public static Computed compute(int sidebarWpx, int sidebarHpx, float uiScale, int shortScreenHpx,
                                   TextMeasure measure, boolean legendShown,
                                   String legendToggleLabel, boolean deadEndLine) {
        return compute(sidebarWpx, sidebarHpx, uiScale, shortScreenHpx, measure,
                legendShown, legendToggleLabel, deadEndLine, 13);
    }

    /** As above, with the caller's list row pitch (row height + gap, GUI px). */
    public static Computed compute(int sidebarWpx, int sidebarHpx, float uiScale, int shortScreenHpx,
                                   TextMeasure measure, boolean legendShown,
                                   String legendToggleLabel, boolean deadEndLine, int rowPitchPx) {
        int brandH = Math.max(11, Math.round(13 * uiScale));
        int settingsBtnW = Math.max(16, Math.round(18 * uiScale));
        int settingsBtnH = Math.max(11, Math.round(13 * uiScale));

        int tabH = Math.max(11, Math.round(14 * uiScale));
        int tabGap = Math.max(2, Math.round(4 * uiScale));
        int tabW = Math.max(10, (sidebarWpx - 12 - tabGap) / 2);
        int searchH = Math.max(11, Math.round(14 * uiScale));

        int legendLineH = Math.max(5, Math.round(8 * uiScale));
        int legendTitleH = Math.max(8, Math.round(10 * uiScale));
        int legendVisibleLines = legendShown ? Math.min(LEGEND_ENTRIES, 3) : 0;
        int legendTotal = legendTitleH + legendVisibleLines * legendLineH + Math.round(6 * uiScale);
        // Adaptive legend reserve (2026-12-15 density pass): enlarge the
        // list until it can show 5 rows; the legend yields lines 3->1,
        // then collapses to its title chip (entries scroll on hover).
        // Computed after listTop below via legendTotalA; placeholder here.
        int legendTotalA = legendTotal;

        int statusLineH = Math.max(6, Math.round(8 * uiScale));
        int chipH = Math.max(10, Math.round(12 * uiScale));
        // TRUE drawn height (title line + chip row + pad [+ dead-ends line]).
        // The pre-extraction code reserved 20px but drew 42px, so the status
        // block's own visibility guard silently suppressed it at 166px.
        int statusTotal = statusLineH + chipH + Math.round(2 * uiScale)
                + (deadEndLine ? statusLineH : 0);

        int effectiveH = Math.min(sidebarHpx, shortScreenHpx);
        int listTop = brandH + tabH + tabGap + Math.max(1, Math.round(3 * uiScale))
                + searchH + Math.max(3, Math.round(4 * uiScale));
        int wantList = Math.max(4 * rowPitchPx, Math.round(30 * uiScale));
        // Adaptive: keep shrinking the legend reserve until the list fits
        // wantList rows (or the legend is down to its title row).
        while (legendVisibleLines > 1
                && listTop + wantList + statusTotal + Math.round(4 * uiScale)
                        > effectiveH - legendTotalA) {
            legendVisibleLines--;
            legendTotalA = legendTitleH + legendVisibleLines * legendLineH + Math.round(6 * uiScale);
        }
        if (legendShown && legendVisibleLines <= 1
                && listTop + wantList + statusTotal + Math.round(4 * uiScale)
                        > effectiveH - legendTotalA) {
            legendVisibleLines = 0; // title chip only; entries via hover/scroll
            legendTotalA = legendTitleH + Math.round(6 * uiScale);
        }
        int legendTop = effectiveH - legendTotalA;
        int listBottom = Math.max(listTop + Math.round(30 * uiScale),
                legendTop - statusTotal - Math.round(4 * uiScale));
        // Hard clamp: the list can never run into the legend zone, even on
        // absurdly short viewports where the old max() pushed it past.
        listBottom = Math.min(listBottom, legendTop);
        int listHeight = Math.max(0, listBottom - listTop);

        int statusTop = listBottom;
        int statusHeight = statusTotal;
        boolean statusVisible = statusTop + statusHeight <= legendTop - Math.round(4 * uiScale);

        int legendBtnW = measure.width(legendToggleLabel) + Math.round(10 * uiScale);
        int legendBtnH = Math.max(9, Math.round(12 * uiScale));

        return new Computed(brandH, settingsBtnW, settingsBtnH, tabH, tabGap, tabW,
                searchH, listTop, listHeight, statusTop, statusHeight, statusLineH, statusVisible,
                legendTop, legendTitleH, legendLineH, legendVisibleLines,
                legendBtnW, legendBtnH);
    }
}
