package bensvillagers.ui;

import bensvillagers.MapCanvas;
import net.minecraft.client.gui.Font;
import net.minecraft.resources.Identifier;

/**
 * Panel built from MINECRAFT'S OWN container texture
 * ({@code textures/gui/container/cartography_table.png}, the same sheet every
 * vanilla table/crafting GUI blits) — nine-slice tiled to any size: corners
 * and edges sampled at native pixels, center stretched. This is the texture
 * players see in every vanilla crafting-family GUI; using it directly is what
 * makes our panels literally the same material as theirs (HUD overhaul #6,
 * 2026-12-15).
 *
 * <p>Texture is a 256×256 sheet; the panel artwork occupies 176×133 at (0,0).
 * Slice insets are measured from that artwork: 4px borders, 8px corners.
 * All sizes are in GUI pixels (vanilla GUI scale applies via uiScale).
 */
public record VanillaPanel(int x, int y, int width, int height) implements UiWidget {

    public static final Identifier TEXTURE =
            Identifier.fromNamespaceAndPath("minecraft", "textures/gui/container/cartography_table.png");
    private static final float SHEET = 256f;
    private static final int ART_W = 176, ART_H = 133;   // panel artwork in the sheet
    private static final int EDGE = 4;                    // border thickness sampled natively
    private static final int CORNER = 8;                  // corner block sampled natively

    @Override
    public void render(MapCanvas canvas, Font font, boolean hovered) {
        if (width < CORNER * 2 + 2 || height < CORNER * 2 + 2) {
            // Degenerate size: stretch the whole artwork (still vanilla pixels).
            canvas.blitSub(TEXTURE, x, y, width, height, 0f, ART_W / SHEET, 0f, ART_H / SHEET);
            return;
        }
        // Corners (native).
        blit(canvas, x, y, CORNER, CORNER, 0, 0, CORNER, CORNER);
        blit(canvas, x + width - CORNER, y, CORNER, CORNER, ART_W - CORNER, 0, CORNER, CORNER);
        blit(canvas, x, y + height - CORNER, CORNER, CORNER, 0, ART_H - CORNER, CORNER, CORNER);
        blit(canvas, x + width - CORNER, y + height - CORNER, CORNER, CORNER,
                ART_W - CORNER, ART_H - CORNER, CORNER, CORNER);
        // Edges (native thickness, stretched along length).
        blit(canvas, x + CORNER, y, width - 2 * CORNER, EDGE, CORNER, 0, 8, EDGE);
        blit(canvas, x + CORNER, y + height - EDGE, width - 2 * CORNER, EDGE, CORNER, ART_H - EDGE, 8, EDGE);
        blit(canvas, x, y + CORNER, EDGE, height - 2 * CORNER, 0, CORNER, EDGE, 8);
        blit(canvas, x + width - EDGE, y + CORNER, EDGE, height - 2 * CORNER, ART_W - EDGE, CORNER, EDGE, 8);
        // Center fill (stretched flat field from the artwork middle).
        blit(canvas, x + CORNER, y + CORNER, width - 2 * CORNER, height - 2 * CORNER,
                ART_W / 2 - 4, ART_H / 2 - 4, 8, 8);
    }

    private static void blit(MapCanvas c, int dx, int dy, int dw, int dh,
                             int sx, int sy, int sw, int sh) {
        c.blitSub(TEXTURE, dx, dy, dw, dh,
                sx / SHEET, sy / SHEET, (sx + sw) / SHEET, (sy + sh) / SHEET);
    }
}
