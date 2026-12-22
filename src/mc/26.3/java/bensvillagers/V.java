package bensvillagers;

import net.fabricmc.fabric.api.object.builder.v1.world.poi.PoiHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.core.registries.Registries;

/** What differs between the Minecraft versions this mod is built for, safe on a server: this is the 26.3 side. */
final class V {
    private V() {}

    static BlockBehaviour.Properties woodSound(BlockBehaviour.Properties p) { return p.sound(SoundType.WOOD); }
    static BlockBehaviour.Properties gravelSound(BlockBehaviour.Properties p) { return p.sound(SoundType.GRAVEL); }
    static BlockBehaviour.Properties amethystSound(BlockBehaviour.Properties p) { return p.sound(SoundType.AMETHYST); }

    static void workplace(Identifier id, Block block) {
        PoiHelper.register(id, 1, 1, block);
    }

    static void workplace(Identifier id, java.util.Set<net.minecraft.world.level.block.state.BlockState> states) {
        PoiHelper.register(id, 1, 1, states);
    }

    /** For testing: the world generation of another seed. */
    static RandomState randomState(ServerLevel level, NoiseBasedChunkGenerator noise, long seed) {
        return RandomState.create(level.registryAccess().lookupOrThrow(Registries.NOISE), seed, noise.generatorSettings().value());
    }

    /** For testing: plans a structure as the world would, or returns null if it can't go there. */
    static net.minecraft.world.level.levelgen.structure.StructureStart plan(ServerLevel level, net.minecraft.core.Holder<net.minecraft.world.level.levelgen.structure.Structure> structure,
            net.minecraft.world.level.chunk.ChunkGenerator generator, RandomState random, long seed, net.minecraft.world.level.ChunkPos chunk) {
        var start = structure.value().generate(structure, level.dimension(), level.registryAccess(), generator,
                generator.getBiomeSource(), random.createClimateSampler(net.minecraft.world.level.levelgen.densityfunction.SamplerContext.EMPTY_UNCACHED), random,
                level.getServer().getStructureTemplateManager(), seed, chunk, 0, level, structure.value().biomes()::contains);
        return start.isValid() ? start : null;
    }
}
