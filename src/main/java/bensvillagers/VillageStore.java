package bensvillagers;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Server-side persistence of village / villager / region names and region
 * definitions.
 *
 * <p>Stored per-world in {@code worldmap_names.properties} next to the world save
 * as the single source of truth for named map entities:
 * <pre>
 *   village.<id>=...
 *   villager.<uuid>=...
 *   region.<uuid>.name=...
 *   region.<uuid>.cx=...
 *   region.<uuid>.cz=...
 *   region.<uuid>.radius=...
 * </pre>
 * The file is plain text and hand-editable: rename, move (cx/cz), or resize
 * (radius) a region by editing its lines, then restart (or reload) the server.
 *
 * <p>This is the ONLY class that writes {@code worldmap_names.properties}, so
 * village, villager, and region data can never clobber each other.
 *
 * <p>Null-safe when the path can't be created (e.g. unit tests).
 */
public class VillageStore {
    private final Path path;
    private final Map<Integer, String> villageNames = new HashMap<>();
    /** Legacy computed-village custom names, keyed by derived int id (back-compat). */
    private final Map<UUID, VillageRecord> villages = new HashMap<>();
    private final Map<UUID, String> villagerNames = new HashMap<>();
    /** Region id -> region definition (center + radius + name). */
    private final Map<UUID, RegionRecord> regions = new HashMap<>();
    private boolean loaded = false;

    public VillageStore(Path path) {
        this.path = path;
        Log.event("VillageStore initialized -> path=" + path);
    }

    /* ---------- village names ---------- */

    public String villageName(int id) {
        load();
        return villageNames.getOrDefault(id, null);
    }

    public boolean setVillageName(int id, String name) {
        load();
        if (name == null || name.isEmpty()) villageNames.remove(id);
        else villageNames.put(id, name);
        return save();
    }

    /* ---------- persisted village resources (UUID-keyed, not locked to POIs) ---------- */

    public VillageRecord village(UUID id) {
        load();
        return villages.get(id);
    }

    public List<VillageRecord> allVillages() {
        load();
        return new ArrayList<>(villages.values());
    }

    public int villageCount() {
        load();
        return villages.size();
    }

    /** Create or update a village resource. Returns true if persisted. */
    public boolean setVillage(VillageRecord village) {
        load();
        villages.put(village.id(), village);
        return save();
    }

    /** Remove a village resource. Returns true if persisted. */
    public boolean removeVillage(UUID id) {
        load();
        boolean had = villages.remove(id) != null;
        return had && save();
    }

    /* ---------- villager names ---------- */

    public String villagerName(UUID uuid) {
        load();
        return villagerNames.getOrDefault(uuid, null);
    }

    public boolean setVillagerName(UUID uuid, String name) {
        load();
        if (name == null || name.isEmpty()) villagerNames.remove(uuid);
        else villagerNames.put(uuid, name);
        return save();
    }

    /* ---------- region definitions ---------- */

    public RegionRecord region(UUID id) {
        load();
        return regions.get(id);
    }

    public List<RegionRecord> allRegions() {
        load();
        return new ArrayList<>(regions.values());
    }

    public int regionCount() {
        load();
        return regions.size();
    }

    /** Create or update a region. Returns true if persisted. */
    public boolean setRegion(RegionRecord region) {
        load();
        regions.put(region.id(), region);
        return save();
    }

    /** Remove a region. Returns true if persisted. */
    public boolean removeRegion(UUID id) {
        load();
        boolean had = regions.remove(id) != null;
        return had && save();
    }

    /* ---------- persistence (single file owner) ---------- */

    private void load() {
        if (loaded) return;
        loaded = true;
        if (path == null) {
            Log.event("VillageStore.load -> path null (tests); names will not persist");
            return;
        }
        if (!Files.isRegularFile(path)) {
            Log.event("VillageStore.load -> no names file at " + path + " (first run)");
            return;
        }
        int v = 0, vil = 0, r = 0;
        try {
            try (BufferedReader reader = Files.newBufferedReader(path)) {
                String line;
                while ((line = reader.readLine()) != null) {
                    line = line.trim();
                    if (line.isEmpty() || line.startsWith("#")) continue;
                    int eq = line.indexOf('=');
                    if (eq < 0) continue;
                    String key = line.substring(0, eq);
                    String value = line.substring(eq + 1);
                    if (key.startsWith("village.")) {
                        // Legacy: village.<int>=name (computed-village custom names).
                        // New: village.<uuid>.name | .cx | .cz | .radius (durable resource).
                        String rest = key.substring(8);
                        int dot = rest.indexOf('.');
                        if (dot < 0) {
                            try {
                                villageNames.put(Integer.parseInt(rest), value);
                                v++;
                            } catch (NumberFormatException ignored) {}
                        } else {
                            String uuidStr = rest.substring(0, dot);
                            String field = rest.substring(dot + 1);
                            try {
                                UUID id = UUID.fromString(uuidStr);
                                VillageRecord cur = villages.getOrDefault(
                                        id, new VillageRecord(id, "Village", 0, 0, VillageRecord.DEFAULT_RADIUS));
                                switch (field) {
                                    case "name" ->
                                            cur = new VillageRecord(id, value, cur.centerX(), cur.centerZ(), cur.radius());
                                    case "cx" ->
                                            cur = new VillageRecord(id, cur.name(), Double.parseDouble(value), cur.centerZ(), cur.radius());
                                    case "cz" ->
                                            cur = new VillageRecord(id, cur.name(), cur.centerX(), Double.parseDouble(value), cur.radius());
                                    case "radius" ->
                                            cur = new VillageRecord(id, cur.name(), cur.centerX(), cur.centerZ(), Double.parseDouble(value));
                                    default -> {}
                                }
                                villages.put(id, cur);
                                if (field.equals("name")) v++;
                            } catch (IllegalArgumentException ignored) {}
                        }
                    } else if (key.startsWith("villager.")) {
                        try {
                            villagerNames.put(UUID.fromString(key.substring(9)), value);
                            vil++;
                        } catch (IllegalArgumentException ignored) {}
                    } else if (key.startsWith("region.")) {
                        // key = region.<uuid>.name | .cx | .cz | .radius
                        String rest = key.substring(7);
                        int dot = rest.indexOf('.');
                        if (dot < 0) continue;
                        String uuidStr = rest.substring(0, dot);
                        String field = rest.substring(dot + 1);
                        try {
                            UUID id = UUID.fromString(uuidStr);
                            RegionRecord cur = regions.getOrDefault(
                                    id, new RegionRecord(id, "Area", 0, 0, RegionRecord.DEFAULT_RADIUS));
                            switch (field) {
                                case "name" ->
                                        cur = new RegionRecord(id, value, cur.centerX(), cur.centerZ(), cur.radius());
                                case "cx" ->
                                        cur = new RegionRecord(id, cur.name(), Double.parseDouble(value), cur.centerZ(), cur.radius());
                                case "cz" ->
                                        cur = new RegionRecord(id, cur.name(), cur.centerX(), Double.parseDouble(value), cur.radius());
                                case "radius" ->
                                        cur = new RegionRecord(id, cur.name(), cur.centerX(), cur.centerZ(), Double.parseDouble(value));
                                default -> {}
                            }
                            regions.put(id, cur);
                            if (field.equals("name")) r++;
                        } catch (IllegalArgumentException ignored) {}
                    }
                }
            }
        } catch (IOException ignored) {}
        Log.event("VillageStore.loaded from " + path + " -> " + villageNames.size()
                + " village names, " + villagerNames.size() + " villager names, " + regions.size() + " regions");
    }

    private boolean save() {
        if (path == null) {
            Log.event("VillageStore.save -> path null; not persisting names");
            return false;
        }
        try {
            if (path.getParent() != null) Files.createDirectories(path.getParent());
            int v = 0, vil = 0, r = 0;
            try (BufferedWriter w = Files.newBufferedWriter(path)) {
                w.write("# bens-villagers custom village/villager/group names (server)\n");
                for (var e : villageNames.entrySet()) {
                    w.write("village." + e.getKey() + "=" + e.getValue() + "\n");
                    v++;
                }
                for (var e : villages.entrySet()) {
                    VillageRecord vilRec = e.getValue();
                    w.write("village." + e.getKey() + ".name=" + vilRec.name() + "\n");
                    w.write("village." + e.getKey() + ".cx=" + vilRec.centerX() + "\n");
                    w.write("village." + e.getKey() + ".cz=" + vilRec.centerZ() + "\n");
                    w.write("village." + e.getKey() + ".radius=" + vilRec.radius() + "\n");
                    v++;
                }
                for (var e : villagerNames.entrySet()) {
                    w.write("villager." + e.getKey() + "=" + e.getValue() + "\n");
                    vil++;
                }
                for (var e : regions.entrySet()) {
                    RegionRecord reg = e.getValue();
                    w.write("region." + e.getKey() + ".name=" + reg.name() + "\n");
                    w.write("region." + e.getKey() + ".cx=" + reg.centerX() + "\n");
                    w.write("region." + e.getKey() + ".cz=" + reg.centerZ() + "\n");
                    w.write("region." + e.getKey() + ".radius=" + reg.radius() + "\n");
                    r++;
                }
                w.flush();
            }
            Log.event("VillageStore.saved -> " + path + " (" + v
                    + " village, " + vil + " villager, " + r + " region entries)");
            return true;
        } catch (IOException e) {
            Log.eventError("VillageStore.save FAILED -> " + path, e);
            return false;
        }
    }
}
