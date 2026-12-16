package bensvillagers.ui;

import bensvillagers.MapCanvas;
import net.minecraft.client.gui.Font;

/**
 * Sidebar list-row archetype (villager cards, group rows): parchment-toned
 * row with hover/selected states from the theme; selected rows get the gold
 * leading edge + accent border that the map's selection language already uses.
 * Two text lines: {@code primary} (name) and optional {@code secondary} (meta),
 * drawn at {@code textScale} so rows shrink with uiScale on small displays.
 */
public record UiListRow(int x, int y, int width, int height,
                        String primary, String secondary, boolean selected, float textScale)
        implements UiWidget {

    public UiListRow(int x, int y, int width, int height, String primary, String secondary) {
        this(x, y, width, height, primary, secondary, false, 1f);
    }

    public UiListRow(int x, int y, int width, int height, String primary, String secondary, boolean selected) {
        this(x, y, width, height, primary, secondary, selected, 1f);
    }

    /** Glyph height (9px at factor 1.0, vanilla font line height). */
    public static final int GLYPH_H = 9;

    /**
     * Y offset of the stacked secondary line. Pure + testable: guarantees
     * line 2 never overlaps line 1 (drawn at PAD_SM) and never spills past
     * the row bottom, at any height/textScale pairing the callers produce.
     * (The old {@code height - 10} overlapped line 1 by ~3px at the 20px
     * minimum card height.)
     */
    public static int secondaryY(int height, float textScale) {
        int glyph = Math.round(GLYPH_H * textScale);
        int minY = UiTheme.PAD_SM + glyph + 1; // below line 1, 1px leading
        int maxY = height - glyph - 1;         // inside the row, 1px bottom pad
        return Math.max(minY, Math.min(maxY, height - glyph - 2));
    }

    /** True when a stacked two-line row fits without overlap at this height. */
    public static boolean linesFit(int height, float textScale) {
        int glyph = Math.round(GLYPH_H * textScale);
        return height >= UiTheme.PAD_SM + glyph + 1 + glyph + 1;
    }

    @Override
    public void render(MapCanvas canvas, Font font, boolean hovered) {
        canvas.fill(x, y, x2(), y2(), UiTheme.rowFill(hovered, selected));
        if (selected) {
            canvas.fill(x, y, x + 3, y2(), UiTheme.ACCENT);
            canvas.outline(x, y, x2(), y2(), UiTheme.ACCENT_DARK);
        } else {
            canvas.outline(x, y, x2(), y2(), UiTheme.panelBorder());
        }
        if (font == null) return;
        int tx = x + UiTheme.PAD_MD;
        String prim = primary == null ? "" : primary;
        canvas.textScaled(font, prim, tx, y + UiTheme.PAD_SM,
                UiTheme.TEXT_ON_PANEL, false, textScale);
        if (secondary != null && !secondary.isEmpty()) {
            if (height < 20 * textScale || !linesFit(height, textScale)) {
                // Short row (or too short to stack two glyph lines): secondary
                // sits to the RIGHT of the name on the same baseline — stacking
                // overlapped the primary in the 14px group rows (user-reported
                // 2026-12-14). linesFit guarantees this branch whenever
                // stacking would overlap, at any height/scale pairing.
                int pw = Math.round(font.width(prim) * textScale);
                canvas.textScaled(font, secondary, tx + pw + 8, y + UiTheme.PAD_SM,
                        UiTheme.TEXT_MUTED, false, textScale);
            } else {
                canvas.textScaled(font, secondary, tx, y + secondaryY(height, textScale),
                        UiTheme.TEXT_MUTED, false, textScale);
            }
        }
    }
}
