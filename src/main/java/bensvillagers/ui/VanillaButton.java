package bensvillagers.ui;

import bensvillagers.MapCanvas;
import net.minecraft.client.gui.Font;
import net.minecraft.resources.Identifier;

/**
 * Button built from MINECRAFT'S OWN button sprite
 * ({@code textures/gui/sprites/widget/button.png}, 200×20, nine-slice border 3
 * per its .mcmeta) — the exact widget every vanilla GUI uses, tiled 9-slice
 * to any width at the vanilla 20px height. Hover swaps to the highlighted
 * sprite exactly like vanilla buttons. Label drawn with the vanilla drop
 * shadow vanilla buttons use.
 */
public record VanillaButton(int x, int y, int width, int height, String label, boolean danger)
        implements UiWidget {

    public static final Identifier SPRITE =
            Identifier.fromNamespaceAndPath("minecraft", "textures/gui/sprites/widget/button.png");
    public static final Identifier SPRITE_HIGHLIGHTED =
            Identifier.fromNamespaceAndPath("minecraft", "textures/gui/sprites/widget/button_highlighted.png");
    private static final int EDGE = 3;

    public VanillaButton(int x, int y, int width, int height, String label) {
        this(x, y, width, height, label, false);
    }

    @Override
    public void render(MapCanvas canvas, Font font, boolean hovered) {
        Identifier tex = hovered ? SPRITE_HIGHLIGHTED : SPRITE;
        if (danger) {
            // No red vanilla button sprite exists; tint via dark red field +
            // vanilla-style label so destructive actions still read danger.
            canvas.fill(x, y, x2(), y2(), hovered ? 0xFF8A3B2E : UiTheme.DANGER);
            canvas.outline(x, y, x2(), y2(), 0xFF2A2118);
            canvas.fill(x + 1, y + 1, x2() - 1, y + 2, 0xFFE8B8AE);
        } else if (width >= EDGE * 2 + 2 && height >= EDGE * 2 + 2) {
            nineSlice(canvas, tex);
        } else {
            // Non-vanilla height: stretch the whole sprite (still vanilla pixels).
            canvas.blitSub(tex, x, y, width, height, 0f, 1f, 0f, 1f);
        }
        if (font != null && label != null && !label.isEmpty()) {
            int tw = font.width(label);
            int col = danger ? 0xFFFFE8E0 : (hovered ? 0xFFFFFFA0 : 0xFFE0E0E0);
            canvas.text(font, label, x + (width - tw) / 2, y + (height - 8) / 2, col, true);
        }
    }

    /** 9-slice the 200×20 sprite (border 3) into the button rect. */
    private void nineSlice(MapCanvas canvas, Identifier tex) {
        float W = 200f, H = 20f;
        // Corners native.
        quad(canvas, tex, x, y, EDGE, EDGE, 0, 0, EDGE, EDGE, W, H);
        quad(canvas, tex, x + width - EDGE, y, EDGE, EDGE, 200 - EDGE, 0, EDGE, EDGE, W, H);
        quad(canvas, tex, x, y + height - EDGE, EDGE, EDGE, 0, 20 - EDGE, EDGE, EDGE, W, H);
        quad(canvas, tex, x + width - EDGE, y + height - EDGE, EDGE, EDGE, 200 - EDGE, 20 - EDGE, EDGE, EDGE, W, H);
        // Edges stretched.
        quad(canvas, tex, x + EDGE, y, width - 2 * EDGE, EDGE, EDGE, 0, 8, EDGE, W, H);
        quad(canvas, tex, x + EDGE, y + height - EDGE, width - 2 * EDGE, EDGE, EDGE, 20 - EDGE, 8, EDGE, W, H);
        quad(canvas, tex, x, y + EDGE, EDGE, height - 2 * EDGE, 0, EDGE, EDGE, 8, W, H);
        quad(canvas, tex, x + width - EDGE, y + EDGE, EDGE, height - 2 * EDGE, 200 - EDGE, EDGE, EDGE, 8, W, H);
        // Center stretched.
        quad(canvas, tex, x + EDGE, y + EDGE, width - 2 * EDGE, height - 2 * EDGE, 100 - 4, 10 - 4, 8, 8, W, H);
    }

    private static void quad(MapCanvas c, Identifier tex, int dx, int dy, int dw, int dh,
                             int sx, int sy, int sw, int sh, float sheetW, float sheetH) {
        c.blitSub(tex, dx, dy, dw, dh, sx / sheetW, sy / sheetH, (sx + sw) / sheetW, (sy + sh) / sheetH);
    }
}
