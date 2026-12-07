package minecraftworldmap;

/**
 * Synthetic block grid for deterministic terrain-rendering tests.
 * Each (x, z) column has a single top block at y=64 with grass by default,
 * stone below the surface. Top blocks carry vanilla-map-color ints
 * (0xAARRGGBB) so tests need no Minecraft registry.
 */
public class StubWorldReader implements WorldReader {
    public static final int TOP_Y = 64;

    private final int width;
    private final int depth;
    // topColor[z * width + x]
    private final Integer[] topColor;

    public StubWorldReader(int width, int depth) {
        this.width = width;
        this.depth = depth;
        this.topColor = new Integer[width * depth];
        for (int i = 0; i < topColor.length; i++) {
            topColor[i] = 0xFF5d9b3a; // grass
        }
    }

    public void setTopBlock(int x, int z, int color) {
        topColor[z * width + x] = color;
    }

    public void setRectangle(int x0, int z0, int x1, int z1, int color) {
        for (int z = z0; z <= z1; z++) {
            for (int x = x0; x <= x1; x++) {
                setTopBlock(x, z, color);
            }
        }
    }

    @Override
    public int getHeight(int x, int z) {
        if (x < 0 || x >= width || z < 0 || z >= depth) return -1;
        // Mirrors MC 26.3: Level.getHeight(MOTION_BLOCKING) = topSolidY + 2
        // (Heightmap.getFirstAvailable = topSolidY + 1, then Level.getHeight adds 1).
        return TOP_Y + 2;
    }

    @Override
    public Integer getBlockColor(int x, int y, int z) {
        if (x < 0 || x >= width || z < 0 || z >= depth) return null;
        if (y == TOP_Y) return topColor[z * width + x];
        if (y < TOP_Y) return 0xFF7f7f7f; // ground below surface = stone
        return null; // air above
    }
}
