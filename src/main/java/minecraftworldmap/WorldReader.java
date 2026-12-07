package minecraftworldmap;

/**
 * Minimal read-only view of the world used by terrain rendering.
 * Decouples the render/color logic from {@link net.minecraft.client.multiplayer.ClientLevel}
 * AND from the {@code Block} registry — it works on plain block colors
 * (vanilla {@link net.minecraft.world.level.block.state.MapColor} ARGB ints)
 * so it can be exercised headlessly (to a PNG) without bootstrapping Minecraft.
 *
 * <p>The color model matches the vanilla in-game map: every block has a
 * {@code MapColor}, so every block turns into a color — no hand-maintained
 * block-name table, no special-casing of hay/houses/trees.
 */
public interface WorldReader {
    /**
     * Top non-air block Y at (x, z), matching Heightmap.Types.MOTION_BLOCKING.
     * Returns -1 if no block exists (void).
     */
    int getHeight(int x, int z);

    /**
     * Vanilla map color (0xAARRGGBB) of the top block at (x, y, z),
     * or null if air/unloaded.
     */
    Integer getBlockColor(int x, int y, int z);
}
