package bensvillagers.ui;

import bensvillagers.MapCanvas;
import net.minecraft.client.gui.Font;

/**
 * Sidebar list-row archetype (villager cards, group rows): parchment-toned
 * row with hover/selected states from the theme; selected rows get the gold
 * leading edge + accent border that the map's selection language already uses.
 * Two text lines: {@code primary} (name) and optional {@code secondary} (meta).
 */
public record UiListRow(int x, int y, int width, int height,
                        String primary, String secondary, boolean selected)
        implements UiWidget {

    public UiListRow(int x, int y, int width, int height, String primary, String secondary) {
        this(x, y, width, height, primary, secondary, false);
    }

    @Override
    public void render(MapCanvas canvas, Font font, boolean hovered) {
        canvas.fill(x, y, x2(), y2(), UiTheme.rowFill(hovered, selected));
        if (selected) {
            canvas.fill(x, y, x + 3, y2(), UiTheme.ACCENT);
            canvas.outline(x, y, x2(), y2(), UiTheme.ACCENT_DARK);
        } else {
            canvas.outline(x, y, x2(), y2(), UiTheme.PANEL_BORDER);
        }
        if (font == null) return;
        int tx = x + UiTheme.PAD_MD;
        canvas.text(font, primary == null ? "" : primary, tx, y + UiTheme.PAD_SM,
                UiTheme.TEXT_ON_PANEL, false);
        if (secondary != null && !secondary.isEmpty()) {
            canvas.text(font, secondary, tx, y + height - 10, UiTheme.TEXT_MUTED, false);
        }
    }
}
