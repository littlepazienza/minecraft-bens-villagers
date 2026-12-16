package bensvillagers;

/**
 * Pure geometry for the placement "ghost" preview — the vanilla-style
 * affordance that replaced the old text hint bar ("click map to place…").
 * When placement/move is armed, the ghost disc follows the cursor: accent
 * while the spot is legal (inside the current village), danger when it
 * isn't. The map itself says yes/no; no sentence needs to.
 */
public final class PlacementGhost {

    private PlacementGhost() {
    }

    /** On-screen disc radius for a world radius at the current zoom. */
    public static int discRadiusPx(double worldRadius, double zoom) {
        long r = Math.round(worldRadius * zoom);
        if (r < 4) return 4;
        if (r > 2000) return 2000;
        return (int) r;
    }

    /**
     * Half-width of the lens circle at row {@code y} (for chord-clipping
     * the disc scanline by scanline so it never leaves the telescope).
     * 0 when the row is outside the lens.
     */
    public static int chordHalfWidth(int lensCx, int lensCy, int lensR, int y) {
        double dy = y - lensCy;
        if (Math.abs(dy) >= lensR) return 0;
        return (int) Math.floor(Math.sqrt((double) lensR * lensR - dy * dy));
    }

    /**
     * May a new area be placed at world (wx,wz)? Same rule the click
     * enforces (scope): inside the current village's computed radius
     * (boundary inclusive). No village -> nowhere is legal.
     */
    public static boolean canPlace(double wx, double wz,
                                   double villageCx, double villageCz, double villageRadius,
                                   boolean hasVillage) {
        if (!hasVillage) return false;
        return Math.hypot(wx - villageCx, wz - villageCz) <= villageRadius;
    }
}
