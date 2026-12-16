package bensvillagers.ui;

import bensvillagers.MapCanvas;
import net.minecraft.client.gui.Font;


/**
 * Slim square icon button — the fix for "buttons are bulky at every GUI
 * scale". Vanilla's only button is 200x20; our icon actions were 24x20
 * faces holding a 12px glyph with dead air around it. This archetype is
 * a flat slot-style tile (like a crafting-grid slot bevel): 18px face,
 * glyph filling ~70% of it, hover = lightened face + brightened glyph,
 * active (armed/selected mode) = accent underline, danger variant for
 * destructive actions. Hitbox can be larger than the face (hitPad).
 */
public record SlimIconButton(int x, int y, int size, int hitPad,
                             Glyph glyph,
                             boolean danger, boolean active) implements UiWidget {

    /** A glyph drawn in a square box: (canvas, x, y, size, ink). UiIcons methods fit. */
    @FunctionalInterface
    public interface Glyph {
        void draw(MapCanvas c, int x, int y, int size, int color);
    }

    /** Face size in GUI px (scales with uiScale at call sites via size()). */
    public static final int FACE = 18;

    public SlimIconButton(int x, int y, int size, Glyph glyph) {
        this(x, y, size, 3, glyph, false, false);
    }

    @Override public int width() { return size; }
    @Override public int height() { return size; }

    public SlimIconButton asDanger() {
        return new SlimIconButton(x, y, size, hitPad, glyph, true, active);
    }

    public SlimIconButton asActive(boolean on) {
        return new SlimIconButton(x, y, size, hitPad, glyph, danger, on);
    }

    public SlimIconButton withHitPad(int pad) {
        return new SlimIconButton(x, y, size, pad, glyph, danger, active);
    }

    /** Scaled face size: 18px design ceiling, 14px floor (never bulky, never untouchable). */
    public static int faceSize(float uiScale) {
        int s = Math.round(FACE * uiScale);
        return Math.max(14, Math.min(FACE, s));
    }

    /** Glyph size for a given face (fills the tile, ~70%). */
    public static int glyphSize(int face) {
        return Math.max(8, face * 7 / 10);
    }

    @Override
    public void render(MapCanvas canvas, Font font, boolean hovered) {
        int face = danger ? UiTheme.DANGER : UiTheme.BUTTON_FILL;
        int faceHover = danger ? 0xFFCF5342 : UiTheme.BUTTON_FILL_HOVER;
        canvas.fill(x, y, x2(), y2(), (hovered || active) && !danger ? faceHover : face);
        if (danger && hovered) canvas.fill(x, y, x2(), y2(), faceHover);
        // Slot bevel: light top/left, dark bottom/right (vanilla slot language).
        canvas.fill(x, y, x2(), y + 1, hovered || active ? 0xFFF5E9C8 : UiTheme.BUTTON_BORDER_LIGHT);
        canvas.fill(x, y, x + 1, y2(), UiTheme.BUTTON_BORDER_LIGHT);
        canvas.fill(x, y2() - 1, x2(), y2(), UiTheme.PANEL_BORDER_DARK);
        canvas.fill(x2() - 1, y, x2(), y2(), UiTheme.PANEL_BORDER_DARK);
        int ink = hovered || active ? 0xFFFFFFFF : UiTheme.TEXT_ON_BUTTON;
        if (danger) ink = 0xFFFFE8E0;
        int g = glyphSize(size);
        glyph.draw(canvas, x + (size - g) / 2, y + (size - g) / 2, g, ink);
        if (active) {
            canvas.fill(x, y2() - 2, x2(), y2(), UiTheme.ACCENT);
        }
    }

    @Override
    public boolean contains(int mx, int my) {
        return mx >= x - hitPad && mx < x2() + hitPad && my >= y - hitPad && my < y2() + hitPad;
    }
}
