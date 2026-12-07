package bensvillagers;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Server-side persistence of village + villager custom names.
 *
 * Stored per-world under the server save folder so names are authoritative on
 * the server and shipped to every client via {@link MapPayload}. Null-safe when
 * the path can't be created (e.g. unit tests).
 */
public class VillageStore {
    private final Path path;
    private final Map<Integer, String> villageNames = new HashMap<>();
    private final Map<UUID, String> villagerNames = new HashMap<>();
    /** Cluster key -> custom name. Cluster keys are deterministic per-client (clusterKey),
     *  so all clients looking at the same POI set see the same group name. */
    private final Map<String, String> clusterNames = new HashMap<>();
    private boolean loaded = false;

    public VillageStore(Path path) {
        this.path = path;
        Log.event("VillageStore initialized -> path=" + path);
    }

    public String villageName(int id) {
        load();
        return villageNames.getOrDefault(id, null);
    }

    public String villagerName(UUID uuid) {
        load();
        return villagerNames.getOrDefault(uuid, null);
    }

    /** Custom cluster name, or null if none set. */
    public String clusterName(String key) {
        load();
        return clusterNames.getOrDefault(key, null);
    }

    public boolean setVillageName(int id, String name) {
        load();
        if (name == null || name.isEmpty()) villageNames.remove(id);
        else villageNames.put(id, name);
        return save();
    }

    public boolean setVillagerName(UUID uuid, String name) {
        load();
        if (name == null || name.isEmpty()) villagerNames.remove(uuid);
        else villagerNames.put(uuid, name);
        return save();
    }

    public boolean setClusterName(String key, String name) {
        load();
        if (name == null || name.isEmpty()) clusterNames.remove(key);
        else clusterNames.put(key, name);
        return save();
    }

    public Map<Integer, String> villageNames() {
        load();
        return Map.copyOf(villageNames);
    }

    public Map<UUID, String> villagerNames() {
        load();
        return Map.copyOf(villagerNames);
    }

    public Map<String, String> clusterNames() {
        load();
        return Map.copyOf(clusterNames);
    }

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
        int v = 0, vil = 0, c = 0;
        try {
            try (BufferedReader r = Files.newBufferedReader(path)) {
                String line;
                while ((line = r.readLine()) != null) {
                    line = line.trim();
                    if (line.isEmpty() || line.startsWith("#")) continue;
                    int eq = line.indexOf('=');
                    if (eq < 0) continue;
                    String key = line.substring(0, eq);
                    String value = line.substring(eq + 1);
                    if (key.startsWith("village.")) {
                        try {
                            villageNames.put(Integer.parseInt(key.substring(8)), value);
                            v++;
                        } catch (NumberFormatException ignored) {}
                    } else if (key.startsWith("villager.")) {
                        try {
                            villagerNames.put(UUID.fromString(key.substring(9)), value);
                            vil++;
                        } catch (IllegalArgumentException ignored) {}
                    } else if (key.startsWith("cluster.")) {
                        clusterNames.put(key.substring(8), value);
                        c++;
                    }
                }
            }
        } catch (IOException ignored) {}
        Log.event("VillageStore.loaded from " + path + " -> " + v
                + " village names, " + vil + " villager names, " + c + " group names");
    }

    private boolean save() {
        if (path == null) {
            Log.event("VillageStore.save -> path null; not persisting names");
            return false;
        }
        try {
            int v = 0, vil = 0, c = 0;
            if (path.getParent() != null) Files.createDirectories(path.getParent());
            try (BufferedWriter w = Files.newBufferedWriter(path)) {
                w.write("# bens-villagers custom village/villager/group names (server)\n");
                for (var e : villageNames.entrySet()) { w.write("village." + e.getKey() + "=" + e.getValue() + "\n"); v++; }
                for (var e : villagerNames.entrySet()) { w.write("villager." + e.getKey() + "=" + e.getValue() + "\n"); vil++; }
                for (var e : clusterNames.entrySet()) { w.write("cluster." + e.getKey() + "=" + e.getValue() + "\n"); c++; }
                w.flush();
            }
            Log.event("VillageStore.saved -> " + path + " (" + v
                    + " village, " + vil + " villager, " + c + " group names)");
            return true;
        } catch (IOException e) {
            Log.eventError("VillageStore.save FAILED -> " + path, e);
            return false;
        }
    }
}
