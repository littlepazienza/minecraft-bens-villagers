package bensvillagers;

import java.util.ArrayList;
import java.util.List;
import bensvillagers.mixin.PoolElementStructurePieceAccess;
import bensvillagers.mixin.SinglePoolElementAccess;
import bensvillagers.mixin.StructureTemplatePoolAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructurePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;

/** For testing: plans villages as the world would and reports where offices land. Builds nothing. */
final class OfficeSurvey {
    private OfficeSurvey() {}

    /**
     * For testing: plans the plains villages around a place, as the world would, and says how
     * many have an office and where. Builds nothing.
     */
    static String survey(ServerLevel level, int chunkX, int chunkZ, int regions) {
        List<int[]> offices = new ArrayList<>();
        int[] counts = plan(level, level.getSeed(), level.getChunkSource().randomState(), chunkX, chunkZ, regions, offices);
        StringBuilder out = new StringBuilder("villages " + counts[0] + ", with an office " + counts[1]
                + ", with two " + counts[2] + ";");
        for (int[] o : offices) out.append(' ').append(o[0]).append(", ").append(o[1]).append(", ").append(o[2]);
        return out.toString();
    }

    /** For testing: tries seeds until some have an office near the middle of the world. */
    static String seeds(ServerLevel level, int tries, int within) {
        if (!(level.getChunkSource().getGenerator() instanceof NoiseBasedChunkGenerator noise)) return "not a normal world";
        RandomSource pick = RandomSource.create();
        StringBuilder out = new StringBuilder();
        int found = 0;
        for (int i = 0; i < tries && found < 5; i++) {
            long seed = pick.nextLong();
            RandomState state = V.randomState(level, noise, seed);
            List<int[]> offices = new ArrayList<>();
            plan(level, seed, state, 0, 0, 1 + within / (16 * 32), offices);
            int[] best = null;
            for (int[] o : offices) if (best == null || Math.hypot(o[0], o[2]) < Math.hypot(best[0], best[2])) best = o;
            if (best != null && Math.hypot(best[0], best[2]) <= within) {
                found++;
                out.append(" seed ").append(seed).append(" office at ").append(best[0]).append(' ').append(best[1]).append(' ').append(best[2]).append(';');
            }
        }
        return found + " seeds:" + out;
    }

    /** Plans villages in the regions around a chunk. Returns villages, those with an office, those with two. */
    private static int[] plan(ServerLevel level, long seed, RandomState random, int chunkX, int chunkZ, int regions, List<int[]> offices) {
        Registry<Structure> structures = level.registryAccess().lookupOrThrow(Registries.STRUCTURE);
        StructureSet villages = level.registryAccess().lookupOrThrow(Registries.STRUCTURE_SET)
                .getValue(Identifier.withDefaultNamespace("villages"));
        if (!(villages.placement() instanceof RandomSpreadStructurePlacement spread)) return new int[3];
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        int[] counts = new int[3];
        for (int rx = -regions; rx <= regions; rx++) {
            for (int rz = -regions; rz <= regions; rz++) {
                ChunkPos chunk = spread.getPotentialStructureChunk(seed, chunkX + rx * spread.spacing(), chunkZ + rz * spread.spacing());
                for (String biome : RegistrarOffices.MODELS.keySet()) {
                Holder<Structure> plains = structures.getOrThrow(ResourceKey.create(Registries.STRUCTURE, Identifier.withDefaultNamespace("village_" + biome)));
                StructureStart start = V.plan(level, plains, generator, random, seed, chunk);
                if (start == null) continue;
                counts[0]++;
                int found = 0;
                for (StructurePiece piece : start.getPieces()) {
                    if (piece instanceof PoolElementStructurePiece p && RegistrarOffices.office(biome).equals(RegistrarOffices.location(p.getElement()))) {
                        if (found++ == 0) {
                            BlockPos center = p.getBoundingBox().getCenter();
                            offices.add(new int[] {center.getX(), center.getY(), center.getZ(), biome.hashCode()});
                            Log.event("[dev] OFFICE " + biome + " at " + center.toShortString());
                        }
                    }
                }
                if (found > 0) counts[1]++;
                if (found > 1) counts[2]++;
                }
            }
        }
        return counts;
    }
}
