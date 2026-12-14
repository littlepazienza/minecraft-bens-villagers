package bensvillagers.ui;

import bensvillagers.MapCanvas;
import net.minecraft.client.gui.Font;

/**
 * Parchment panel archetype: filled rect with the theme's double ink border
 * (outer dark, inner light) — the cartography-table look. Used for the
 * selection popup, naming overlay backdrop, and sidebar sections.
 */
public record UiPanel(int x, int y, int width, int height) implements UiWidget {

    @Override
    public void render(MapCanvas canvas, Font font, boolean hovered) {
        canvas.fill(x, y, x2(), y2(), UiTheme.panelFill());
        canvas.outline(x, y, x2(), y2(), UiTheme.panelBorder());
        canvas.outline(x + 1, y + 1, x2() - 1, y2() - 1, UiTheme.panelBorderDark());
    }
}
