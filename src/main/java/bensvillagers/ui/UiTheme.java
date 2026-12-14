package bensvillagers.ui;

/**
 * Single source of truth for the Town Map UI's look (1.0.0 style direction,
 * user-approved 2026-12-13): warm parchment-and-ink, grounded in vanilla
 * Minecraft UI proportions (20px-tall buttons, ~9px font, inset fields).
 *
 * <p>Widgets in this package draw ONLY through these tokens — no literal colors
 * at call sites — so one edit here restyles the whole map screen. Colors are
 * ARGB ints matching the {@link bensvillagers.MapCanvas} contract.
 */
public final class UiTheme {

    private UiTheme() {}

    // ---- Palette: parchment & ink over deep brown-black (vanilla-adjacent) ----
    public static final int PANEL_FILL        = 0xE8EAD9B8; // parchment panel (slightly translucent)
    public static final int PANEL_FILL_SOLID  = 0xFFEAD9B8;
    public static final int PANEL_BORDER      = 0xFF6B4F2A; // ink-brown outline
    public static final int PANEL_BORDER_DARK = 0xFF3E2C14;
    public static final int INSET_FILL        = 0xFF2A2118; // recessed field (vanilla text-field feel)
    public static final int INSET_BORDER      = 0xFF8A6D3B;

    public static final int BUTTON_FILL         = 0xFF7A5C33; // warm oak
    public static final int BUTTON_FILL_HOVER   = 0xFF8F6E3E;
    public static final int BUTTON_FILL_PRESSED = 0xFF5F4726;
    public static final int BUTTON_BORDER       = 0xFF2E2110;
    public static final int BUTTON_BORDER_LIGHT = 0xFFC9A86A; // top-edge highlight (vanilla bevel)

    public static final int ROW_FILL         = 0xFFDCC9A0;
    public static final int ROW_FILL_HOVER   = 0xFFE8D5AE;
    public static final int ROW_FILL_SELECTED = 0xFFB98A45;

    public static final int ACCENT       = 0xFFFFD447; // gold — selection/primary only
    public static final int ACCENT_DARK  = 0xFF8A6D1F;
    public static final int TEXT_ON_PANEL   = 0xFF2E2110; // dark ink on parchment
    public static final int TEXT_ON_BUTTON  = 0xFFF5EAD0; // cream on oak
    public static final int TEXT_MUTED      = 0xFF5F4A2A; // deepened 2026-12-14: small muted text was too low-contrast on parchment
    public static final int TEXT_PLACEHOLDER = 0xFF9A8560;
    public static final int DANGER          = 0xFFB23B2E;

    // ---- Metrics (vanilla-scaled; multiply by uiScale at the call site) ----
    public static final int BUTTON_HEIGHT = 20;   // vanilla button height
    public static final int FIELD_HEIGHT  = 18;   // vanilla text-field height
    public static final int PAD_SM = 4;
    public static final int PAD_MD = 6;
    public static final int PAD_LG = 10;
    public static final int BORDER = 1;
    public static final int ROW_GAP = 3;

    /** High-contrast accessibility mode (ModSettings): near-white panels,
     *  black borders, saturated accent. Widgets must call the accessor
     *  methods below instead of constants where contrast matters. */
    public static volatile boolean highContrastMode = false;

    public static int panelFill() { return highContrastMode ? 0xF2FFF6E0 : PANEL_FILL; }
    public static int panelFillSolid() { return highContrastMode ? 0xFFFFF6E0 : PANEL_FILL_SOLID; }
    public static int panelBorder() { return highContrastMode ? 0xFF000000 : PANEL_BORDER; }
    public static int panelBorderDark() { return highContrastMode ? 0xFF000000 : PANEL_BORDER_DARK; }

    /** Button face color for a widget state. */
    public static int buttonFill(boolean hovered, boolean pressed) {
        if (pressed) return BUTTON_FILL_PRESSED;
        return hovered ? BUTTON_FILL_HOVER : BUTTON_FILL;
    }

    /** List-row face color for a widget state. */
    public static int rowFill(boolean hovered, boolean selected) {
        if (highContrastMode) {
            if (selected) return 0xFFFFC400;
            return hovered ? 0xFFFFFFFF : 0xFFFFF2CC;
        }
        if (selected) return ROW_FILL_SELECTED;
        return hovered ? ROW_FILL_HOVER : ROW_FILL;
    }
}
