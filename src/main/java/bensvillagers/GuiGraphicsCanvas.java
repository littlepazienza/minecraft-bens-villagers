package bensvillagers;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

/**
 * Wraps Minecraft's concrete {@link GuiGraphicsExtractor} behind {@link MapCanvas}
 * for production rendering in-game.
 */
public class GuiGraphicsCanvas implements MapCanvas {
    private final GuiGraphicsExtractor ctx;

    /** Low-level outline sink: {@code outline(x, y, width, height, color)} — matches
     * {@link GuiGraphicsExtractor#outline(int, int, int, int, int)}, which takes
     * WIDTH/HEIGHT for its 3rd/4th args (bytecode-verified), unlike {@code fill()} which
     * takes coordinates. Injecting this sink lets the coord→size conversion be unit-tested
     * without constructing a real GuiGraphicsExtractor. */
    @FunctionalInterface
    public interface OutlineSink {
        void outline(int x, int y, int width, int height, int color);
    }

    public GuiGraphicsCanvas(GuiGraphicsExtractor ctx) {
        this.ctx = ctx;
        this.outlineSink = (x, y, w, h, color) -> ctx.outline(x, y, w, h, color);
    }

    /** Test-only: injects the outline sink so the conversion is verifiable directly. */
    GuiGraphicsCanvas(OutlineSink outlineSink) {
        this.ctx = null;
        this.outlineSink = outlineSink;
    }

    private final OutlineSink outlineSink;

    @Override
    public void fill(int x1, int y1, int x2, int y2, int color) {
        ctx.fill(x1, y1, x2, y2, color);
    }

    @Override
    public void outline(int x1, int y1, int x2, int y2, int color) {
        // Convert coordinate-space rect (x1,y1,x2,y2) to width/height for GuiGraphicsExtractor.outline.
        outlineSink.outline(x1, y1, x2 - x1, y2 - y1, color);
    }

    @Override
    public void text(Font font, String text, int x, int y, int color, boolean shadow) {
        ctx.text(font, text, x, y, color, shadow);
    }

    @Override
    public void textScaled(Font font, String text, int x, int y, int color, boolean shadow, float scale) {
        if (scale == 1.0f) {
            ctx.text(font, text, x, y, color, shadow);
            return;
        }
        // Scale about the origin so the text keeps its screen position, drawing
        // the glyphs at (x/scale, y/scale) in scaled space.
        ctx.pose().pushMatrix();
        ctx.pose().scale(scale, scale);
        ctx.text(font, text, Math.round(x / scale), Math.round(y / scale), color, shadow);
        ctx.pose().popMatrix();
    }

    @Override
    public void blit(Identifier texture, int left, int top, int right, int bottom) {
        // GuiGraphicsExtractor.blit corner order is (left, top, right, bottom):
        // it swaps its middle two args before innerBlit. Passing (left, right,
        // top, bottom) draws a degenerate rect (right < left) and yields a gray
        // screen.
        ctx.blit(texture, left, top, right, bottom, 0f, 1f, 0f, 1f);
    }

    @Override
    public void blitSub(Identifier texture, int destX, int destY, int destW, int destH,
                        float u0, float v0, float u1, float v1) {
        // Same corner order as blit(): (left, top, right, bottom), then UV range.
        ctx.blit(texture, destX, destY, destX + destW, destY + destH, u0, u1, v0, v1);
    }

    @Override
    public void item(ItemStack stack, int x, int y) {
        // Vanilla creative-menu tabs render item icons via GuiGraphicsExtractor.item(stack, x, y).
        // No tooltip — users learn by using, exactly like the creative inventory tabs.
        ctx.item(stack, x, y);
    }
}
