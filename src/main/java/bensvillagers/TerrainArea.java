package bensvillagers;

/**
 * The round piece of the world the map can show. The game loads chunks in a circle around the
 * player, so a circle reaches further than any square that fits in it.
 *
 * @param widest most blocks from the middle of the lens to its side when zoomed all the way out
 */
record TerrainArea(double centerX, double centerZ, double radius, double widest) {
    /** Whether a chunk can be shown. */
    interface ChunkTest {
        boolean test(int chunkX, int chunkZ);
    }

    /**
     * The largest circle around a chunk's middle without a missing chunk in it, or null if that
     * chunk itself is missing.
     *
     * @param maxChunks chunks further away than this on either axis count as missing
     * @param needed how far from the middle the village reaches. If the lens can't show that much
     *               at once, zooming out stops early enough to still pan there.
     */
    static TerrainArea around(int chunkX, int chunkZ, int maxChunks, double needed, ChunkTest available) {
        if (!available.test(chunkX, chunkZ)) return null;
        double radius = Double.MAX_VALUE;
        for (int dx = -maxChunks - 1; dx <= maxChunks + 1; dx++) {
            for (int dz = -maxChunks - 1; dz <= maxChunks + 1; dz++) {
                boolean inReach = Math.abs(dx) <= maxChunks && Math.abs(dz) <= maxChunks;
                if (inReach && available.test(chunkX + dx, chunkZ + dz)) continue;
                radius = Math.min(radius, Math.hypot(toNearSide(dx), toNearSide(dz)));
            }
        }
        // The lens is square: half as wide as this, its corners touch the circle.
        double widest = radius / Math.sqrt(2);
        if (needed > widest) {
            widest = Math.max(radius / 2, Math.sqrt(Math.max(0, radius * radius - needed * needed)));
        }
        return new TerrainArea(chunkX * 16 + 8, chunkZ * 16 + 8, radius, widest);
    }

    /** Blocks from the middle of a chunk to the near side of one this many chunks away. */
    private static int toNearSide(int chunks) {
        return chunks == 0 ? 0 : Math.abs(chunks) * 16 - 8;
    }
}
