package minecraftworldmap;

import net.minecraft.client.gui.Font;

/**
 * Thin render surface owned by this mod, decoupled from Minecraft's concrete
 * {@link net.minecraft.client.gui.GuiGraphicsExtractor} so terrain/HUD
 * rendering can be exercised headlessly (to a PNG) instead of only live in-game.
 *
 * <p>Production draws through {@link GuiGraphicsCanvas}; headless tests draw
 * through {@link HeadlessCanvas} into a {@link java.awt.image.BufferedImage}.
 */
public interface MapCanvas {
    void fill(int x1, int y1, int x2, int y2, int color);
    void outline(int x1, int y1, int x2, int y2, int color);
    void text(Font font, String text, int x, int y, int color, boolean shadow);

    /**
     * Draws text scaled by {@code scale} (1.0 = normal size), anchored at (x, y).
     * Used to shrink sidebar text without shrinking the boxes it sits in.
     */
    void textScaled(Font font, String text, int x, int y, int color, boolean shadow, float scale);

    /**
     * Blit a texture as one textured quad over the screen rect whose corners are
     * (left, top)-(right, bottom), using the full texture UV range (0..1).
     * NOTE the corner order is (left, top, right, bottom): GuiGraphicsExtractor.blit
     * swaps its middle two args before innerBlit, so the caller-facing order is
     * left, top, right, bottom (not left, right, top, bottom).
     * The primary FPS optimization — terrain is drawn once into a texture then
     * blitted once per frame instead of hundreds of fill() calls.
     */
    void blit(net.minecraft.resources.Identifier texture, int left, int top, int right, int bottom);
}
