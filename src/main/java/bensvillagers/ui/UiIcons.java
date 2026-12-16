package bensvillagers.ui;

import bensvillagers.MapCanvas;

/**
 * Procedural glyph icons drawn with rects (no texture assets — everything
 * ships inside the jar). Each icon is drawn inside a square {@code size} box
 * at (x,y) in a single ink color; shapes are deliberately chunky so they read
 * at 12–16px like vanilla GUI sprites. Grounded in Minecraft's own icon
 * language: square shading, 1px highlights.
 */
public final class UiIcons {

    private UiIcons() {}

    /** Map pin: head diamond + point, with parchment hole. */
    public static void drawPin(MapCanvas c, int x, int y, int size, int color) {
        int cx = x + size / 2;
        int r = Math.max(2, size * 3 / 8);
        c.fill(cx - r, y + 1, cx + r + 1, y + 1 + 2 * r, color);
        c.fill(cx - 1, y + 1 + 2 * r, cx + 2, y + size, color);
        c.fill(cx - 1, y + r - 1, cx + 2, y + r + 2, UiTheme.PANEL_FILL_SOLID);
    }

    /** Bell: dome, flared mouth, clapper — the village-meeting glyph. */
    public static void drawBell(MapCanvas c, int x, int y, int size, int color) {
        int cx = x + size / 2;
        int w = Math.max(2, size * 3 / 8);
        c.fill(cx - 1, y, cx + 2, y + 2, color);                                   // crown knob
        c.fill(cx - w, y + 2, cx + w + 1, y + size - 4, color);                    // dome
        c.fill(cx - w - 2, y + size - 4, cx + w + 3, y + size - 2, color);         // mouth flare
        c.fill(cx - 1, y + size - 2, cx + 2, y + size, color);                     // clapper
    }

    /** Bed: headboard, mattress line, pillow block. */
    public static void drawBed(MapCanvas c, int x, int y, int size, int color) {
        c.fill(x, y + 2, x + 2, y + size, color);                                  // headboard
        c.fill(x + 2, y + size - 4, x + size, y + size - 2, color);                // frame
        c.fill(x + 3, y + size - 6, x + size - 1, y + size - 4, color);            // mattress
        c.fill(x + 3, y + size - 8, x + size / 2, y + size - 6, color);            // pillow
    }

    /** Hammer/job-site: handle diagonal approximated by stacked rects + head block. */
    public static void drawHammer(MapCanvas c, int x, int y, int size, int color) {
        int u = Math.max(1, size / 8);
        c.fill(x + 1, y + 1, x + size - 1, y + 1 + 3 * u, color);                  // head
        for (int i = 0; i < 4; i++) {                                              // handle steps
            int hx = x + size / 2 - 2 * u + i * 2 * u;
            int hy = y + 1 + 3 * u + i * 2 * u;
            c.fill(hx, hy, hx + 3 * u, hy + 2 * u + 1, color);
        }
    }

    /** Pencil (rename): diagonal body + tip + eraser cap. */
    public static void drawPencil(MapCanvas c, int x, int y, int size, int color) {
        int u = Math.max(1, size / 8);
        for (int i = 0; i < 4; i++) {
            int bx = x + 1 + i * 2 * u, by = y + size - 2 - 3 * u - i * 2 * u;
            c.fill(bx, by, bx + 3 * u, by + 3 * u + 1, color);
        }
        c.fill(x + size - 3 * u - 1, y + 1, x + size - 1, y + 1 + 2 * u, color); // eraser
    }

    /** Move (recenter): center block with four direction ticks. */
    public static void drawMove(MapCanvas c, int x, int y, int size, int color) {
        int cx = x + size / 2, cy = y + size / 2, u = Math.max(1, size / 8);
        c.fill(cx - u, cy - u, cx + u + 1, cy + u + 1, color);
        c.fill(cx - 1, y, cx + 2, cy - u, color);
        c.fill(cx - 1, cy + u + 1, cx + 2, y + size, color);
        c.fill(x, cy - 1, cx - u, cy + 2, color);
        c.fill(cx + u + 1, cy - 1, x + size, cy + 2, color);
    }

    /**
     * Trash/delete: lid bar + handle, tapered bin with vertical ribs.
     * Distinct from {@link #drawClose} — delete destroys data, close
     * dismisses chrome; reusing one glyph for both read as a bug.
     */
    public static void drawTrash(MapCanvas c, int x, int y, int size, int color) {
        int u = Math.max(1, size / 10);
        c.fill(x + 1, y + size / 5, x + size - 1, y + size / 5 + 2 * u, color);       // lid
        c.fill(x + size / 2 - 2 * u, y, x + size / 2 + 2 * u, y + size / 5, color);   // handle
        int top = y + size / 5 + 3 * u, bot = y + size;
        int inset = Math.max(1, size / 8);
        int bw = Math.max(1, size - 2 * inset);
        // Open rib bin (rim + 3 bars + bottom): reads as a trash can at
        // 12px without a solid block, and works in any single ink color.
        c.fill(x + inset, bot - u, x + inset + bw, bot, color);                      // bottom
        for (int i = 0; i < 3; i++) {
            int rx = x + inset + i * (bw - u) / 2;
            c.fill(rx, top, rx + u, bot - u, color);                                 // rib bars
        }
        c.fill(x + inset + bw - u, top, x + inset + bw, bot - u, color);             // right wall
    }

    /** Close (dismiss chrome): two diagonals plotted as stepped rects. */
    public static void drawClose(MapCanvas c, int x, int y, int size, int color) {
        int u = Math.max(1, size / 8);
        int steps = Math.max(3, size / (2 * u));
        for (int i = 0; i < steps; i++) {
            int px = x + i * (size - u) / steps, py = y + i * (size - u) / steps;
            c.fill(px, py, px + 2 * u, py + 2 * u, color);
            int px2 = x + size - u - i * (size - u) / steps;
            c.fill(px2, py, px2 + 2 * u, py + 2 * u, color);
        }
    }
}
