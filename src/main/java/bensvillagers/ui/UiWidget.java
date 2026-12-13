package bensvillagers.ui;

import bensvillagers.MapCanvas;
import net.minecraft.client.gui.Font;

/**
 * Common contract for every Town Map UI element (1.0.0 widget archetypes).
 *
 * <p>A widget knows its bounds, whether the pointer is over it, and how to
 * draw itself through the {@link MapCanvas} surface using {@link UiTheme}
 * tokens. Widgets are pure view objects: they hold no game state and never
 * call back into the screen — MapScreen owns interaction and passes hover
 * state in. That keeps each archetype headless-testable (see UiWidgetsTest).
 */
public interface UiWidget {

    int x();
    int y();
    int width();
    int height();

    default int x2() { return x() + width(); }
    default int y2() { return y() + height(); }

    /** True when (mx,my) is inside this widget's bounds (inclusive-exclusive, like MC widgets). */
    default boolean contains(int mx, int my) {
        return mx >= x() && mx < x2() && my >= y() && my < y2();
    }

    /** Draw this widget. {@code font} may be null only for widgets that draw no text. */
    void render(MapCanvas canvas, Font font, boolean hovered);
}
