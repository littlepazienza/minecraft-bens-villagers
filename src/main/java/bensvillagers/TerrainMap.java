package bensvillagers;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;

import com.mojang.blaze3d.platform.NativeImage;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/**
 * Bird's-eye terrain around a village in vanilla map colors, one texture pixel per block.
 * Chunks are read once each, nearest first and a few milliseconds per frame. After that,
 * panning and zooming only move the texture, so drawing costs one quad.
 */
final class TerrainMap implements AutoCloseable {
    private static final Identifier TEXTURE =
            Identifier.fromNamespaceAndPath(BensVillagersMod.MOD_ID, "town_map_terrain");
    /** Chunks read in each direction from the center. */
    private static final int REACH = 16;
    private static final int SIZE = REACH * 2 * 16;
    private static final long FRAME_BUDGET_NANOS = 5_000_000;
    private static final int BLACK = 0xFF000000;

    private record Chunk(int x, int z) {}

    private final int centerChunkX, centerChunkZ;
    private final boolean[] read = new boolean[REACH * 2 * REACH * 2];
    private final List<Chunk> unread = new ArrayList<>();
    private final DynamicTexture texture;
    private TerrainArea area;

    TerrainMap(double centerX, double centerZ) {
        centerChunkX = Math.floorDiv((int) Math.floor(centerX), 16);
        centerChunkZ = Math.floorDiv((int) Math.floor(centerZ), 16);
        for (int x = centerChunkX - REACH; x < centerChunkX + REACH; x++) {
            for (int z = centerChunkZ - REACH; z < centerChunkZ + REACH; z++) unread.add(new Chunk(x, z));
        }
        unread.sort(Comparator.comparingDouble(c -> Math.hypot(c.x() - centerChunkX, c.z() - centerChunkZ)));
        texture = new DynamicTexture(() -> "Town Map terrain", new NativeImage(SIZE, SIZE, true));
        Minecraft.getInstance().getTextureManager().register(TEXTURE, texture);
    }

    /** Reads newly available chunks. Returns true when the viewable area changed. */
    boolean update(ClientLevel level) {
        WorldReader world = new ClientLevelWorldReader(level);
        long deadline = System.nanoTime() + FRAME_BUDGET_NANOS;
        boolean changed = false, ranOut = false;
        for (Iterator<Chunk> it = unread.iterator(); it.hasNext() && !ranOut; ) {
            Chunk chunk = it.next();
            if (level.getChunkSource().getChunkNow(chunk.x(), chunk.z()) == null) continue;
            readChunk(world, chunk);
            it.remove();
            changed = true;
            ranOut = System.nanoTime() > deadline;
        }
        if (!changed) return false;
        texture.upload();
        // Finish everything loaded so far first, so the view doesn't visibly widen meanwhile.
        if (ranOut && !unread.isEmpty()) return false;
        TerrainArea next = TerrainArea.around(centerChunkX, centerChunkZ, REACH, this::isRead);
        if (next == null || next.equals(area)) return false;
        area = next;
        Log.event("[map] terrain ready: " + area.width() + "x" + area.height() + " blocks");
        return true;
    }

    private int index(int chunkX, int chunkZ) {
        return (chunkX - centerChunkX + REACH) * REACH * 2 + chunkZ - centerChunkZ + REACH;
    }

    private boolean isRead(int chunkX, int chunkZ) {
        return read[index(chunkX, chunkZ)];
    }

    private int originX() {
        return (centerChunkX - REACH) * 16;
    }

    private int originZ() {
        return (centerChunkZ - REACH) * 16;
    }

    private void readChunk(WorldReader world, Chunk chunk) {
        NativeImage image = texture.getPixels();
        for (int x = chunk.x() * 16; x < chunk.x() * 16 + 16; x++) {
            for (int z = chunk.z() * 16; z < chunk.z() * 16 + 16; z++) {
                Integer color = readTopBlockColor(world, x, z);
                image.setPixel(x - originX(), z - originZ(), color == null ? BLACK : color | BLACK);
            }
        }
        read[index(chunk.x(), chunk.z())] = true;
    }

    /** Blocks that can be shown without gaps, or null until the village's surroundings are read. */
    TerrainArea area() {
        return area;
    }

    void draw(GuiGraphicsExtractor ctx, MapView view) {
        double half = view.halfSpan();
        float u0 = (float) ((view.centerX - half - originX()) / SIZE);
        float u1 = (float) ((view.centerX + half - originX()) / SIZE);
        float v0 = (float) ((view.centerZ - half - originZ()) / SIZE);
        float v1 = (float) ((view.centerZ + half - originZ()) / SIZE);
        ctx.blit(TEXTURE, view.left, view.top, view.left + view.size, view.top + view.size, u0, u1, v0, v1);
    }

    @Override
    public void close() {
        Minecraft.getInstance().getTextureManager().release(TEXTURE); // also frees the texture
    }

    /** Top block vanilla map color at (wx, wz) via bird's-eye heightmap lookup; null if air/void. */
    static Integer readTopBlockColor(WorldReader world, int wx, int wz) {
        try {
            // Level.getHeight(MOTION_BLOCKING) lands at/above the first air block; its exact
            // offset varies by MC version. Rather than guess the offset, scan DOWN a few
            // blocks from it and return the first non-air block — that is the true surface.
            int topY = world.getHeight(wx, wz);
            if (topY < 0) return null;
            for (int y = topY; y >= topY - 4 && y >= -64; y--) {
                Integer color = world.getBlockColor(wx, y, wz);
                if (color != null) return color;
            }
            return null;
        } catch (Throwable t) {
            Log.d("[map] error reading " + wx + "," + wz + ": " + t);
            return null;
        }
    }
}
