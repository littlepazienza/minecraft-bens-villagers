package minecraftworldmap;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Replays real captured {@code [WorldMap][perf]} log lines through the offline
 * cost model. This is the "capture data → replay offline → optimize" loop:
 * point it at a latest.log (or a shipped capture) and it prints fps vs draw-call
 * breakdown so you can see which stage dominates and tune algorithms.
 *
 * <p>Skips gracefully when no log is present (CI / clean checkout).
 */
class MapProfilerCalibrationTest {

    @Test
    void replayLatestLogIfPresent() throws Exception {
        Path log = Path.of(System.getProperty("user.home"),
                "AppData/Roaming/.minecraft/logs/latest.log");
        if (!Files.isRegularFile(log)) {
            System.out.println("[calibration] no client log at " + log + " — skipping");
            return;
        }
        List<MapProfiler.Sample> samples = MapProfiler.parseLog(log);
        if (samples.isEmpty()) {
            System.out.println("[calibration] no [WorldMap][perf] lines in " + log);
            return;
        }
        System.out.println("[calibration] replaying " + samples.size() + " perf samples from " + log);
        System.out.println("fps | rects | ringSegs | textCalls | estCalls(rects+rings+text)");
        double worstFps = Double.MAX_VALUE, bestFps = 0;
        for (MapProfiler.Sample s : samples) {
            int est = s.rects + s.ringSegs + s.textCalls;
            System.out.printf("%.1f | %d | %d | %d | %d%n",
                    s.fps, s.rects, s.ringSegs, s.textCalls, est);
            worstFps = Math.min(worstFps, s.fps);
            bestFps = Math.max(bestFps, s.fps);
        }
        System.out.printf("[calibration] fps range %.1f..%.1f%n", worstFps, bestFps);
        // Sanity: the model must never report negative draw calls.
        for (MapProfiler.Sample s : samples) {
            assertTrue(s.rects >= 0 && s.ringSegs >= 0 && s.textCalls >= 0);
        }
    }

    @Test
    void sceneRoundTripCsv() throws Exception {
        // Build a small scene, save, reload, verify identical.
        int cols = 8, rows = 4;
        int[] colors = new int[cols * rows];
        for (int i = 0; i < colors.length; i++) colors[i] = (i % 3 == 0) ? RenderCostModel.SKIP : 0xFF00FF00;
        RenderScene scene = new RenderScene(2.0, 520, 400, cols, rows, colors, 3, 10, 5, 12);
        Path tmp = Files.createTempFile("scene", ".csv");
        try {
            scene.save(tmp);
            RenderScene loaded = RenderScene.load(tmp);
            assertEquals(scene.scale, loaded.scale);
            assertEquals(scene.cols, loaded.cols);
            assertEquals(scene.rows, loaded.rows);
            assertArrayEquals(scene.colors, loaded.colors);
            assertEquals(scene.bells, loaded.bells);
            assertEquals(scene.terrainRects(), loaded.terrainRects());
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}