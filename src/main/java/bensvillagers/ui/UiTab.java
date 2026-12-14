package bensvillagers.ui;

import bensvillagers.MapCanvas;
import net.minecraft.client.gui.Font;

/**
 * Tab archetype for the sidebar's Areas/Villagers switcher: active tab reads
 * as a raised parchment slip with accent underline; inactive sits flat.
 */
public record UiTab(int x, int y, int width, int height, String label, boolean active)
        implements UiWidget {

    @Override
    public void render(MapCanvas canvas, Font font, boolean hovered) {
        int fill = active ? UiTheme.ROW_FILL_SELECTED
                : (hovered ? UiTheme.ROW_FILL_HOVER : UiTheme.ROW_FILL);
        canvas.fill(x, y, x2(), y2(), fill);
        canvas.outline(x, y, x2(), y2(), UiTheme.PANEL_BORDER);
        if (active) {
            canvas.fill(x + 2, y2() - 3, x2() - 2, y2() - 1, UiTheme.ACCENT);
        }
        if (font != null && label != null) {
            int tw = font.width(label);
            canvas.text(font, label, x + (width - tw) / 2, y + (height - 8) / 2,
                    UiTheme.TEXT_ON_PANEL, false);
        }
    }
}
