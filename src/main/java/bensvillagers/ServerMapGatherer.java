package bensvillagers;

import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerData;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.entity.EntityTypeTest;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Gathers villager + claim data from the server world (JVM memory).
 *
 * NOTE: This uses the villager -> Brain -> memories path to get CLAIMED bed /
 * jobsite / bell positions. These are server-only in vanilla and are exactly
 * the data a client can't see, so the server builds and ships this snapshot.
 *
 * <p>Server-authoritative: also computes {@link Village}s (connected POI
 * components) and reads custom village/villager names from {@link VillageStore},
 * shipping them in {@link MapPayload} so every client agrees on groups and names.
 *
 * API names follow the official 26.3 mappings.
 */
public class ServerMapGatherer {

    private final ServerLevel world;
    private final VillageStore names;
    /** Biome default name per village id — village centers never move, so compute once. */
    private final Map<Integer, String> biomeNameCache;

    /** Max blocks from a POI to a region center to assign it to that region. */
    private static final double REGION_ASSIGN_RANGE = 64.0;

    public ServerMapGatherer(ServerLevel world, VillageStore names, Map<Integer, String> biomeNameCache) {
        this.world = world;
        this.names = names;
        this.biomeNameCache = biomeNameCache;
    }

    public MapPayload buildPayload() {
        List<MapPayload.PoiRecord> pois = new ArrayList<>();
        List<Villager> villagers = new ArrayList<>();
        world.getEntities(EntityTypeTest.forClass(Villager.class), e -> true, villagers);

        List<MapPayload.VillagerRecord> records = new ArrayList<>();
        for (Villager villager : villagers) {
            VillagerData vd = villager.getVillagerData();
            Brain<Villager> brain = villager.getBrain();

            Double bedX = null, bedY = null, bedZ = null;
            Double jobX = null, jobY = null, jobZ = null;
            Double bellX = null, bellY = null, bellZ = null;

            Optional<GlobalPos> home = brain.getMemory(MemoryModuleType.HOME);
            if (home.isPresent()) {
                BlockPos bp = home.get().pos();
                bedX = (double) bp.getX(); bedY = (double) bp.getY(); bedZ = (double) bp.getZ();
                pois.add(new MapPayload.PoiRecord("bed", bp.getX(), bp.getZ(), 1));
            }
            Optional<GlobalPos> job = brain.getMemory(MemoryModuleType.JOB_SITE);
            if (job.isPresent()) {
                BlockPos jp = job.get().pos();
                jobX = (double) jp.getX(); jobY = (double) jp.getY(); jobZ = (double) jp.getZ();
                pois.add(new MapPayload.PoiRecord("jobsite", jp.getX(), jp.getZ(), 1));
            }
            Optional<GlobalPos> meeting = brain.getMemory(MemoryModuleType.MEETING_POINT);
            if (meeting.isPresent()) {
                BlockPos mp = meeting.get().pos();
                bellX = (double) mp.getX(); bellY = (double) mp.getY(); bellZ = (double) mp.getZ();
                pois.add(new MapPayload.PoiRecord("bell", mp.getX(), mp.getZ(), 1));
            }

            double commuteDist = 0.0;
            if (bedX != null && jobX != null) {
                commuteDist = round2(Math.sqrt((bedX - jobX) * (bedX - jobX) + (bedZ - jobZ) * (bedZ - jobZ)));
            } else if (bedX != null) {
                commuteDist = round2(Math.sqrt((bedX - villager.getX()) * (bedX - villager.getX()) + (bedZ - villager.getZ()) * (bedZ - villager.getZ())));
            } else if (jobX != null) {
                commuteDist = round2(Math.sqrt((jobX - villager.getX()) * (jobX - villager.getX()) + (jobZ - villager.getZ()) * (jobZ - villager.getZ())));
            }

            records.add(new MapPayload.VillagerRecord(
                    villager.getUUID(),
                    vd.profession().value().name().getString(),
                    vd.level(),
                    villager.getX(), villager.getY(), villager.getZ(),
                    bedX, bedY, bedZ,
                    jobX, jobY, jobZ,
                    bellX, bellY, bellZ,
                    commuteDist
            ));
        }

        // ---- Dedup bed/jobsite/bell POIs by position ----
        // Villager brain memories are volatile AI state (villagers claim/release beds
        // and jobsites as they work, sleep, and pathfind), so re-querying them every
        // sync emits a flickering set of POIs and bed/job/bell counts jump around.
        // Multiple villagers claiming the same block must count as ONE claimed block,
        // so counts stay stable unless a villager permanently changes beds or a block
        // is broken/placed.
        Map<String, MapPayload.PoiRecord> dedupedPois = new LinkedHashMap<>();
        for (var p : pois) {
            dedupedPois.putIfAbsent(p.type() + ":" + p.x() + "," + p.z(), p);
        }
        pois = new ArrayList<>(dedupedPois.values());

        // ---- Server-maintained regions (groups) ----
        // Regions are durable, UUID-keyed groupings maintained by the server.
        // Each POI is assigned to the nearest region center within range; POIs
        // farther than REGION_ASSIGN_RANGE from every region spawn a new region
        // with a fresh UUID. Regions are never auto-removed or auto-moved — only
        // edited by a user (rename / recenter / resize) — so group identity is
        // stable across POI churn and server restarts.
        List<RegionRecord> regions = new ArrayList<>(names.allRegions());
        int nextAreaNum = regions.size() + 1;
        for (var p : pois) {
            RegionRecord nearest = null;
            double bestD = Double.MAX_VALUE;
            for (var reg : regions) {
                double d = Math.hypot(p.x() - reg.centerX(), p.z() - reg.centerZ());
                if (d <= REGION_ASSIGN_RANGE && d < bestD) {
                    bestD = d;
                    nearest = reg;
                }
            }
            if (nearest == null) {
                UUID id = UUID.randomUUID();
                RegionRecord reg = new RegionRecord(
                        id, RegionRecord.defaultName(nextAreaNum++), p.x(), p.z(),
                        RegionRecord.DEFAULT_RADIUS);
                names.setRegion(reg); // persists to worldmap_names.properties
                regions.add(reg);
                Log.event("REGION created id=" + id + " name='" + reg.name()
                        + "' center=" + Math.round(p.x()) + "," + Math.round(p.z())
                        + " radius=" + reg.radius());
            }
        }

        // ---- Server-computed villages + names ----
        List<VillageComputer.Village> vills = VillageComputer.compute(pois, records);
        Map<Integer, String> villageNames = new HashMap<>();
        Map<UUID, String> villagerNames = new HashMap<>();
        Map<UUID, Integer> villagerVillage = new HashMap<>();
        List<MapPayload.VillageRecord> villageRecords = new ArrayList<>();
        for (var v : vills) {
            String custom = names.villageName(v.id());
            // Biome default name is computed once per village id (the cache lives on
            // the server) instead of re-reading world biomes every sync.
            String defaultName = biomeNameCache.computeIfAbsent(v.id(), k -> biomeDefaultName(v.cx(), v.cz()));
            villageNames.put(v.id(), custom == null ? defaultName : custom);
            villageRecords.add(new MapPayload.VillageRecord(
                    v.id(), v.cx(), v.cz(), v.radius(), v.beds(), v.jobs(), v.bells(),
                    v.pois().size(), v.villagers().size(), defaultName));
            for (var vil : v.villagers()) {
                String vn = names.villagerName(vil.uuid());
                villagerNames.put(vil.uuid(), vn == null ? vil.profession() + " (L" + vil.level() + ")" : vn);
                villagerVillage.put(vil.uuid(), v.id());
            }
        }

        Map<UUID, RegionRecord> regionRecords = new HashMap<>();
        for (var reg : regions) {
            regionRecords.put(reg.id(), reg);
        }

        // ---- Server-owned village resources (durable, UUID-keyed named villages) ----
        // Every computed village gets a stable VillageRecord at its center if none exists
        // nearby. The record is just named geography — villagers/POIs are never locked
        // into it — but it gives each village a persistent UUID and a name that survives
        // POI churn, connectivity merges/splits and server restarts.
        List<VillageRecord> storedVillages = new ArrayList<>(names.allVillages());
        int nextVillageNum = storedVillages.size() + 1;
        for (var vil : vills) {
            VillageRecord nearest = null;
            double bestD = Double.MAX_VALUE;
            for (var rec : storedVillages) {
                double d = Math.hypot(vil.cx() - rec.centerX(), vil.cz() - rec.centerZ());
                if (d <= REGION_ASSIGN_RANGE && d < bestD) { bestD = d; nearest = rec; }
            }
            if (nearest == null) {
                UUID id = UUID.randomUUID();
                VillageRecord rec = new VillageRecord(
                        id, VillageRecord.defaultName(nextVillageNum++),
                        vil.cx(), vil.cz(), VillageRecord.DEFAULT_RADIUS);
                names.setVillage(rec); // persists to worldmap_names.properties
                storedVillages.add(rec);
                Log.event("VILLAGE created id=" + id + " name='" + rec.name()
                        + "' center=" + Math.round(vil.cx()) + "," + Math.round(vil.cz())
                        + " radius=" + rec.radius());
            }
        }
        Map<UUID, VillageRecord> villageResources = new HashMap<>();
        for (var rec : storedVillages) villageResources.put(rec.id(), rec);

        return new MapPayload(records, pois, villageRecords, villageNames, villagerNames, villagerVillage,
                Map.of(), regionRecords, villageResources);
    }

    /**
     * Friendly default village name derived from the biome at the village center,
     * e.g. "Savanna Village". Falls back to "Village" when the biome is unknown.
     */
    private String biomeDefaultName(double cx, double cz) {
        int bx = (int) Math.floor(cx), bz = (int) Math.floor(cz);
        // Try sea level first, then the surface height, so we read the actual
        // surface biome even if the village sits on a hill or in a valley.
        int[] ys = { world.getSeaLevel(), world.getHeight(Heightmap.Types.WORLD_SURFACE, bx, bz) };
        String full = "";
        for (int y : ys) {
            try {
                BlockPos pos = new BlockPos(bx, y, bz);
                var opt = world.getBiome(pos).unwrapKey();
                if (opt.isPresent()) {
                    full = String.valueOf(opt.get()).toLowerCase();
                    break;
                }
            } catch (Throwable ignored) {}
        }
        String biome = biomeFrom(full);
        Log.d("[WorldMap][biome] village @ " + bx + "," + bz + " raw='" + full + "' -> " + biome);
        return biome.equals("Village") ? "Village" : biome + " Village";
    }

    private String biomeFrom(String full) {
        // Order matters: more specific/variant matches first.
        if (full.contains("snowy") || full.contains("ice") || full.contains("frozen")) return "Snowy";
        if (full.contains("savanna")) return "Savanna";
        if (full.contains("desert")) return "Desert";
        if (full.contains("jungle")) return "Jungle";
        if (full.contains("cherry")) return "Cherry";
        if (full.contains("forest") || full.contains("taiga")) return "Forest";
        if (full.contains("swamp") || full.contains("mangrove")) return "Swamp";
        if (full.contains("beach") || full.contains("shore") || full.contains("ocean")) return "Coastal";
        if (full.contains("peaks") || full.contains("hills") || full.contains("stony")) return "Highland";
        if (full.contains("mushroom")) return "Mushroom";
        if (full.contains("nether") || full.contains("crimson") || full.contains("warped")
                || full.contains("basalt") || full.contains("soul")) return "Nether";
        if (full.contains("the_end") || full.contains("end_") || full.contains("small_end")) return "End";
        if (full.contains("plains") || full.contains("meadow")) return "Plains";
        return "Village";
    }

    private static double round2(double d) {
        return Math.round(d * 10.0) / 10.0;
    }
}