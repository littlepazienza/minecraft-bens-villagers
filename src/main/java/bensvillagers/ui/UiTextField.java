package bensvillagers.ui;

import bensvillagers.MapCanvas;
import net.minecraft.client.gui.Font;

/**
 * Inset text-field archetype (vanilla EditBox read): dark recessed fill,
 * brass border, cream text, blinking-cursor underline rendered as a trailing
 * underscore by the caller-supplied display text. Placeholder shown muted
 * when the value is empty.
 *
 * @param value       current text (never null; treated as empty when null)
 * @param placeholder shown when value is empty
 * @param showCursor  appends "_" to the value (the screen's live-edit affordance)
 */
public record UiTextField(int x, int y, int width, int height,
                          String value, String placeholder, boolean showCursor)
        implements UiWidget {

    public UiTextField(int x, int y, int width, int height, String value, String placeholder) {
        this(x, y, width, height, value, placeholder, false);
    }

    @Override
    public void render(MapCanvas canvas, Font font, boolean hovered) {
        canvas.fill(x, y, x2(), y2(), UiTheme.INSET_FILL);
        canvas.outline(x, y, x2(), y2(), UiTheme.INSET_BORDER);
        if (font == null) return;
        int tx = x + UiTheme.PAD_SM;
        int ty = y + (height - 8) / 2;
        if (value == null || value.isEmpty()) {
            canvas.text(font, placeholder == null ? "" : placeholder, tx, ty,
                    UiTheme.TEXT_PLACEHOLDER, false);
        } else {
            canvas.text(font, showCursor ? value + "_" : value, tx, ty,
                    UiTheme.TEXT_ON_BUTTON, false);
        }
    }
}
