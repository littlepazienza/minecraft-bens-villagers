package bensvillagers;

/** A rectangle of blocks; max edges are exclusive. */
record TerrainArea(int minX, int minZ, int maxX, int maxZ) {
    /** Whether a chunk can be shown. */
    interface ChunkTest {
        boolean test(int chunkX, int chunkZ);
    }

    int width() {
        return maxX - minX;
    }

    int height() {
        return maxZ - minZ;
    }

    /**
     * The area around a chunk where every chunk is available: grows one row of chunks at a
     * time on each side for as long as the new row has no gaps. Null if the chunk itself isn't.
     */
    static TerrainArea around(int chunkX, int chunkZ, int maxChunks, ChunkTest available) {
        if (!available.test(chunkX, chunkZ)) return null;
        int x0 = chunkX, x1 = chunkX, z0 = chunkZ, z1 = chunkZ;
        boolean grew = true;
        while (grew) {
            grew = false;
            if (x0 > chunkX - maxChunks && all(x0 - 1, x0 - 1, z0, z1, available)) { x0--; grew = true; }
            if (x1 < chunkX + maxChunks - 1 && all(x1 + 1, x1 + 1, z0, z1, available)) { x1++; grew = true; }
            if (z0 > chunkZ - maxChunks && all(x0, x1, z0 - 1, z0 - 1, available)) { z0--; grew = true; }
            if (z1 < chunkZ + maxChunks - 1 && all(x0, x1, z1 + 1, z1 + 1, available)) { z1++; grew = true; }
        }
        return new TerrainArea(x0 * 16, z0 * 16, (x1 + 1) * 16, (z1 + 1) * 16);
    }

    private static boolean all(int x0, int x1, int z0, int z1, ChunkTest available) {
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) if (!available.test(x, z)) return false;
        }
        return true;
    }
}
