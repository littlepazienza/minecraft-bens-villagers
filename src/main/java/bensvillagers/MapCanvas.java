package bensvillagers;

import net.minecraft.client.gui.Font;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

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
     * Render an item stack icon (e.g. a villager spawn egg or a block) at {@code (x, y)}.
     * Vanilla creative-menu tabs render item icons this way — no text, no tooltip,
     * users learn by using.
     */
    void item(ItemStack stack, int x, int y);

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

    /**
     * Blit a sub-rectangle of a texture (UV fractions 0..1) into a screen rect.
     * Vanilla container panels and button sprites are sub-rects/tiled pieces of
     * 256px sheets — this is the primitive vanilla screen widgets are built on.
     * Default (headless doubles) ignores UVs and delegates to {@link #blit} —
     * headless tests verify widget geometry via fills/outlines, not pixels.
     */
    default void blitSub(Identifier texture, int destX, int destY, int destW, int destH,
                         float u0, float v0, float u1, float v1) {
        blit(texture, destX, destY, destX + destW, destY + destH);
    }
}
