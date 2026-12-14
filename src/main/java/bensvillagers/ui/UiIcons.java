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
}
