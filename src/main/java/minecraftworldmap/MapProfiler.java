package minecraftworldmap;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Per-frame profiling sink for {@code MapScreen}. Records metrics every perf-log
 * tick (1s) and can capture a full {@link RenderScene} (terrain colour grid +
 * geometry) to disk for offline replay in {@code RenderCostModel} / tests.
 *
 * <p>Enabled only when system property {@code worldmap.capture=1} is set; otherwise
 * a no-op so there is zero cost in normal play.
 */
public final class MapProfiler {
    private MapProfiler() {}

    private static boolean enabled() {
        return Boolean.parseBoolean(System.getProperty("worldmap.capture", "false"));
    }

    /** One frame's sampled metrics, recorded each {@code [WorldMap][perf]} tick. */
    public static final class Sample {
        public long millis; public double fps; public int rects;
        public int ringSegs; public int textCalls; public double terrainMs;
    }

    private static final List<Sample> samples = new ArrayList<>();
    private static int lastCapLog = 0;

    /** Record a per-frame sample (called from MapScreen each perf tick). */
    public static void record(double fps, int rects, int ringSegs, int textCalls, double terrainMs) {
        if (!enabled()) return;
        Sample s = new Sample();
        s.millis = System.currentTimeMillis();
        s.fps = fps; s.rects = rects; s.ringSegs = ringSegs; s.textCalls = textCalls;
        s.terrainMs = terrainMs;
        samples.add(s);
    }

    /** Capture a full terrain scene from a current rebuild (called from MapScreen). */
    public static void captureScene(RenderScene scene) {
        if (!enabled()) return;
        try {
            long ts = System.currentTimeMillis();
            scene.save(Path.of("config/minecraft_world_map/capture/run-" + ts + ".csv"));
        } catch (IOException ignored) {}
    }

    /** Dump all metric samples to CSV. */
    public static void dump(Path path) throws IOException {
        if (path.getParent() != null) Files.createDirectories(path.getParent());
        try (BufferedWriter w = Files.newBufferedWriter(path)) {
            w.write("millis,fps,rects,ringSegs,textCalls,terrainMs\n");
            for (Sample s : samples) {
                w.write(s.millis + "," + s.fps + "," + s.rects + "," + s.ringSegs + ","
                        + s.textCalls + "," + s.terrainMs + "\n");
            }
        }
    }

    /** Parse existing {@code [WorldMap]} log lines into samples for calibration. */
    public static List<Sample> parseLog(Path log) throws IOException {
        List<Sample> out = new ArrayList<>();
        try (BufferedReader r = Files.newBufferedReader(log)) {
            String line;
            while ((line = r.readLine()) != null) {
                if (!line.contains("[WorldMap][perf]")) continue;
                Sample s = new Sample();
                s.fps = grab(line, "fps=", " ");
                s.rects = (int) grab(line, "chunksInView=", " ");
                s.ringSegs = (int) grab(line, "ringSegs=", " ");
                s.textCalls = (int) grab(line, "textCalls=", " ");
                out.add(s);
            }
        }
        return out;
    }

    /** Trim so memory stays bounded during long sessions. */
    public static void maybeTrim() {
        if (!enabled()) return;
        long now = System.currentTimeMillis();
        if (now - lastCapLog < 30000) return;
        lastCapLog = (int) now;
        while (samples.size() > 600) samples.remove(0);
    }

    /** Double value for key=... delimited by end (space or end-of-line). */
    private static double grab(String line, String key, String end) {
        int i = line.indexOf(key);
        if (i < 0) return 0;
        int j = line.indexOf(end, i + key.length());
        String v = (j < 0) ? line.substring(i + key.length()).trim()
                : line.substring(i + key.length(), j).trim();
        try { return Double.parseDouble(v); } catch (NumberFormatException n) { return 0; }
    }
}