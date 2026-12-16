package bensvillagers;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import net.minecraft.client.gui.Font;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
/**
 * Headless {@link MapCanvas} that records draw operations into a
 * {@link BufferedImage} and can write a PNG. Used to validate terrain/HUD
 * rendering without launching Minecraft.
 */
public class HeadlessCanvas implements MapCanvas {
    private final BufferedImage img;
    private final Graphics2D g;
    private final List<TextOp> texts = new ArrayList<>();

    /** text ops recorded (x, y, text, color). */
    public static final class TextOp {
        public final int x, y;
        public final String text;
        public final int color;
        public TextOp(int x, int y, String text, int color) {
            this.x = x; this.y = y; this.text = text; this.color = color;
        }
    }

    public HeadlessCanvas(int width, int height) {
        img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_OFF);
        g.setBackground(new Color(0, 0, 0, 0));
        g.clearRect(0, 0, width, height);
    }

    @Override
    public void fill(int x1, int y1, int x2, int y2, int color) {
        g.setColor(new Color(color, true));
        g.fillRect(x1, y1, x2 - x1, y2 - y1);
    }

    @Override
    public void outline(int x1, int y1, int x2, int y2, int color) {
        g.setColor(new Color(color, true));
        g.drawRect(x1, y1, x2 - x1 - 1, y2 - y1 - 1);
    }

    @Override
    public void text(Font font, String text, int x, int y, int color, boolean shadow) {
        texts.add(new TextOp(x, y, text, color));
    }

    @Override
    public void textScaled(Font font, String text, int x, int y, int color, boolean shadow, float scale) {
        // Headless text is recorded, not rasterized; record at scaled coords.
        texts.add(new TextOp(Math.round(x / scale), Math.round(y / scale), text, color));
    }

    /** Pixel color at (x, y), as 0xAARRGGBB. */
    public int getPixel(int x, int y) {
        return img.getRGB(x, y);
    }

    /** Image width. */
    public int width() { return img.getWidth(); }

    /** Image height. */
    public int height() { return img.getHeight(); }

    /** Write PNG to file. */
    public void savePng(File file) throws IOException {
        ImageIO.write(img, "PNG", file);
    }

    public List<TextOp> texts() { return texts; }

    @Override
    public void blit(Identifier texture, int left, int top, int right, int bottom) {
        // Headless has no texture atlas loaded; blit is a no-op here. The headless
        // terrain path replays fill() calls from terrainDrawCache instead.
    }

    @Override
    public void item(ItemStack stack, int x, int y) {
        // Headless has no item renderer; no-op. Tab icon geometry is tested via
        // MapLayout positions, not pixels.
    }
}
