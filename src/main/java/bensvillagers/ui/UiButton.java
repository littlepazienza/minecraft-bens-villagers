package bensvillagers.ui;

import bensvillagers.MapCanvas;
import net.minecraft.client.gui.Font;

/**
 * Vanilla-grounded button archetype: oak face, dark border with a light
 * top-edge bevel (the Minecraft button read), cream centered label.
 * Height 20 at uiScale 1.0 matches vanilla buttons.
 *
 * @param danger when true the button uses the theme danger red (destructive
 *               actions such as Delete) instead of oak
 */
public record UiButton(int x, int y, int width, int height, String label, boolean danger)
        implements UiWidget {

    public UiButton(int x, int y, int width, int height, String label) {
        this(x, y, width, height, label, false);
    }

    @Override
    public void render(MapCanvas canvas, Font font, boolean hovered) {
        int fill = danger ? UiTheme.DANGER : UiTheme.buttonFill(hovered, false);
        canvas.fill(x, y, x2(), y2(), fill);
        canvas.outline(x, y, x2(), y2(), UiTheme.BUTTON_BORDER);
        // Vanilla bevel: light line along the top and left inner edges.
        canvas.fill(x + 1, y + 1, x2() - 1, y + 2, UiTheme.BUTTON_BORDER_LIGHT);
        if (font != null && label != null && !label.isEmpty()) {
            int tw = font.width(label);
            canvas.text(font, label, x + (width - tw) / 2, y + (height - 8) / 2,
                    UiTheme.TEXT_ON_BUTTON, false);
        }
    }
}
