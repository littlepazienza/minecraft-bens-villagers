package bensvillagers;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import net.minecraft.client.Minecraft;

/** What the Town Map screens may show: the current village and the areas and villagers in it. */
final class VillageQueries {
    /** An area and the points of interest inside it. */
    record Area(RegionRecord region, List<MapPayload.PoiRecord> members) {}

    /** Those without a bed first, then by name: the server's own order shifts as villagers move. */
    static final Comparator<TownMapPanel.Entry> VILLAGER_ORDER =
            Comparator.comparing(TownMapPanel.Entry::homeless).reversed()
                    .thenComparing(TownMapPanel.Entry::name, String.CASE_INSENSITIVE_ORDER)
                    .thenComparing(TownMapPanel.Entry::id);

    private VillageQueries() {}

    static ClientMapData.Village currentVillage(ClientMapData data) {
        if (data.villages.isEmpty()) return null;
        // REQUIREMENT: never resolve (or display) a possibly-wrong village.
        // Until the computed village set is SETTLED (stable across syncs),
        // there is NO current village — the UI shows Loading instead.
        if (!data.isVillageIdentitySettled()) return null;
        // Anchor point: the clicked block if set, else the player (legacy opens).
        double ax, az;
        if (data.hasOpenAnchor) {
            ax = data.openAnchorX; az = data.openAnchorZ;
        } else {
            Minecraft client = Minecraft.getInstance();
            ax = client.player != null ? client.player.getX() : 0;
            az = client.player != null ? client.player.getZ() : 0;
        }
        ClientMapData.Village v = data.resolveCurrentVillage(
                data.villages, data.pinnedVillageUuid, data.pinnedRegionUuid, ax, az);
        if (v != null) {
            var rec = data.storedRecordFor(v);
            java.util.UUID recId = rec != null ? rec.id() : null;
            if (!data.anchorLatched) {
                // FIRST resolution this session: latch the pin permanently.
                // While chunks stream in, the anchor's nearest stored record
                // changes 2–3 times (09:54:49 Savanna → Village 2 → torta
                // ville); re-pinning on drift is the reported flip. The latch
                // was the missing invariant in both previous fixes.
                data.pinnedVillageUuid = recId;
                data.pinnedRegionUuid = null;
                data.anchorLatched = true;
                Log.event("[WorldMap][village] PINNED (latched) current village uuid=" + recId
                        + " name='" + data.villageName(v) + "' anchor=" + Math.round(ax)
                        + "," + Math.round(az));
            } else if (data.pinnedVillageUuid != null && recId != null
                    && !recId.equals(data.pinnedVillageUuid)) {
                // Latched pin's village vanished (split/merge): resolveCurrentVillage
                // already fell back via the anchor; re-latch to the fallback.
                data.pinnedVillageUuid = recId;
                Log.event("[WorldMap][village] PINNED village vanished; re-latched uuid=" + recId
                        + " name='" + data.villageName(v) + "'");
            }
        }
        return v;
    }

    /** The areas belonging to a village: most of their points of interest are the village's. */
    static List<Area> areas(ClientMapData data, VillageScope scope) {
        List<RegionRecord> sorted = new ArrayList<>(data.regionRecords.values());
        sorted.sort(Comparator.comparing((RegionRecord r) -> r.name() == null ? "" : r.name())
                .thenComparingDouble(RegionRecord::centerX)
                .thenComparingDouble(RegionRecord::centerZ));
        List<Area> out = new ArrayList<>();
        for (RegionRecord region : sorted) {
            List<MapPayload.PoiRecord> members =
                    membersOf(data, region.centerX(), region.centerZ(), region.radius());
            if (scope.regionInScope(members)) out.add(new Area(region, members));
        }
        return out;
    }

    static List<MapPayload.PoiRecord> membersOf(ClientMapData data, double x, double z, double radius) {
        List<MapPayload.PoiRecord> members = new ArrayList<>();
        for (var p : data.uniquePois) {
            if (Math.hypot(p.x() - x, p.z() - z) <= radius) members.add(p);
        }
        return members;
    }

    /** Whether an area placed or moved here would belong to this village, and so show up in its list. */
    static boolean canPlaceArea(ClientMapData data, ClientMapData.Village village, VillageScope scope,
                                double x, double z, double radius) {
        return Math.hypot(x - village.cx(), z - village.cz()) <= village.radius()
                && scope.regionInScope(membersOf(data, x, z, radius));
    }

    /** "Area 5": the first number no known area uses yet. */
    static String nextAreaName(ClientMapData data) {
        List<String> taken = new ArrayList<>();
        data.regionRecords.forEach((id, region) -> {
            taken.add(region.name());
            taken.add(data.regionName(id, region.name()));
        });
        int n = 1;
        while (taken.contains(RegionRecord.defaultName(n))) n++;
        return RegionRecord.defaultName(n);
    }

    static String areaName(ClientMapData data, RegionRecord region) {
        String name = data.regionName(region.id(), region.name());
        return name == null || name.isEmpty() ? "Area" : name;
    }

    /** The side panel's entries whose names match the search, in display order. */
    static List<TownMapPanel.Entry> listEntries(ClientMapData data, boolean villagers, String filter) {
        ClientMapData.Village village = currentVillage(data);
        if (village == null) return List.of();
        List<TownMapPanel.Entry> out = new ArrayList<>();
        if (villagers) {
            for (var v : village.villagers()) {
                String name = data.villagerName(v);
                if (matchesSearch(name, filter) || matchesSearch(v.profession(), filter)) {
                    out.add(new TownMapPanel.Entry(v.uuid(), TownMapPanel.Kind.VILLAGER, name, v.bedX() == null));
                }
            }
            out.sort(VILLAGER_ORDER);
        } else {
            if (filter.isEmpty()) out.add(TownMapPanel.NEW_AREA);
            for (Area area : areas(data, VillageScope.of(village.id(), village.pois()))) {
                String name = areaName(data, area.region());
                if (matchesSearch(name, filter)) {
                    out.add(new TownMapPanel.Entry(area.region().id(), TownMapPanel.Kind.AREA, name));
                }
            }
        }
        return out;
    }

    /** A list entry's current name, or null if its area no longer exists. */
    static String entryName(ClientMapData data, TownMapPanel.Entry entry) {
        if (entry.kind() == TownMapPanel.Kind.AREA) {
            RegionRecord region = data.regionRecords.get(entry.id());
            return region == null ? null : areaName(data, region);
        }
        MapPayload.VillagerRecord villager = villager(data, entry.id());
        if (villager != null) return data.villagerName(villager);
        // Villagers in unloaded chunks drop out of the data but keep their names.
        String custom = data.villagerNames.get(entry.id());
        return custom == null || custom.isEmpty() ? entry.name() : custom;
    }

    static MapPayload.VillagerRecord villager(ClientMapData data, UUID id) {
        for (var v : data.villagers) if (v.uuid().equals(id)) return v;
        return null;
    }

    static boolean matchesSearch(String text, String filter) {
        if (filter == null || filter.isEmpty()) return true;
        return text != null && text.toLowerCase(java.util.Locale.ROOT)
                .contains(filter.toLowerCase(java.util.Locale.ROOT));
    }
}
