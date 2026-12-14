package bensvillagers;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

/**
 * The map's village scope (extracted from MapScreen, Phase 3 decomposition):
 * the set of POIs belonging to the current (pinned/anchored) village, plus
 * region-membership evaluation. Pure logic over {@link MapPayload.PoiRecord}s
 * — no Minecraft runtime — so scope rules are unit-testable headlessly.
 *
 * <p>Rule recap: a region belongs to the scope village when a majority of its
 * member POIs are that village's POIs. {@link #EMPTY} (no settled village)
 * scopes nothing in.
 */
public final class VillageScope {

    /** Sentinel village id meaning "no village in scope" (identity not settled). */
    public static final int NO_VILLAGE = Integer.MIN_VALUE;

    public static final VillageScope EMPTY = new VillageScope(NO_VILLAGE, Set.of());

    private final int villageId;
    private final Set<String> poiKeys;

    private VillageScope(int villageId, Set<String> poiKeys) {
        this.villageId = villageId;
        this.poiKeys = poiKeys;
    }

    /** Scope for a village: its member POIs keyed by type+position. */
    public static VillageScope of(int villageId, Collection<MapPayload.PoiRecord> pois) {
        Set<String> keys = new HashSet<>();
        for (var p : pois) keys.add(VillageStore.poiKey(p.type(), p.x(), p.z()));
        return new VillageScope(villageId, keys);
    }

    public int villageId() { return villageId; }
    public boolean hasVillage() { return villageId != NO_VILLAGE; }
    public int poiCount() { return poiKeys.size(); }
    public Set<String> poiKeys() { return poiKeys; }

    public boolean containsPoi(MapPayload.PoiRecord poi) {
        return hasVillage() && poi != null
                && poiKeys.contains(VillageStore.poiKey(poi.type(), poi.x(), poi.z()));
    }

    /** Majority rule: strictly more than half of the region's POIs are in scope. */
    public boolean regionInScope(Collection<MapPayload.PoiRecord> members) {
        if (!hasVillage() || members == null || members.isEmpty()) return false;
        int inside = 0;
        for (var m : members) if (containsPoi(m)) inside++;
        return inside * 2 > members.size();
    }

}
