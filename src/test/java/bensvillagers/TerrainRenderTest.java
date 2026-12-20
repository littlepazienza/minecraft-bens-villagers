package bensvillagers;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.File;
import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;

/**
 * Renders terrain headlessly to a PNG and asserts cell colors, so terrain
 * rendering is verified without launching Minecraft.
 *
 * <p>Uses vanilla-map-color ints throughout — no Minecraft registry bootstrap
 * required. Mirrors how SeedSight/Oaks color each cell from the top block's
 * MapColor.
 */
@DisplayName("Headless terrain render")
class TerrainRenderTest {

    @Test
    @DisplayName("terrain renders coherent regions from vanilla MapColor: grass, stone path, wood house, hay, cherry")
    void terrainRegions() throws IOException {
        StubWorldReader world = new StubWorldReader(64, 64); // all grass at y=64

        // Stone path (stone MapColor): blocks z=20..24, all x
        world.setRectangle(0, 20, 63, 24, 0xFF7f7f7f);
        // Wood house (planks/brown MapColor): blocks x=30..40, z=30..40
        world.setRectangle(30, 30, 40, 40, 0xFFA65A2B);
        // Hay bale (pale yellow): single block (50, 50)
        world.setTopBlock(50, 50, 0xFFE8C968);
        // Cherry leaves (pink): blocks x=55..59, z=55..59
        world.setRectangle(55, 55, 59, 59, 0xFFDDA0DD);

        int scale = 1;
        int cellSz = Math.max(1, Math.min(16, (int) Math.ceil(4.0 / scale))); // = 4

        HeadlessCanvas canvas = new HeadlessCanvas(64, 64);
        for (int cz = 0; cz < 64 / cellSz; cz++) {
            for (int cx = 0; cx < 64 / cellSz; cx++) {
                Integer color = TerrainMap.readTopBlockColor(world,
                        cx * cellSz + cellSz / 2, cz * cellSz + cellSz / 2);
                if (color == null) color = 0xFF333333;
                canvas.fill(cx * cellSz, cz * cellSz, (cx + 1) * cellSz, (cz + 1) * cellSz, color);
            }
        }

        File out = new File("build/terrain-test.png");
        out.getParentFile().mkdirs();
        canvas.savePng(out);

        // Assert coherent regions (center pixel of each cell).
        assertGrass(canvas, 2, 2, cellSz);      // grass field (cell center z=10, outside stone band)
        assertStone(canvas, 2, 5, cellSz);      // stone path (cell center z=22)
        assertHouse(canvas, 8, 8, cellSz);      // wood house (cell center x=34,z=34)
        assertHay(canvas, 12, 12, cellSz);      // hay bale (cell center x=50,z=50)
        assertCherry(canvas, 14, 14, cellSz);   // cherry leaves (cell center x=57,z=57)

        System.out.println("[WorldMap][harness] wrote " + out.getAbsolutePath());
    }

    private void assertGrass(HeadlessCanvas c, int cx, int cz, int cellSz) {
        int px = cx * cellSz + cellSz / 2, pz = cz * cellSz + cellSz / 2;
        assertEquals(0xFF5d9b3a, c.getPixel(px, pz), "grass cell at cell(" + cx + "," + cz + ")");
    }

    private void assertStone(HeadlessCanvas c, int cx, int cz, int cellSz) {
        int px = cx * cellSz + cellSz / 2, pz = cz * cellSz + cellSz / 2;
        assertEquals(0xFF7f7f7f, c.getPixel(px, pz), "stone cell at cell(" + cx + "," + cz + ")");
    }

    private void assertHouse(HeadlessCanvas c, int cx, int cz, int cellSz) {
        int px = cx * cellSz + cellSz / 2, pz = cz * cellSz + cellSz / 2;
        assertEquals(0xFFA65A2B, c.getPixel(px, pz), "wood-house cell at cell(" + cx + "," + cz + ")");
    }

    private void assertHay(HeadlessCanvas c, int cx, int cz, int cellSz) {
        int px = cx * cellSz + cellSz / 2, pz = cz * cellSz + cellSz / 2;
        assertEquals(0xFFE8C968, c.getPixel(px, pz), "hay cell at cell(" + cx + "," + cz + ")");
    }

    private void assertCherry(HeadlessCanvas c, int cx, int cz, int cellSz) {
        int px = cx * cellSz + cellSz / 2, pz = cz * cellSz + cellSz / 2;
        assertEquals(0xFFDDA0DD, c.getPixel(px, pz), "cherry-leaves cell at cell(" + cx + "," + cz + ")");
    }
}
