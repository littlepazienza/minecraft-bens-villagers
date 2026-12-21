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

/**
 * The registrar's office: a house some new plains villages are built with, where a registrar
 * starts out at the Town Map. One per village at most.
 */
public final class RegistrarOffices {
    /** Out of the 87 the plains houses weigh together, which gives about one village in three an office. */
    static final int WEIGHT = 2;
    private static final int PLAINS_TOTAL = 87;
    /** The villages that have offices, and the house each one's office is made like. */
    private static final java.util.Map<String, String> MODELS = java.util.Map.of(
            "plains", "plains_cartographer_1",
            "desert", "desert_cartographer_house_1",
            "savanna", "savanna_cartographer_1",
            "taiga", "taiga_cartographer_house_1",
            "snowy", "snowy_cartographer_house_1");
    static final String OFFICE = office("plains");
    static final String REGISTRAR = BensVillagersMod.MOD_ID + ":village/plains/registrar";
    /** Marks the villager an office is built with. */
    static final String FOUNDER = BensVillagersMod.MOD_ID + ".founder";

    static String office(String biome) {
        return BensVillagersMod.MOD_ID + ":village/" + biome + "/registrar_office";
    }

    /**
     * Each office, and the house it turns into if a village already has one: the same building with
     * a cartography table, and no registrar. Set when a world loads; read while it generates.
     */
    private static volatile java.util.Map<String, StructurePoolElement> houses = java.util.Map.of();

    private RegistrarOffices() {}

    /** Adds an office to the houses of each kind of village, for the world that is starting. */
    static void addTo(MinecraftServer server) {
        Registry<StructureTemplatePool> pools = server.registryAccess().lookupOrThrow(Registries.TEMPLATE_POOL);
        java.util.Map<String, StructurePoolElement> found = new java.util.HashMap<>();
        for (var entry : MODELS.entrySet()) {
            String biome = entry.getKey();
            StructureTemplatePool pool = pools.getValue(ResourceKey.create(Registries.TEMPLATE_POOL,
                    Identifier.withDefaultNamespace("village/" + biome + "/houses")));
            if (pool == null) continue;
            List<StructurePoolElement> templates = ((StructureTemplatePoolAccess) pool).bensvillagers$templates();
            String office = office(biome), model = "minecraft:village/" + biome + "/houses/" + entry.getValue();
            StructurePoolElement like = null;
            boolean added = false;
            for (StructurePoolElement element : templates) {
                String at = location(element);
                if (office.equals(at)) added = true; // already added: the same pools again
                if (model.equals(at)) like = element;
            }
            if (like == null) {
                Log.event("OFFICES: no cartographer's house in the " + biome + " houses; no offices there");
                continue;
            }
            // Built like the house it is made like, with the same weathering.
            var processors = ((SinglePoolElementAccess) like).bensvillagers$processors();
            found.put(office, StructurePoolElement.legacy(BensVillagersMod.MOD_ID + ":village/" + biome + "/registrar_house", processors)
                    .apply(like.getProjection()));
            if (added) continue;
            StructurePoolElement element = StructurePoolElement.legacy(office, processors).apply(like.getProjection());
            int weight = Math.max(1, Math.round((float) templates.size() * WEIGHT / PLAINS_TOTAL));
            for (int i = 0; i < weight; i++) templates.add(element);
            Log.event("OFFICES: added to the " + biome + " houses, weight " + weight + " of " + templates.size());
        }
        houses = java.util.Map.copyOf(found);
    }

    /** Called with every structure's pieces as it is planned. Keeps the first office of a village. */
    public static void keepOne(List<StructurePiece> pieces) {
        java.util.Map<String, StructurePoolElement> known = houses;
        if (known.isEmpty()) return;
        PoolElementStructurePiece kept = null;
        List<PoolElementStructurePiece> extra = new ArrayList<>();
        for (StructurePiece piece : pieces) {
            if (piece instanceof PoolElementStructurePiece p && location(p.getElement()) instanceof String at && known.containsKey(at)) {
                if (kept == null) kept = p;
                else extra.add(p);
            }
        }
        if (extra.isEmpty()) return;
        for (PoolElementStructurePiece office : extra) {
            String at = location(office.getElement());
            ((PoolElementStructurePieceAccess) office).bensvillagers$setElement(known.get(at));
            Log.event("OFFICES: a second office at " + office.getBoundingBox().getCenter().toShortString() + " is a house");
            // Its registrar too; the house has no spot for anyone.
            String registrar = at.replace("/registrar_office", "/registrar");
            pieces.removeIf(piece -> piece instanceof PoolElementStructurePiece p && registrar.equals(location(p.getElement()))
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
                for (String biome : MODELS.keySet()) {
                Holder<Structure> plains = structures.getOrThrow(ResourceKey.create(Registries.STRUCTURE, Identifier.withDefaultNamespace("village_" + biome)));
                StructureStart start = V.plan(level, plains, generator, random, seed, chunk);
                if (start == null) continue;
                counts[0]++;
                int found = 0;
                for (StructurePiece piece : start.getPieces()) {
                    if (piece instanceof PoolElementStructurePiece p && office(biome).equals(location(p.getElement()))) {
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
