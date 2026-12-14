package bensvillagers.ui;

import bensvillagers.MapCanvas;
import net.minecraft.client.gui.Font;

/**
 * Sidebar backdrop archetype: solid parchment with the double ink border,
 * plus a darker header band reserved at the top (the brand strip). Stands
 * apart from {@link UiPanel} only in opacity (sidebar must stay readable
 * over bright terrain) — same design language, opaque fill.
 */
public record UiSidebarPanel(int x, int y, int width, int height, int headerBand)
        implements UiWidget {

    @Override
    public void render(MapCanvas canvas, Font font, boolean hovered) {
        canvas.fill(x, y, x2(), y2(), UiTheme.panelFillSolid());
        if (headerBand > 0) {
            canvas.fill(x + 2, y + 2, x2() - 2, y + headerBand, UiTheme.ROW_FILL_SELECTED);
        }
        canvas.outline(x, y, x2(), y2(), UiTheme.panelBorder());
        canvas.outline(x + 1, y + 1, x2() - 1, y2() - 1, UiTheme.panelBorderDark());
    }
}
