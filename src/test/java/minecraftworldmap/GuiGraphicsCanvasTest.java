package minecraftworldmap;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import org.junit.jupiter.api.Test;

/**
 * Verifies the production {@link GuiGraphicsCanvas} outline adapter: our callers pass
 * coordinate-space rects (x1,y1,x2,y2), but
 * {@code GuiGraphicsExtractor.outline(int x, int y, int width, int height, int color)}
 * takes WIDTH/HEIGHT for its 3rd/4th args. The adapter must convert.
 * (Bytecode-verified against GuiGraphicsExtractor: outline issues fill(x1,y1,x1+x2,y1+1),
 * fill(x1,y1,x1+x2,y1+y2), fill(x1,y1+1,x1+1,y1+y2-1), fill(x1+x2-1,y1+1,x1+x2,y1+y2-1).)
 */
class GuiGraphicsCanvasTest {

    @Test
    void outlineConvertsCoordinateRectToWidthHeight() {
        int[] captured = new int[5];
        GuiGraphicsCanvas canvas = new GuiGraphicsCanvas((x, y, w, h, color) -> {
            captured[0] = x;
            captured[1] = y;
            captured[2] = w;
            captured[3] = h;
            captured[4] = color;
        });
        // Callers pass (bx, by, bx+w, by+h) coordinates.
        canvas.outline(10, 20, 60, 40, 0xFF00FF00);
        // Expected: (x=10, y=20, width=60-10=50, height=40-20=20, same color).
        assertArrayEquals(new int[]{10, 20, 50, 20, 0xFF00FF00}, captured);
    }

    @Test
    void outlineHandlesNegativeSize() {
        int[] captured = new int[4];
        GuiGraphicsCanvas canvas = new GuiGraphicsCanvas((x, y, w, h, color) -> {
            captured[0] = x;
            captured[1] = y;
            captured[2] = w;
            captured[3] = h;
        });
        // Degenerate rect (x2 < x1, y2 < y1) must not produce zero/negative-width confusion.
        canvas.outline(60, 40, 10, 20, 0xFF000000);
        assertArrayEquals(new int[]{60, 40, -50, -20}, captured);
    }
}
