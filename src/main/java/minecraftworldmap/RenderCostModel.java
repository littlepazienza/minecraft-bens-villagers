package minecraftworldmap;

/**
 * Pure draw-call cost model that mirrors {@code MapScreen}'s renderer, with no
 * Minecraft dependencies. This lets us profile, replay, and sweep rendering
 * algorithms offline (JUnit / a small main) and pick parameters that minimize
 * per-frame draw calls — the dominant FPS cost — without launching the game.
 *
 * <p>Keep the formulas here as the SINGLE source of truth: {@code MapScreen}
 * calls {@link #cellSize} and {@link #ringSegments} so the model matches production.
 *
 * <p>A "draw call" is one {@code MapCanvas.fill/outline/text} invocation; on the
 * real client each is an expensive GUI state change, so total draw calls per frame
 * is what correlates with FPS (empirically ~500 calls ≈ 100 fps, ~1800 ≈ 1.5 fps).
 */
public final class RenderCostModel {
    private RenderCostModel() {}

    /** Sentinel for "not drawn" cells (outside the telescope lens); splits runs. */
    public static final int SKIP = Integer.MIN_VALUE;

    /** Terrain cell size in blocks so each cell is ~{@code targetPx} screen px across. */
    public static int cellSize(double scale, int targetPx) {
        if (scale <= 0) return targetPx;
        return Math.max(2, Math.min(48, (int) Math.ceil(targetPx / scale)));
    }

    /** Fills emitted by one circle outline of pixel radius {@code r}. */
    public static int ringSegments(int r) {
        if (r <= 4) return 1; // tiny dot collapses to a single fill
        int seg = (int) (2 * Math.PI * r / 6);
        return Math.max(16, Math.min(48, seg));
    }

    /** Fills emitted by one POI/village dot (filled circle r + outline). */
    public static int dotFills(int r) {
        int filled = r <= 2 ? 1 : (2 * r + 1);
        return filled + ringSegments(r);
    }

    /**
     * Horizontal run-length batching over a colour grid (matches renderTerrain).
     * {@code colors[row*cols + col]}; {@link #SKIP} entries draw nothing and break
     * runs. Returns the number of fill rects.
     */
    public static int terrainRuns(int[] colors, int cols, int rows) {
        int rects = 0;
        for (int r = 0; r < rows; r++) {
            int prev = SKIP;
            for (int c = 0; c < cols; c++) {
                int col = colors[r * cols + c];
                if (col == SKIP) { prev = SKIP; continue; }
                if (col != prev) { rects++; prev = col; }
            }
        }
        return rects;
    }

    /** Radius (px) of a bell ring: 48 blocks * scale. */
    public static int bellRingRadiusPx(double scale) {
        return (int) Math.round(48 * scale);
    }
}
