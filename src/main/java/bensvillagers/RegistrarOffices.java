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
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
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

/**
 * The registrar's office: a house some new plains villages are built with, where a registrar
 * starts out at the Town Map. One per village at most.
 */
public final class RegistrarOffices {
    /** Out of the 87 the plains houses weigh together, which gives about one village in three an office. */
    static final int WEIGHT = 2;
    static final String OFFICE = BensVillagersMod.MOD_ID + ":village/plains/registrar_office";
    static final String REGISTRAR = BensVillagersMod.MOD_ID + ":village/plains/registrar";
    /** The house the office is made from, which a second office in a village turns back into. */
    private static final String CARTOGRAPHER = "minecraft:village/plains/houses/plains_cartographer_1";
    private static final ResourceKey<StructureTemplatePool> PLAINS_HOUSES = ResourceKey.create(Registries.TEMPLATE_POOL,
            Identifier.withDefaultNamespace("village/plains/houses"));
    /** Marks the villager an office is built with. */
    static final String FOUNDER = BensVillagersMod.MOD_ID + ".founder";

    /** Set when a world loads; read while the world is generated, on other threads. */
    private static volatile StructurePoolElement cartographer;

    private RegistrarOffices() {}

    /** Adds the office to the plains houses of the world that is starting. */
    static void addTo(MinecraftServer server) {
        cartographer = null;
        Registry<StructureTemplatePool> pools = server.registryAccess().lookupOrThrow(Registries.TEMPLATE_POOL);
        StructureTemplatePool houses = pools.getValue(PLAINS_HOUSES);
        if (houses == null) return;
        List<StructurePoolElement> templates = ((StructureTemplatePoolAccess) houses).bensvillagers$templates();
        StructurePoolElement model = null;
        for (StructurePoolElement element : templates) {
            String at = location(element);
            if (OFFICE.equals(at)) return; // already added: the same pools again
            if (CARTOGRAPHER.equals(at)) model = element;
        }
        if (model == null) {
            Log.event("OFFICES: no cartographer's house in the plains houses; no offices");
            return;
        }
        // Built like the house it is made from, with the same weathering.
        StructurePoolElement office = StructurePoolElement.legacy(OFFICE, ((SinglePoolElementAccess) model).bensvillagers$processors())
                .apply(model.getProjection());
        for (int i = 0; i < WEIGHT; i++) templates.add(office);
        cartographer = model;
        Log.event("OFFICES: added to the plains houses, weight " + WEIGHT + " of " + templates.size());
    }

    /** Called with every structure's pieces as it is planned. Keeps the first office of a village. */
    public static void keepOne(List<StructurePiece> pieces) {
        StructurePoolElement house = cartographer;
        if (house == null) return;
        PoolElementStructurePiece kept = null;
        List<PoolElementStructurePiece> extra = new ArrayList<>();
        for (StructurePiece piece : pieces) {
            if (piece instanceof PoolElementStructurePiece p && OFFICE.equals(location(p.getElement()))) {
                if (kept == null) kept = p;
                else extra.add(p);
            }
        }
        if (extra.isEmpty()) return;
        for (PoolElementStructurePiece office : extra) {
            ((PoolElementStructurePieceAccess) office).bensvillagers$setElement(house);
            Log.event("OFFICES: a second office at " + office.getBoundingBox().getCenter().toShortString() + " is the cartographer's house");
            // Its registrar too; the house has no spot for anyone.
            pieces.removeIf(piece -> piece instanceof PoolElementStructurePiece p && REGISTRAR.equals(location(p.getElement()))
                    && office.getBoundingBox().isInside(p.getBoundingBox().getCenter()));
        }
    }

    static String location(StructurePoolElement element) {
        return element instanceof SinglePoolElement single ? single.getTemplateLocation().toString() : null;
    }

    /** Whether a villager was built with an office. */
    static boolean isFounder(net.minecraft.world.entity.Entity villager) {
        return villager.entityTags().contains(FOUNDER);
    }

    /**
     * For testing: plans the plains villages around a place, as the world would, and says how
     * many have an office and where. Builds nothing.
     */
    static String survey(ServerLevel level, int chunkX, int chunkZ, int regions) {
        List<int[]> offices = new ArrayList<>();
        int[] counts = plan(level, level.getSeed(), level.getChunkSource().randomState(), chunkX, chunkZ, regions, offices);
        StringBuilder out = new StringBuilder("plains villages " + counts[0] + ", with an office " + counts[1]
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
            RandomState state = RandomState.create(level.registryAccess().lookupOrThrow(Registries.NOISE), seed,
                    noise.generatorSettings().value());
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
        Holder<Structure> plains = structures.getOrThrow(ResourceKey.create(Registries.STRUCTURE, Identifier.withDefaultNamespace("village_plains")));
        StructureSet villages = level.registryAccess().lookupOrThrow(Registries.STRUCTURE_SET)
                .getValue(Identifier.withDefaultNamespace("villages"));
        if (!(villages.placement() instanceof RandomSpreadStructurePlacement spread)) return new int[3];
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        int[] counts = new int[3];
        for (int rx = -regions; rx <= regions; rx++) {
            for (int rz = -regions; rz <= regions; rz++) {
                ChunkPos chunk = spread.getPotentialStructureChunk(seed, chunkX + rx * spread.spacing(), chunkZ + rz * spread.spacing());
                StructureStart start = plains.value().generate(plains, level.dimension(), level.registryAccess(), generator,
                        generator.getBiomeSource(), random.createClimateSampler(SamplerContext.EMPTY_UNCACHED), random,
                        level.getServer().getStructureTemplateManager(), seed, chunk, 0, level, plains.value().biomes()::contains);
                if (!start.isValid()) continue;
                counts[0]++;
                int found = 0;
                for (StructurePiece piece : start.getPieces()) {
                    if (piece instanceof PoolElementStructurePiece p && OFFICE.equals(location(p.getElement()))) {
                        if (found++ == 0) {
                            BlockPos center = p.getBoundingBox().getCenter();
                            offices.add(new int[] {center.getX(), center.getY(), center.getZ()});
                        }
                    }
                }
                if (found > 0) counts[1]++;
                if (found > 1) counts[2]++;
            }
        }
        return counts;
    }
}
