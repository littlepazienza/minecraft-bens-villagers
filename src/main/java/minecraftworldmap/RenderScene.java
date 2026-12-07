package minecraftworldmap;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * A captured map frame: a terrain colour grid plus the zoom/panel geometry and
 * POI / bell / link / text counts. Serialised as CSV so a real run can be
 * captured from {@code MapScreen}, shipped around, and replayed offline to
 * profile and optimise the rendering algorithms.
 *
 * <p>CSV format (one file per captured run):
 * <pre>
 * # meta scale=.. panelW=.. panelH=.. cols=.. rows=.. bells=.. dots=.. links=.. text=..
 * # colors (ARGB hex, or SKIP for outside-lens), row-major, cols per line
 * FFFFFFFF 00000000 ...
 * </pre>
 */
public final class RenderScene {
    public double scale;
    public int panelW, panelH;
    public int cols, rows;
    public int[] colors;      // row-major, length cols*rows; RenderCostModel.SKIP = not drawn
    public int bells;         // number of bell rings drawn this frame
    public int dots;          // number of POI/village dots drawn this frame
    public int links;         // number of link line segments drawn this frame
    public int textCalls;     // number of text() calls this frame

    public RenderScene(double scale, int panelW, int panelH, int cols, int rows,
                       int[] colors, int bells, int dots, int links, int textCalls) {
        this.scale = scale;
        this.panelW = panelW;
        this.panelH = panelH;
        this.cols = cols;
        this.rows = rows;
        this.colors = colors;
        this.bells = bells;
        this.dots = dots;
        this.links = links;
        this.textCalls = textCalls;
    }

    /** Terrain fill rects for the current cell size (default 24px target). */
    public int terrainRects() {
        return RenderCostModel.terrainRuns(colors, cols, rows);
    }

    /** Terrain fill rects if we re-bucketed the grid to {@code targetPx}-px cells. */
    public int terrainRectsAt(int targetPx) {
        int cellSz = RenderCostModel.cellSize(scale, targetPx);
        int baseCell = RenderCostModel.cellSize(scale, 2); // finest capture resolution
        int factor = Math.max(1, cellSz / baseCell);
        int[] ds = downsample(factor);
        int dcols = cols / factor;
        int drows = rows / factor;
        return RenderCostModel.terrainRuns(ds, dcols, drows);
    }

    /** Total draw calls for the current parameters (terrain + dots + rings + links + text). */
    public int totalDrawCalls() {
        return terrainRects()
                + dots * RenderCostModel.dotFills(2)
                + bells * RenderCostModel.ringSegments(RenderCostModel.bellRingRadiusPx(scale))
                + links * 8
                + textCalls;
    }

    /** Total draw calls if terrain used {@code targetPx}-px cells. */
    public int totalDrawCallsAt(int targetPx) {
        return terrainRectsAt(targetPx)
                + dots * RenderCostModel.dotFills(2)
                + bells * RenderCostModel.ringSegments(RenderCostModel.bellRingRadiusPx(scale))
                + links * 8
                + textCalls;
    }

    /** Box-average downsample by an integer factor; SKIP cells are ignored (majority of non-skip). */
    public int[] downsample(int factor) {
        if (factor <= 1) return colors.clone();
        int dcols = cols / factor;
        int drows = rows / factor;
        int[] out = new int[dcols * drows];
        for (int ry = 0; ry < drows; ry++) {
            for (int rx = 0; rx < dcols; rx++) {
                int counts0 = 0; int lastNonSkip = RenderCostModel.SKIP; int nonSkip = 0;
                // pick the most common non-skip colour in the block
                java.util.HashMap<Integer, Integer> hist = new java.util.HashMap<>();
                for (int y = 0; y < factor; y++) {
                    for (int x = 0; x < factor; x++) {
                        int col = colors[(ry * factor + y) * cols + (rx * factor + x)];
                        if (col == RenderCostModel.SKIP) continue;
                        hist.merge(col, 1, Integer::sum);
                        nonSkip++;
                    }
                }
                if (nonSkip == 0) { out[ry * dcols + rx] = RenderCostModel.SKIP; continue; }
                int best = RenderCostModel.SKIP, bestCount = -1;
                for (var e : hist.entrySet()) if (e.getValue() > bestCount) { bestCount = e.getValue(); best = e.getKey(); }
                out[ry * dcols + rx] = best;
            }
        }
        return out;
    }

    // ---- CSV I/O ----

    public void save(Path path) throws IOException {
        if (path.getParent() != null) Files.createDirectories(path.getParent());
        try (BufferedWriter w = Files.newBufferedWriter(path)) {
            w.write("# meta scale=" + scale + " panelW=" + panelW + " panelH=" + panelH
                    + " cols=" + cols + " rows=" + rows + " bells=" + bells + " dots=" + dots
                    + " links=" + links + " text=" + textCalls + "\n");
            for (int r = 0; r < rows; r++) {
                StringBuilder sb = new StringBuilder(cols * 9);
                for (int c = 0; c < cols; c++) {
                    if (c > 0) sb.append(' ');
                    int col = colors[r * cols + c];
                    if (col == RenderCostModel.SKIP) sb.append("SKIP");
                    else sb.append(Integer.toHexString(col));
                }
                w.write(sb.toString());
                w.newLine();
            }
        }
    }

    public static RenderScene load(Path path) throws IOException {
        try (BufferedReader r = Files.newBufferedReader(path)) {
            String meta = null;
            List<int[]> rowList = new ArrayList<>();
            String line;
            while ((line = r.readLine()) != null) {
                if (line.isEmpty()) continue;
                if (line.startsWith("# meta")) { meta = line; continue; }
                if (line.startsWith("#")) continue;
                String[] toks = line.trim().split("\\s+");
                int[] row = new int[toks.length];
                for (int i = 0; i < toks.length; i++) {
                    row[i] = toks[i].equals("SKIP") ? RenderCostModel.SKIP
                            : (int) Long.parseLong(toks[i], 16);
                }
                rowList.add(row);
            }
            if (meta == null) throw new IOException("missing # meta line in " + path);
            double scale = 1; int panelW = 0, panelH = 0, cols = 0, rows = 0;
            int bells = 0, dots = 0, links = 0, text = 0;
            for (String kv : meta.substring("# meta".length()).trim().split("\\s+")) {
                int eq = kv.indexOf('=');
                if (eq < 0) continue;
                String k = kv.substring(0, eq), v = kv.substring(eq + 1);
                switch (k) {
                    case "scale" -> scale = Double.parseDouble(v);
                    case "panelW" -> panelW = Integer.parseInt(v);
                    case "panelH" -> panelH = Integer.parseInt(v);
                    case "cols" -> cols = Integer.parseInt(v);
                    case "rows" -> rows = Integer.parseInt(v);
                    case "bells" -> bells = Integer.parseInt(v);
                    case "dots" -> dots = Integer.parseInt(v);
                    case "links" -> links = Integer.parseInt(v);
                    case "text" -> text = Integer.parseInt(v);
                    default -> { }
                }
            }
            int[] colors = new int[cols * rows];
            for (int ry = 0; ry < rows; ry++) {
                int[] row = rowList.get(ry);
                for (int cx = 0; cx < cols; cx++) colors[ry * cols + cx] = row[cx];
            }
            return new RenderScene(scale, panelW, panelH, cols, rows, colors, bells, dots, links, text);
        }
    }
}