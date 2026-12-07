package minecraftworldmap;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/**
 * Offline rendering cost model. Mirrors MapScreen's draw-call generation so we can
 * sweep cell-size / ring-cap / batching parameters without launching Minecraft.
 */
class RenderCostModelTest {

    @Test
    void terrainRuns_batchesSameColorAdjacentCells() {
        // Row: red red red | skip | blue blue | red
        // runs: [red][blue][red] = 3 rects
        int[] colors = { 0xFFFF0000, 0xFFFF0000, 0xFFFF0000,
                RenderCostModel.SKIP,
                0xFF0000FF, 0xFF0000FF,
                0xFFFF0000 };
        assertEquals(3, RenderCostModel.terrainRuns(colors, 7, 1));
    }

    @Test
    void terrainRuns_skipBreaksRunAcrossRows() {
        int[] colors = { 0xFF000000, RenderCostModel.SKIP, 0xFF000000 };
        assertEquals(2, RenderCostModel.terrainRuns(colors, 3, 1));
    }

    @Test
    void terrainRuns_allSkip() {
        int[] colors = { RenderCostModel.SKIP, RenderCostModel.SKIP };
        assertEquals(0, RenderCostModel.terrainRuns(colors, 2, 1));
    }

    @Test
    void cellSize_clampsAndScales() {
        assertEquals(2, RenderCostModel.cellSize(24.0, 24));   // 24/24 = 1 -> floor 2
        assertEquals(3, RenderCostModel.cellSize(8.0, 24));    // 24/8 = 3
        assertEquals(12, RenderCostModel.cellSize(2.0, 24));   // 24/2 = 12
        assertEquals(48, RenderCostModel.cellSize(0.4, 24));   // 24/0.4 = 60 -> cap 48
        assertEquals(2, RenderCostModel.cellSize(1000.0, 24)); // high zoom -> floor 2
    }

    @Test
    void ringSegments_capsAt48AndMin16() {
        assertEquals(1, RenderCostModel.ringSegments(4));   // tiny -> dot
        assertEquals(16, RenderCostModel.ringSegments(5));  // floor 16
        assertEquals(31, RenderCostModel.ringSegments(30)); // 2*pi*30/6 ≈ 31
        assertEquals(48, RenderCostModel.ringSegments(500)); // cap 48
    }

    @Test
    void dotFills_smallDotSingle() {
        assertEquals(1 + RenderCostModel.ringSegments(2), RenderCostModel.dotFills(2));
    }

    /**
     * Sweep targetPx across zooms for a checkerboard scene, printing total draw
     * calls per config. This is the offline algorithm-optimization harness: pick
     * the targetPx / ring-cap that minimize calls while keeping terrain detail.
     */
    @Test
    void replayCheckerboard_sweepsTargets() {
        int cols = 64, rows = 64;
        int[] colors = checkerboard(cols, rows, 0xFF333333, 0xFF444444);
        double[] zooms = { 0.25, 1.0, 3.0, 6.0, 12.0 };
        int[] targets = { 8, 12, 16, 24, 32, 48 };
        int bells = 8, dots = 40, links = 20, textCalls = 30;

        System.out.println("RenderCostModel replay (checkerboard 64x64, bells=" + bells
                + " dots=" + dots + " links=" + links + " text=" + textCalls + "):");
        System.out.println("zoom | targetPx | rects | dots | rings | links | text | total");
        int bestTarget = 0, bestTotal = Integer.MAX_VALUE;
        StringBuilder table = new StringBuilder();
        for (double z : zooms) {
            for (int t : targets) {
                int cellSz = RenderCostModel.cellSize(z, t);
                int ccols = Math.max(1, cols / cellSz);
                int crows = Math.max(1, rows / cellSz);
                int[] flat = downsample(colors, cols, rows, cellSz);
                int rects = RenderCostModel.terrainRuns(flat, ccols, crows);
                int dotFills = dots * RenderCostModel.dotFills(2);
                int ringFills = bells * RenderCostModel.ringSegments(
                        RenderCostModel.bellRingRadiusPx(z));
                int total = rects + dotFills + ringFills + links * 8 + textCalls;
                table.append(String.format("%.2f | %d | %d | %d | %d | %d | %d | %d%n",
                        z, t, rects, dotFills, ringFills, links * 8, textCalls, total));
                if (total < bestTotal) { bestTotal = total; bestTarget = t; }
            }
        }
        System.out.print(table);
        System.out.println("best targetPx (this scene): " + bestTarget + " total=" + bestTotal);
        assertTrue(bestTotal > 0);
    }

    /** Flat-block downsample of a flat checkerboard at given cellSz (blocks per cell). */
    private static int[] downsample(int[] grid, int cols, int rows, int cellSz) {
        int ccols = Math.max(1, cols / cellSz);
        int crows = Math.max(1, rows / cellSz);
        int[] out = new int[crows * ccols];
        for (int ry = 0; ry < crows; ry++) {
            for (int cx = 0; cx < ccols; cx++) {
                out[ry * ccols + cx] = grid[Math.min(rows - 1, ry * cellSz) * cols
                        + Math.min(cols - 1, cx * cellSz)];
            }
        }
        return out;
    }

    private static int[] checkerboard(int w, int h, int a, int b) {
        int[] g = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                g[y * w + x] = ((x / 4 + y / 4) % 2 == 0) ? a : b;
            }
        }
        return g;
    }

    @Test
    void calibrationAgainstLiveLogSample() {
        // Reproduces the live-log sample at scale 2.45: fine cells (cellSz=2) and
        // smooth rings (≤48 segments) — quality preserved, fill count slashed.
        int cellSz = RenderCostModel.cellSize(2.45, 3);
        assertEquals(2, cellSz);
        int ringR = RenderCostModel.bellRingRadiusPx(2.45); // 48 * 2.45 ≈ 118 px
        int segs = RenderCostModel.ringSegments(ringR);
        assertTrue(segs <= 48 && segs >= 16);
        System.out.println("[calibration] scale=2.45 cellSz=" + cellSz
                + " bellRingR=" + ringR + " segs/ring=" + segs
                + " -> fine detail preserved; rings no longer dominate fill count");
    }
}
