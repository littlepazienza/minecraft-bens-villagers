package minecraftworldmap;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Adapts Fabric/MC's {@link ClientLevel} to {@link WorldReader} for production
 * terrain rendering. Uses the heightmap (O(1)) instead of scanning levels,
 * and vanilla {@link net.minecraft.world.level.block.state.MapColor} so every
 * block turns into a color — no hand-maintained block table.
 */
public class ClientLevelWorldReader implements WorldReader {
    private final ClientLevel level;
    private int readsLogged = 0;

    public ClientLevelWorldReader(ClientLevel level) {
        this.level = level;
    }

    @Override
    public int getHeight(int x, int z) {
        return level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, x, z);
    }

    @Override
    public Integer getBlockColor(int x, int y, int z) {
        BlockPos pos = new BlockPos(x, y, z);
        BlockState state = level.getBlockState(pos);
        if (state.isAir()) return null;
        // Vanilla map color: BlockState.getMapColor(LevelReader, BlockPos) — same API the
        // in-game filled map uses. Takes the actual state+level+position so grass reads
        // as MapColor.GRASS (green), not the BlockBehaviour default (dirt brown).
        int color = state.getMapColor(level, pos).col;
        // Log a sample of reads so real test runs produce evidence of what colors
        // the terrain path is actually seeing (helps diagnose "all brown" reports).
        if (++readsLogged % 50 == 0) {
            String regName = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
            System.out.println("[WorldMap][color] read(" + x + "," + y + "," + z + ") = "
                    + state.getBlock().getClass().getSimpleName() + "/" + regName
                    + " -> mapColor=0x" + Integer.toHexString(color));
        }
        return color;
    }
}
