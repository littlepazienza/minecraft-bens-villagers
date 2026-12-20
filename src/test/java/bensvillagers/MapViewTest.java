package bensvillagers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import org.junit.jupiter.api.Test;

class MapViewTest {
    private static void assertFilled(MapView view, TerrainArea area) {
        double e = 1e-6;
        assertTrue(view.worldX(view.left) >= area.minX() - e && view.worldX(view.left + view.size) <= area.maxX() + e
                && view.worldZ(view.top) >= area.minZ() - e && view.worldZ(view.top + view.size) <= area.maxZ() + e,
                "gap in the lens at " + view.centerX + "," + view.centerZ + " zoom " + view.zoom);
    }

    @Test
    void lensStaysFullHoweverThePlayerMoves() {
        Random random = new Random(1);
        for (int[] screen : new int[][] {{427, 240}, {320, 240}, {1920, 1080}, {240, 427}}) {
            for (TerrainArea area : new TerrainArea[] {new TerrainArea(-200, 100, 150, 400),
                    new TerrainArea(0, 0, 16, 16), new TerrainArea(-256, -256, 256, 256)}) {
                MapView view = new MapView();
                view.resize(screen[0], screen[1]);
                view.lookAt(0, 0, 80);
                view.clamp(area);
                for (int i = 0; i < 500; i++) {
                    if (random.nextBoolean()) view.pan(random.nextInt(400) - 200, random.nextInt(400) - 200);
                    else view.zoomAt(random.nextInt(screen[0]), random.nextInt(screen[1]),
                            Math.pow(1.15, random.nextInt(21) - 10), area);
                    view.clamp(area);
                    assertFilled(view, area);
                }
            }
        }
    }

    @Test
    void zoomKeepsThePointUnderTheMouse() {
        TerrainArea area = new TerrainArea(-256, -256, 256, 256);
        MapView view = new MapView();
        view.resize(427, 240);
        view.lookAt(10, 20, 60);
        double x = view.worldX(250), z = view.worldZ(90);
        view.zoomAt(250, 90, 1.5, area);
        assertEquals(x, view.worldX(250), 1e-6);
        assertEquals(z, view.worldZ(90), 1e-6);
    }

    @Test
    void resizingTheWindowShowsTheSameBlocks() {
        MapView view = new MapView();
        view.resize(427, 240);
        view.lookAt(10, 20, 60);
        view.resize(1280, 720);
        assertEquals(60, view.halfSpan(), 1e-6);
        assertEquals(10, view.centerX, 1e-6);
    }

    @Test
    void terrainAreaHasNoGaps() {
        // Loaded chunks form a disc, as the server sends them, with one missing.
        TerrainArea.ChunkTest loaded = (x, z) -> Math.hypot(x - 3, z + 2) <= 10 && !(x == 8 && z == -2);
        TerrainArea area = TerrainArea.around(3, -2, 16, loaded);
        assertTrue(area.width() >= 160 && area.height() >= 160, area.toString());
        for (int x = area.minX() / 16; x < area.maxX() / 16; x++) {
            for (int z = area.minZ() / 16; z < area.maxZ() / 16; z++) assertTrue(loaded.test(x, z), x + "," + z);
        }
        assertNull(TerrainArea.around(0, 0, 16, (x, z) -> false));
        assertEquals(new TerrainArea(-256, -256, 256, 256), TerrainArea.around(0, 0, 16, (x, z) -> true));
    }
}
