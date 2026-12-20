package bensvillagers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import org.junit.jupiter.api.Test;

class MapViewTest {
    private static void assertFilled(MapView view, TerrainArea area) {
        for (int x : new int[] {view.left, view.left + view.size}) {
            for (int z : new int[] {view.top, view.top + view.size}) {
                double d = Math.hypot(view.worldX(x) - area.centerX(), view.worldZ(z) - area.centerZ());
                assertTrue(d <= area.radius() + 1e-6,
                        "gap in the lens at " + view.centerX + "," + view.centerZ + " zoom " + view.zoom);
            }
        }
    }

    private static TerrainArea area(int chunks, double needed) {
        return TerrainArea.around(0, 0, chunks, needed, (x, z) -> true);
    }

    @Test
    void lensStaysFullHoweverThePlayerMoves() {
        Random random = new Random(1);
        for (int[] screen : new int[][] {{427, 240}, {320, 240}, {1920, 1080}, {240, 427}}) {
            for (TerrainArea area : new TerrainArea[] {new TerrainArea(-25, 250, 175, 120),
                    area(0, 300), area(16, 0), area(20, 330)}) {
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
        TerrainArea area = area(16, 0);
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
        TerrainArea.ChunkTest loaded = (x, z) -> Math.hypot(x - 3, z + 2) <= 10 && !(x == 10 && z == -2);
        TerrainArea area = TerrainArea.around(3, -2, 16, 0, loaded);
        assertEquals(7 * 16 - 8, area.radius(), 1e-6); // up to the near side of the missing chunk
        for (int x = -300; x < 300; x++) {
            for (int z = -300; z < 300; z++) {
                if (Math.hypot(x + 0.5 - area.centerX(), z + 0.5 - area.centerZ()) >= area.radius()) continue;
                assertTrue(loaded.test(Math.floorDiv(x, 16), Math.floorDiv(z, 16)), x + "," + z);
            }
        }
        assertNull(TerrainArea.around(0, 0, 16, 0, (x, z) -> false));
        assertEquals(16 * 16 + 8, area(16, 0).radius(), 1e-6);
    }

    @Test
    void villageLargerThanTheLensCanBePannedToItsEdges() {
        for (int edge : new int[] {200, 250, 280}) {
            TerrainArea area = area(20, edge); // 328 blocks loaded, at most 464 across in the lens
            MapView view = new MapView();
            view.resize(640, 360);
            view.lookAt(0, 0, 10_000);
            view.clamp(area);
            assertEquals(area.widest(), view.halfSpan(), 1e-6);
            for (int[] way : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                for (int i = 0; i < 50; i++) {
                    view.pan(-way[0] * 20, -way[1] * 20);
                    view.clamp(area);
                }
                int x = view.screenX(8 + way[0] * (edge - 1)), z = view.screenY(8 + way[1] * (edge - 1));
                assertTrue(view.contains(x, z), "edge " + edge + " not reachable " + way[0] + "," + way[1]);
                assertFilled(view, area);
                view.lookAt(0, 0, 10_000);
                view.clamp(area);
            }
        }
    }

    @Test
    void zoomedAllTheWayOutIsFarAtEveryGuiScale() {
        TerrainArea area = area(20, 240);
        for (int scale = 1; scale <= 6; scale++) {
            MapView view = new MapView();
            view.resize(1920 / scale, 1080 / scale);
            view.lookAt(0, 0, 10_000);
            view.clamp(area);
            assertTrue(view.isFar(area), "scale " + scale);
            view.lookAt(0, 0, 40);
            view.clamp(area);
            assertFalse(view.isFar(area), "scale " + scale);
        }
    }
}
