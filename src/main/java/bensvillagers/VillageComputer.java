package bensvillagers;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.villager.Villager;

/**
 * Pure logic for computing {@link Village}s from POI + villager data.
 *
 * Runs identically on client and server so both sides agree on which POIs form
 * one village. Shared by {@link ClientMapData} (admin / legacy client path) and
 * {@link ServerMapGatherer} (server-authoritative path).
 *
 * <p>Village = connected component of POIs within {@link #LINK_RANGE} blocks
 * (mirrors the HTML village map connectivity analysis). Villagers are assigned
 * to a village if their bed or jobsite is within the village radius, else to
 * the nearest village center.
 *
 * <p>POI linking follows Minecraft specs: two POI link if within {@value #LINK_RANGE}
 * blocks AND the POI is "claimed" (claimed=1). Unclaimed POI (claimed=0) remain on
 * the map but do not form valid edges for village definition or radius computation.
 */
public final class VillageComputer {

    /** Two POIs link into the same village if within this many blocks. */
    public static final double LINK_RANGE = 48.0;

    private VillageComputer() {}

    /** One connected village/component of POIs, computed from link connectivity. */
    public record Village(
            int id,                // stable id derived from center
            double cx, double cz,  // center of member POIs
            double radius,         // max distance center->member (+ padding)
            List<MapPayload.PoiRecord> pois,
            List<MapPayload.VillagerRecord> villagers,
            int beds, int jobs, int bells
    ) {}

    /**
     * Compute villages from POI records + villager records.
     *
     * @param pois POI records from the payload
     * @param villagers villager records from the payload
     * @param claimedOnly if true, only POI with claimed=1 are included in village computation;
     * unclaimed POI remain on the map but do not form valid edges for village definition.
     * @return one {@link Village} per connected component, in a stable order.
     */
    public static List<Village> compute(
            List<MapPayload.PoiRecord> pois,
            List<MapPayload.VillagerRecord> villagers,
            boolean claimedOnly
    ) {
        // ---- Filter out unclaimed POI if requested ----
        List<MapPayload.PoiRecord> effectivePois = claimedOnly ? filterClaimedPois(pois) : pois;
        int m = effectivePois.size();
        if (m == 0) return List.of();

        // ---- Union-find over POIs within link range ----
        int[] parent = new int[m];
        for (int i = 0; i < m; i++) parent[i] = i;
        java.util.function.IntUnaryOperator find = i -> {
            int root = i;
            while (parent[root] != root) root = parent[root];
            while (parent[i] != root) {
                int nx = parent[i];
                parent[i] = root;
                i = nx;
            }
            return root;
        };
        java.util.function.BiConsumer<Integer, Integer> union = (a, b) -> {
            int ra = find.applyAsInt(a), rb = find.applyAsInt(b);
            if (ra != rb) parent[ra] = rb;
        };
        for (int i = 0; i < m; i++) {
            for (int j = i + 1; j < m; j++) {
                double d = Math.hypot(effectivePois.get(i).x() - effectivePois.get(j).x(),
                                      effectivePois.get(i).z() - effectivePois.get(j).z());
                if (d <= LINK_RANGE) union.accept(i, j);
            }
        }

        // ---- Group members by root ----
        Map<Integer, List<Integer>> membersByRoot = new HashMap<>();
        for (int i = 0; i < m; i++) membersByRoot.computeIfAbsent(find.applyAsInt(i), k -> new ArrayList<>()).add(i);

        List<Village> villages = new ArrayList<>();
        for (var rootEntry : membersByRoot.entrySet()) {
            List<Integer> idxs = rootEntry.getValue();
            double sx = 0, sz = 0;
            int beds = 0, jobs = 0, bells = 0;
            List<MapPayload.PoiRecord> memberPois = new ArrayList<>();
            for (int i : idxs) {
                MapPayload.PoiRecord p = effectivePois.get(i);
                sx += p.x(); sz += p.z();
                memberPois.add(p);
                if (p.type().startsWith("bed")) beds++;
                else if (p.type().startsWith("job")) jobs++;
                else if (p.type().startsWith("bell")) bells++;
            }
            double cx = sx / idxs.size();
            double cz = sz / idxs.size();
            double radius = 0;
            for (int i : idxs) {
                MapPayload.PoiRecord p = effectivePois.get(i);
                radius = Math.max(radius, Math.hypot(p.x() - cx, p.z() - cz));
            }
            radius = Math.max(radius + 8, 24); // padding + minimum radius
            // Deterministic id from center only (no per-payload sequence) so client and
            // server compute the SAME id for the same village -> names line up.
            int id = villageId(cx, cz);
            villages.add(new Village(id, cx, cz, radius, memberPois, new ArrayList<>(), beds, jobs, bells));
        }

        // ---- Deterministic order ----
        // HashMap iteration order is unstable across rebuilds; every consumer
        // (renames, matching, display) must see the same village sequence for
        // the same POI set. Sort by the stable center-derived id.
        villages.sort(Comparator.comparingInt(Village::id)
                .thenComparingDouble(Village::cx)
                .thenComparingDouble(Village::cz));

        // ---- Assign villagers to villages ----
        for (var v : villagers) {
            boolean assigned = false;
            for (var vil : villages) {
                boolean nearBed = v.bedX() != null
                        && Math.hypot(v.bedX() - vil.cx(), v.bedZ() - vil.cz()) <= vil.radius();
                boolean nearJob = v.jobX() != null
                        && Math.hypot(v.jobX() - vil.cx(), v.jobZ() - vil.cz()) <= vil.radius();
                if (nearBed || nearJob) {
                    vil.villagers().add(v);
                    assigned = true;
                    break;
                }
            }
            if (!assigned && !villages.isEmpty()) {
                Village nearest = null;
                double bestD = Double.MAX_VALUE;
                for (var vil : villages) {
                    double d = Math.hypot(v.x() - vil.cx(), v.z() - vil.cz());
                    if (d < bestD) { bestD = d; nearest = vil; }
                }
                if (nearest != null) nearest.villagers().add(v);
            }
        }
        return villages;
    }

    /** Filter out unclaimed POI, keeping only claimed ones (claimed=1). */
    private static List<MapPayload.PoiRecord> filterClaimedPois(List<MapPayload.PoiRecord> pois) {
        List<MapPayload.PoiRecord> result = new ArrayList<>();
        for (var p : pois) {
            if (p.claimed() == 1) {
                result.add(p);
            }
        }
        return result;
    }

    /** Stable village id from its center position (names persist across payloads). */
    private static int villageId(double cx, double cz) {
        int ix = (int) Math.round(cx / 16);
        int iz = (int) Math.round(cz / 16);
        return 31 * ix + iz;
    }
}