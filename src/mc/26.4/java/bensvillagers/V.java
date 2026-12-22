package bensvillagers;

import java.util.Set;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;

/** What differs between the Minecraft versions this mod is built for, safe on a server: this is the 26.4 side. */
final class V {
    private V() {}

    static BlockBehaviour.Properties woodSound(BlockBehaviour.Properties p) { return p.sound(BlockSoundSets.WOOD); }
    static BlockBehaviour.Properties gravelSound(BlockBehaviour.Properties p) { return p.sound(BlockSoundSets.GRAVEL); }
    static BlockBehaviour.Properties amethystSound(BlockBehaviour.Properties p) { return p.sound(BlockSoundSets.AMETHYST_BLOCK); }

    /** A workplace: its point of interest, found at every state of the block. */
    static void workplace(Identifier id, Block block) {
        workplace(id, Set.copyOf(block.getStateDefinition().getPossibleStates()));
    }

    static void workplace(Identifier id, Set<BlockState> states) {
        Holder<PoiType> type = Registry.registerForHolder(BuiltInRegistries.POINT_OF_INTEREST_TYPE, id, new PoiType(states, 1, 1));
        bensvillagers.mixin.PoiTypesAccess.bensvillagers$registerBlockStates(type, states);
    }

    /** For testing: the world generation of another seed. */
    static RandomState randomState(ServerLevel level, NoiseBasedChunkGenerator noise, long seed) {
        return RandomState.createForGenerator(level.registryAccess().lookupOrThrow(Registries.NOISE), seed, noise, level);
    }

    /** For testing: plans a structure as the world would, or returns null if it can't go there. */
    static net.minecraft.world.level.levelgen.structure.StructureStart plan(ServerLevel level, Holder<net.minecraft.world.level.levelgen.structure.Structure> structure,
            net.minecraft.world.level.chunk.ChunkGenerator generator, RandomState random, long seed, net.minecraft.world.level.ChunkPos chunk) {
        var start = structure.value().generate(structure, level.dimension(), level.registryAccess(), generator,
                generator.getBiomeSource(), random.createClimateSampler(net.minecraft.world.level.levelgen.densityfunction.SamplerContext.EMPTY_UNCACHED), random,
                level.getServer().getStructureTemplateManager(), seed, chunk, level, structure.value().biomes()::contains);
        return start == null || start.getPieces().isEmpty() ? null : start;
    }
}
