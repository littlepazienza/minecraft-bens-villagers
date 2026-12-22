package bensvillagers;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Server-side persistence of village / villager / region names and region
 * definitions.
 *
 * <p>Stored per-world in {@code worldmap_names.properties} inside the world's folder
 * as the single source of truth for named map entities:
 * <pre>
 *   village.&lt;id&gt;=...                          (legacy UI rename, keyed by computed int id)
 *   village.&lt;uuid&gt;.name|cx|cz=...              (durable village resource; radius is
 *                                                COMPUTED, never persisted — see below)
 *   villager.&lt;uuid&gt;=...
 *   region.&lt;uuid&gt;.name|cx|cz|radius=...
 *   deed.&lt;n&gt;=x,y,z,BED|JOB,villager-uuid or -,name
 *   registrar.&lt;villager-uuid&gt;=x,y,z of their Town Map,name
 *   resident.&lt;villager-uuid&gt;=x,y,z,marks,day last seen,name (see {@link Resident})
 *   death.&lt;villager-uuid&gt;=see {@link Death}; the villager themself is in bens-villagers-souls/
 *   alone.&lt;dead villager-uuid&gt;=since when the raider with their keepsake has had no player near
 *   news.&lt;dead villager-uuid&gt;=uuids of the villagers who know how they died, with ; between
 *   case.&lt;dead villager-uuid&gt;=what the inspector calls it: title,place,hour
 *   sold.&lt;dead villager-uuid&gt;=uuids of the players who bought the report of it, with ; between
 *   cleared.&lt;n&gt;=x,z                          (where a player deleted or moved away an area)
 * </pre>
 * The file is plain text and hand-editable: rename, move (cx/cz), or resize
 * (radius) a region/village by editing its lines, then restart (or reload) the
 * server.
 *
 * <p>Hardening (2026-12-10): loads tolerate bad lines — a malformed or partial
 * entry is skipped and logged, never materialized as a phantom record at 0,0,
 * and never aborts the rest of the file. Saves are atomic (temp file + backup
 * copy + rename) so a crash mid-write cannot truncate the only copy, the
 * previous good file is kept as {@code .bak} and used as a load fallback, and a
 * failed load blocks saves instead of clobbering the file with partial state.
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
    /** Centers players deleted or moved an area away from; none is made there automatically again. */
    private final Set<Center> cleared = new LinkedHashSet<>();

    private record Center(double x, double z) {}
    /** Beds and workstations kept for someone. At most one per place, and per villager and kind. */
    private final List<Deed> deeds = new ArrayList<>();
    private final List<Registrar> registrars = new ArrayList<>();
    private final Map<UUID, Resident> residents = new HashMap<>();
    private final Map<UUID, Death> deaths = new java.util.LinkedHashMap<>();
    /** Per death that isn't in the book with its cause yet: the villagers who know about it. */
    private final Map<UUID, Set<UUID>> news = new HashMap<>();
    /** Per death: what the inspector calls the case. */
    private final Map<UUID, CaseTitle> cases = new HashMap<>();
    /** Per death: the players the inspector has sold his report of it to. */
    private final Map<UUID, Set<UUID>> sold = new HashMap<>();
    /** Per keepsake a raider has: the time a player was last known to be near them. */
    private final Map<UUID, Long> alone = new HashMap<>();
    /**
     * Transient computed-village int id -> durable VillageRecord UUID, refreshed
     * by ServerMapGatherer on every build. Lets a UI rename update BOTH name
     * stores in one save so the int entry and the UUID record never diverge.
     */
    private final Map<Integer, UUID> computedToRecord = new HashMap<>();
    /**
     * Lineage (2026-12-12): "type:x,z" POI key -> VillageRecord UUID that last
     * owned it. When a village splits (neck POI dies), each fragment inherits
     * the PARENT record's identity instead of geometrically matching whatever
     * unrelated record is nearest (the bug that named the halves "Savanna
     * Village" and "Village 3"). POI keys are exact block positions, stable
     * across syncs; a fragment with no lineage falls back to geometry once,
     * then seeds lineage. In-memory only — never persisted.
     */
    private final Map<String, UUID> poiToVillage = new HashMap<>();
    /**
     * Transient fragment records: split-off halves of a village, sharing the
     * parent's name but with their own UUID/center. NOT written to the file —
     * if the village remerges, they vanish without a trace; if a fragment is
     * renamed by the user it gets promoted to a durable record (see
     * {@link #renameVillage}). Keyed by UUID.
     */
    private final Map<UUID, VillageRecord> transientVillages = new HashMap<>();
    /**
     * Stale-record GC counters: consecutive gather syncs a durable record has
     * owned NO computed village. Records orphaned by merges/splits/load-order
     * artifacts accumulate in the file forever otherwise (the recurring
     * "Village 3" stale entry). After {@link #STALE_SYNC_LIMIT} consecutive
     * absent syncs the gatherer deletes the record. Any sync where the record
     * resolves a village resets its counter. In-memory only.
     */
    private final Map<UUID, Integer> staleSyncs = new HashMap<>();
    public static final int STALE_SYNC_LIMIT = 5;

    /** @return true if this sync should count as absent toward stale GC. */
    public synchronized boolean noteVillageAbsent(UUID recordId) {
        int n = staleSyncs.getOrDefault(recordId, 0) + 1;
        staleSyncs.put(recordId, n);
        return n >= STALE_SYNC_LIMIT;
    }

    /** Record resolved a village this sync: reset its stale counter. */
    public synchronized void noteVillagePresent(UUID recordId) {
        if (recordId != null) staleSyncs.remove(recordId);
    }

    private boolean loaded = false;
    /** True when the file existed but could not be read: saves are refused. */
    private boolean loadFailed = false;

    static final String FILE_NAME = "worldmap_names.properties";

    /**
     * The store for one world. Older builds kept a single file for all worlds in the game
     * folder; a world that existed then starts with a copy of it, and the old file is left
     * alone. A brand-new world starts empty.
     */
    static VillageStore forWorld(Path worldDir, Path gameDir, boolean newWorld) {
        VillageStore store = new VillageStore(worldDir.resolve(FILE_NAME));
        if (Files.exists(store.path) || Files.exists(store.backupPath())) return store;
        VillageStore shared = new VillageStore(gameDir.resolve(FILE_NAME));
        Path source = Files.isRegularFile(shared.path) ? shared.path : shared.backupPath();
        Path tmp = store.path.resolveSibling(FILE_NAME + ".tmp-" + UUID.randomUUID());
        try {
            if (newWorld) {
                // Having a file of its own keeps this world from copying the old one later.
                Files.writeString(store.path, "# bens-villagers custom village/villager/group names (server)\n");
            } else if (Files.isRegularFile(source)) {
                Files.copy(source, tmp);
                Files.move(tmp, store.path); // only a complete copy counts as done
                Log.event("VillageStore -> copied names shared by all worlds from " + source + " to " + store.path);
            }
            return store;
        } catch (IOException e) {
            Log.eventError("VillageStore -> could not set up " + store.path, e);
            try { Files.deleteIfExists(tmp); } catch (IOException ignored) {}
            // Keep using the old file this time, so no names go missing; the next start tries again.
            return newWorld ? store : shared;
        }
    }

    public VillageStore(Path path) {
        this.path = path;
        Log.event("VillageStore initialized -> path=" + path);
    }

    /* ---------- village names ---------- */

    public synchronized String villageName(int id) {
        load();
        return villageNames.getOrDefault(id, null);
    }

    public synchronized boolean setVillageName(int id, String name) {
        load();
        String clean = sanitize(name);
        if (clean == null || clean.isEmpty()) villageNames.remove(id);
        else villageNames.put(id, clean);
        return save();
    }

    /**
     * Rename a computed village (UI rename path): updates the int-keyed custom
     * name AND the matched durable VillageRecord (if the gatherer has linked
     * them) in a single save, so the two name sources cannot diverge. Clearing
     * the name (empty) also clears the record's name, reverting display to the
     * biome default (the gatherer re-derives an auto name for the record).
     */
    public synchronized boolean renameVillage(int computedId, String name) {
        load();
        String clean = sanitize(name);
        if (clean == null || clean.isEmpty()) {
            villageNames.remove(computedId);
        } else {
            villageNames.put(computedId, clean);
        }
        UUID recordId = computedToRecord.get(computedId);
        if (recordId != null) {
            VillageRecord rec = villages.get(recordId);
            if (rec != null) {
                // Uniqueness invariant: a rename colliding with another village
                // gets suffixed rather than duplicating a name.
                String unique = (clean == null || clean.isEmpty()) ? clean
                        : uniqueVillageName(clean, recordId);
                if (unique != null && !unique.isEmpty()) villageNames.put(computedId, unique);
                villages.put(recordId, new VillageRecord(rec.id(),
                        unique == null ? "" : unique, rec.centerX(), rec.centerZ(), rec.radius()));
                clean = unique;
            } else {
                // Renaming a transient split fragment PROMOTES it to a durable
                // record: a user-chosen name for a genuinely separate village
                // must survive restarts. (An unrenamed fragment never persists.)
                VillageRecord frag = transientVillages.get(recordId);
                if (frag != null && clean != null && !clean.isEmpty()) {
                    transientVillages.remove(recordId);
                    String unique = uniqueVillageName(clean, recordId);
                    villages.put(recordId, new VillageRecord(recordId, unique,
                            frag.centerX(), frag.centerZ(), frag.radius()));
                    if (!unique.equals(clean)) villageNames.put(computedId, unique);
                    clean = unique;
                    Log.event("VillageStore.renameVillage PROMOTED transient fragment id=" + recordId
                            + " to durable record name='" + clean + "'");
                }
            }
        }
        Log.event("VillageStore.renameVillage id=" + computedId + " record=" + recordId
                + " name='" + (clean == null ? "" : clean) + "'");
        return save();
    }

    /** Link a computed village id to its durable record ( called by the gatherer). */
    public synchronized void linkComputedVillage(int computedId, UUID recordId) {
        if (recordId != null) computedToRecord.put(computedId, recordId);
    }

    /* ---------- persisted village resources (UUID-keyed, not locked to POIs) ---------- */

    public synchronized VillageRecord village(UUID id) {
        load();
        return villages.get(id);
    }

    public synchronized List<VillageRecord> allVillages() {
        load();
        return new ArrayList<>(villages.values());
    }

    public synchronized int villageCount() {
        load();
        return villages.size();
    }

    /**
     * Return {@code base} made unique across all durable + transient village
     * records (requirement: two villages can never share a name). Collisions
     * get " (2)", " (3)", … appended. {@code excludeId} (the record being
     * named) is ignored so re-saving an unchanged name is stable.
     */
    public synchronized String uniqueVillageName(String base, UUID excludeId) {
        String wanted = sanitize(base);
        if (wanted == null || wanted.isEmpty()) return wanted;
        java.util.Set<String> taken = new java.util.HashSet<>();
        for (var r : villages.values()) {
            if (!r.id().equals(excludeId) && r.name() != null) taken.add(r.name().toLowerCase(java.util.Locale.ROOT));
        }
        for (var r : transientVillages.values()) {
            if (!r.id().equals(excludeId) && r.name() != null) taken.add(r.name().toLowerCase(java.util.Locale.ROOT));
        }
        String candidate = wanted;
        int n = 2;
        while (taken.contains(candidate.toLowerCase(java.util.Locale.ROOT))) {
            candidate = wanted + " (" + (n++) + ")";
        }
        return candidate;
    }

    /** Create or update a village resource. Returns true if persisted. */
    public synchronized boolean setVillage(VillageRecord village) {
        load();
        if (!isValid(village)) {
            Log.eventError("VillageStore.setVillage REJECTED invalid record: " + village, null);
            return false;
        }
        VillageRecord cleaned = withCleanName(village);
        // Uniqueness invariant: no two villages share a display name.
        String unique = uniqueVillageName(cleaned.name(), cleaned.id());
        if (!java.util.Objects.equals(unique, cleaned.name())) {
            cleaned = new VillageRecord(cleaned.id(), unique, cleaned.centerX(), cleaned.centerZ(), cleaned.radius());
        }
        villages.put(cleaned.id(), cleaned);
        return save();
    }

    /* ---------- split/merge lineage (POI membership is village identity) ---------- */

    /** Stable POI key: exact claimed block position (type + rounded XZ). */
    public static String poiKey(String type, double x, double z) {
        return type + "@" + Math.round(x) + "@" + Math.round(z);
    }

    /** Record (durable or transient) by UUID, or null. */
    public synchronized VillageRecord villageRecordAny(UUID id) {
        load();
        VillageRecord rec = villages.get(id);
        return rec != null ? rec : transientVillages.get(id);
    }

    /** All villages for matching/payload: durable + transient fragments. */
    public synchronized List<VillageRecord> allVillagesAndFragments() {
        load();
        List<VillageRecord> all = new ArrayList<>(villages.values());
        all.addAll(transientVillages.values());
        return all;
    }

    public synchronized boolean isTransientVillage(UUID id) {
        return id != null && transientVillages.containsKey(id);
    }

    /**
     * The village a POI last belonged to, by lineage. Null if never seen
     * (first sync after a restart seeds lineage from geometric matching).
     */
    public synchronized UUID villageForPoi(String poiKey) {
        return poiToVillage.get(poiKey);
    }

    /** (Re)assign a POI's lineage to a village record. */
    public synchronized void assignPoiToVillage(String poiKey, UUID villageId) {
        if (poiKey != null && villageId != null) poiToVillage.put(poiKey, villageId);
    }

    /** Register/update a TRANSIENT fragment record (never written to the file). */
    public synchronized void setTransientVillage(VillageRecord rec) {
        if (rec == null || rec.id() == null) return;
        transientVillages.put(rec.id(), withCleanName(rec));
    }

    /**
     * Drop a transient fragment (remerged into its parent). Also drops its
     * POI lineage so a future genuine split re-derives cleanly. No file write:
     * transient records were never persisted.
     */
    public synchronized void dropTransientVillage(UUID id) {
        if (id == null) return;
        transientVillages.remove(id);
        poiToVillage.values().removeIf(id::equals);
    }

    /**
     * Remove a durable village from memory AND file (merge absorption).
     *
     * <p>Merge semantics are IRREVERSIBLE (requirement): the bigger village
     * swallows the smaller; the smaller's record can never be restored. So
     * deletion covers EVERY trace: the UUID record, POI lineage pointing at
     * it, computed-id links, AND the legacy int-keyed custom-name entries
     * for computed ids that mapped to it — otherwise a future village at a
     * drifting centroid id could resurrect the dead village's name.
     * Transient fragments of it are dropped too.
     */
    public synchronized boolean deleteVillageRecord(UUID id) {
        load();
        boolean had = villages.remove(id) != null;
        // Legacy int-keyed names belonging to this record go with it.
        java.util.List<Integer> deadComputedIds = new java.util.ArrayList<>();
        for (var e : computedToRecord.entrySet()) {
            if (id.equals(e.getValue())) deadComputedIds.add(e.getKey());
        }
        for (int computedId : deadComputedIds) {
            villageNames.remove(computedId);
            computedToRecord.remove(computedId);
        }
        poiToVillage.values().removeIf(id::equals);
        transientVillages.remove(id);
        staleSyncs.remove(id);
        Log.event("VillageStore.deleteVillageRecord id=" + id + " existed=" + had
                + " intNamesRemoved=" + deadComputedIds);
        return had && save();
    }

    /** Remove a village resource. Returns true if persisted. */
    public synchronized boolean removeVillage(UUID id) {
        load();
        boolean had = villages.remove(id) != null;
        return had && save();
    }

    private static boolean isValid(VillageRecord v) {
        return v != null && v.id() != null
                && Double.isFinite(v.centerX()) && Double.isFinite(v.centerZ())
                && Double.isFinite(v.radius()) && v.radius() > 0;
    }

    private static VillageRecord withCleanName(VillageRecord v) {
        String clean = sanitize(v.name());
        return new VillageRecord(v.id(), clean == null ? "" : clean,
                v.centerX(), v.centerZ(), v.radius());
    }

    /* ---------- villager names ---------- */

    public synchronized String villagerName(UUID uuid) {
        load();
        return villagerNames.getOrDefault(uuid, null);
    }

    public synchronized boolean setVillagerName(UUID uuid, String name) {
        load();
        String clean = sanitize(name);
        if (clean == null || clean.isEmpty()) villagerNames.remove(uuid);
        else villagerNames.put(uuid, clean);
        return save();
    }

    /* ---------- region definitions ---------- */

    public synchronized RegionRecord region(UUID id) {
        load();
        return regions.get(id);
    }

    public synchronized List<RegionRecord> allRegions() {
        load();
        return new ArrayList<>(regions.values());
    }

    public synchronized int regionCount() {
        load();
        return regions.size();
    }

    /** Create or update a region. Returns true if persisted. */
    public synchronized boolean setRegion(RegionRecord region) {
        load();
        if (region == null || region.id() == null
                || !Double.isFinite(region.centerX()) || !Double.isFinite(region.centerZ())
                || !Double.isFinite(region.radius()) || region.radius() <= 0) {
            Log.eventError("VillageStore.setRegion REJECTED invalid record: " + region, null);
            return false;
        }
        RegionRecord old = regions.get(region.id());
        if (old != null && (old.centerX() != region.centerX() || old.centerZ() != region.centerZ())) {
            cleared.add(new Center(old.centerX(), old.centerZ()));
        }
        regions.put(region.id(), new RegionRecord(region.id(),
                sanitize(region.name()) == null ? "Area" : sanitize(region.name()),
                region.centerX(), region.centerZ(), region.radius()));
        return save();
    }

    /** Remove a region. Returns true if it is gone, also when it already was (a repeated request). */
    public synchronized boolean removeRegion(UUID id) {
        load();
        RegionRecord old = regions.remove(id);
        if (old == null) return true;
        cleared.add(new Center(old.centerX(), old.centerZ()));
        return save();
    }

    /** True where a player deleted or moved away an area within this many blocks. */
    synchronized boolean isCleared(double x, double z, double range) {
        load();
        for (Center c : cleared) if (Math.hypot(x - c.x(), z - c.z()) <= range) return true;
        return false;
    }

    /* ---------- deeds ---------- */

    synchronized List<Deed> allDeeds() {
        load();
        return List.copyOf(deeds);
    }

    synchronized Deed deedAt(int x, int y, int z) {
        load();
        for (Deed d : deeds) if (d.isAt(x, y, z)) return d;
        return null;
    }

    synchronized Deed deedOf(UUID owner, Deed.Kind kind) {
        load();
        for (Deed d : deeds) if (d.kind() == kind && owner.equals(d.owner())) return d;
        return null;
    }

    /** Adds a deed in place of any at the same spot and of {@code replaced} (may be null). True if persisted. */
    synchronized boolean setDeed(Deed deed, Deed replaced) {
        load();
        List<Deed> before = List.copyOf(deeds);
        deeds.removeIf(d -> d.equals(replaced) || d.isAt(deed.x(), deed.y(), deed.z()));
        deeds.add(deed);
        return saveDeedsOr(before);
    }

    synchronized boolean removeDeed(Deed deed) {
        load();
        List<Deed> before = List.copyOf(deeds);
        return deeds.remove(deed) && saveDeedsOr(before);
    }

    /** On a failed save nothing changes, so the game and the file agree. */
    private boolean saveDeedsOr(List<Deed> before) {
        if (save()) return true;
        deeds.clear();
        deeds.addAll(before);
        return false;
    }

    /* ---------- registrars ---------- */

    synchronized List<Registrar> allRegistrars() {
        load();
        return List.copyOf(registrars);
    }

    /** Adds a registrar in place of an older entry for them or for their Town Map. */
    synchronized void setRegistrar(Registrar registrar) {
        load();
        if (registrars.contains(registrar)) return;
        registrars.removeIf(r -> r.villager().equals(registrar.villager())
                || r.isAt(registrar.x(), registrar.y(), registrar.z()));
        registrars.add(registrar);
        save();
        Log.event("REGISTRAR " + registrar.name() + " at " + registrar.write());
    }

    synchronized boolean removeRegistrar(UUID villager) {
        load();
        if (!registrars.removeIf(r -> r.villager().equals(villager))) return false;
        save();
        return true;
    }

    /* ---------- deaths ---------- */

    synchronized List<Death> allDeaths() {
        load();
        return List.copyOf(deaths.values());
    }

    synchronized Death death(UUID villager) {
        load();
        return deaths.get(villager);
    }

    synchronized Death deathHeldBy(UUID holder) {
        load();
        for (Death d : deaths.values()) if (holder.equals(d.holder())) return d;
        return null;
    }

    synchronized void setDeath(Death death) {
        load();
        if (death.equals(deaths.get(death.villager()))) return;
        deaths.put(death.villager(), death);
        if (death.noted() && death.known() || death.state() == Death.State.BACK) news.remove(death.villager());
        if (death.state() != Death.State.CARRIED) alone.remove(death.villager());
        save();
        Log.event("DEATH " + death.write());
    }

    synchronized Long aloneSince(UUID dead) {
        load();
        return alone.get(dead);
    }

    synchronized void setAloneSince(UUID dead, long time) {
        load();
        if (!Long.valueOf(time).equals(alone.put(dead, time))) save();
    }

    synchronized boolean isSoldTo(UUID dead, UUID player) {
        load();
        return sold.getOrDefault(dead, Set.of()).contains(player);
    }

    synchronized void setSoldTo(UUID dead, UUID player) {
        load();
        if (sold.computeIfAbsent(dead, d -> new LinkedHashSet<>()).add(player)) save();
    }

    /** Someone who came back and died again: that is another report. */
    synchronized CaseTitle caseTitle(UUID dead) {
        load();
        return cases.get(dead);
    }

    /** What the cases of everyone else are called. */
    synchronized List<CaseTitle> caseTitlesBut(UUID dead) {
        load();
        return cases.entrySet().stream().filter(e -> !e.getKey().equals(dead)).map(Map.Entry::getValue).toList();
    }

    synchronized void setCaseTitle(UUID dead, CaseTitle title) {
        load();
        if (!title.equals(cases.put(dead, title))) save();
    }

    synchronized void clearSold(UUID dead) {
        load();
        sold.remove(dead);
    }

    /** Who saw someone die. Saved along with the death itself, which follows at once. */
    synchronized void setWitnesses(UUID dead, Set<UUID> witnesses) {
        load();
        if (witnesses.isEmpty()) news.remove(dead);
        else news.put(dead, new LinkedHashSet<>(witnesses));
    }

    /** The deaths a villager can tell of. */
    synchronized List<UUID> newsOf(UUID villager) {
        load();
        List<UUID> out = new ArrayList<>();
        news.forEach((dead, knowing) -> { if (knowing.contains(villager)) out.add(dead); });
        return out;
    }

    /** Two villagers chat: what one knows of, both know of. */
    synchronized void shareNews(UUID one, UUID other) {
        load();
        boolean changed = false;
        for (Set<UUID> knowing : news.values()) {
            if (knowing.contains(one)) changed |= knowing.add(other);
            else if (knowing.contains(other)) changed |= knowing.add(one);
        }
        if (changed) save();
    }

    /** Where dead villagers are kept to be brought back, or null in tests. */
    Path soulsFolder() {
        return path == null ? null : path.resolveSibling("bens-villagers-souls");
    }

    /* ---------- residents: kept in memory, as they change all the time ---------- */

    synchronized List<Resident> allResidents() {
        load();
        return List.copyOf(residents.values());
    }

    synchronized Resident resident(UUID id) {
        load();
        return residents.get(id);
    }

    synchronized void putResident(Resident resident) {
        load();
        residents.put(resident.id(), resident);
    }

    synchronized void removeResident(UUID id) {
        load();
        residents.remove(id);
    }

    synchronized void saveResidents() {
        load();
        save();
    }

    /* ---------- persistence (single file owner) ---------- */

    private Path backupPath() {
        return path == null ? null : path.resolveSibling(path.getFileName() + ".bak");
    }

    private synchronized void load() {
        if (loaded) return;
        loaded = true;
        if (path == null) {
            Log.event("VillageStore.load -> path null (tests); names will not persist");
            return;
        }
        if (Files.isRegularFile(path)) {
            try {
                parseFile(path);
                return;
            } catch (IOException e) {
                Log.eventError("VillageStore.load FAILED reading " + path
                        + " — falling back to backup", e);
            }
        }
        // Main file missing or unreadable: try the last-good backup before giving up.
        Path bak = backupPath();
        if (bak != null && Files.isRegularFile(bak)) {
            try {
                parseFile(bak);
                Log.event("VillageStore.load -> recovered from backup " + bak);
                return;
            } catch (IOException e) {
                Log.eventError("VillageStore.load FAILED reading backup " + bak, e);
            }
            loadFailed = true;
        } else if (Files.isRegularFile(path)) {
            loadFailed = true;
        }
        if (loadFailed) {
            Log.eventError("VillageStore.load -> NO readable names file; saves disabled "
                    + "to protect " + path, null);
        } else {
            Log.event("VillageStore.load -> no names file at " + path + " (first run)");
        }
    }

    /** Staging builder: a record is only accepted once name+cx+cz were all seen. */
    private static final class VillageBuilder {
        String name; Double cx, cz;
    }

    private static final class RegionBuilder {
        String name; Double cx, cz, radius;
    }

    private void parseFile(Path file) throws IOException {
        Map<UUID, VillageBuilder> vStage = new HashMap<>();
        Map<UUID, RegionBuilder> rStage = new HashMap<>();
        int skippedLines = 0, skippedRecords = 0;
        try (BufferedReader reader = Files.newBufferedReader(file)) {
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                int eq = line.indexOf('=');
                if (eq < 0) { skippedLines++; continue; }
                String key = line.substring(0, eq).trim();
                String value = line.substring(eq + 1).trim();
                try {
                    if (key.startsWith("village.")) {
                        String rest = key.substring(8);
                        int dot = rest.indexOf('.');
                        if (dot < 0) {
                            // Legacy: village.<int>=name (computed-village custom names).
                            villageNames.put(Integer.parseInt(rest), value);
                        } else {
                            // New: village.<uuid>.name | .cx | .cz
                            // (.radius lines from other builds are IGNORED: village
                            // radius is computed, never persisted.)
                            UUID id = UUID.fromString(rest.substring(0, dot));
                            String field = rest.substring(dot + 1);
                            VillageBuilder b = vStage.computeIfAbsent(id, k -> new VillageBuilder());
                            switch (field) {
                                case "name" -> b.name = value;
                                case "cx" -> b.cx = parseFinite(value);
                                case "cz" -> b.cz = parseFinite(value);
                                default -> { /* radius / unknown field: ignore line */ }
                            }
                        }
                    } else if (key.startsWith("villager.")) {
                        villagerNames.put(UUID.fromString(key.substring(9)), value);
                    } else if (key.startsWith("region.")) {
                        // key = region.<uuid>.name | .cx | .cz | .radius
                        String rest = key.substring(7);
                        int dot = rest.indexOf('.');
                        if (dot < 0) { skippedLines++; continue; }
                        UUID id = UUID.fromString(rest.substring(0, dot));
                        String field = rest.substring(dot + 1);
                        RegionBuilder b = rStage.computeIfAbsent(id, k -> new RegionBuilder());
                        switch (field) {
                            case "name" -> b.name = value;
                            case "cx" -> b.cx = parseFinite(value);
                            case "cz" -> b.cz = parseFinite(value);
                            case "radius" -> {
                                Double r = parseFinite(value);
                                if (r != null && r > 0) b.radius = r;
                            }
                            default -> { /* unknown field: ignore line */ }
                        }
                    }
                    else if (key.startsWith("cleared.")) {
                        String[] xz = value.split(",");
                        Double x = parseFinite(xz[0]), z = xz.length == 2 ? parseFinite(xz[1]) : null;
                        if (x == null || z == null) skippedLines++;
                        else cleared.add(new Center(x, z));
                    }
                    else if (key.startsWith("deed.")) deeds.add(Deed.parse(value));
                    else if (key.startsWith("registrar.")) {
                        registrars.add(Registrar.parse(UUID.fromString(key.substring(10)), value));
                    }
                    else if (key.startsWith("death.")) {
                        UUID id = UUID.fromString(key.substring(6));
                        deaths.put(id, Death.parse(id, value));
                    }
                    else if (key.startsWith("case.")) {
                        CaseTitle title = CaseTitle.read(value);
                        if (title != null) cases.put(UUID.fromString(key.substring(5)), title);
                    }
                    else if (key.startsWith("alone.")) alone.put(UUID.fromString(key.substring(6)), Long.parseLong(value));
                    else if (key.startsWith("news.")) {
                        Set<UUID> knowing = new LinkedHashSet<>();
                        for (String id : value.split(";")) knowing.add(UUID.fromString(id));
                        news.put(UUID.fromString(key.substring(5)), knowing);
                    }
                    else if (key.startsWith("sold.")) {
                        Set<UUID> knowing = new LinkedHashSet<>();
                        for (String id : value.split(";")) knowing.add(UUID.fromString(id));
                        sold.put(UUID.fromString(key.substring(5)), knowing);
                    }
                    else if (key.startsWith("resident.")) {
                        UUID id = UUID.fromString(key.substring(9));
                        residents.put(id, Resident.parse(id, value));
                    }
                    // Unknown top-level keys are ignored (forward/backward compat).
                } catch (IllegalArgumentException bad) {
                    skippedLines++;
                }
            }
        }
        // Accept only COMPLETE records — a partial entry (e.g. only .name after a
        // bad hand-edit) must not materialize as a phantom record at 0,0.
        for (var e : vStage.entrySet()) {
            VillageBuilder b = e.getValue();
            if (b.name != null && b.cx != null && b.cz != null) {
                // Radius starts at the default and is recomputed from the matched
                // computed village on the first sync (ServerMapGatherer).
                villages.put(e.getKey(), new VillageRecord(e.getKey(), b.name, b.cx, b.cz,
                        VillageRecord.DEFAULT_RADIUS));
            } else {
                skippedRecords++;
                Log.event("VillageStore.load -> skipped INCOMPLETE village " + e.getKey()
                        + " (name=" + (b.name != null) + " cx=" + (b.cx != null)
                        + " cz=" + (b.cz != null) + ") in " + file.getFileName());
            }
        }
        for (var e : rStage.entrySet()) {
            RegionBuilder b = e.getValue();
            if (b.name != null && b.cx != null && b.cz != null) {
                regions.put(e.getKey(), new RegionRecord(e.getKey(), b.name, b.cx, b.cz,
                        b.radius != null ? b.radius : RegionRecord.DEFAULT_RADIUS));
            } else {
                skippedRecords++;
                Log.event("VillageStore.load -> skipped INCOMPLETE region " + e.getKey()
                        + " (name=" + (b.name != null) + " cx=" + (b.cx != null)
                        + " cz=" + (b.cz != null) + ") in " + file.getFileName());
            }
        }
        Log.event("VillageStore.loaded from " + file + " -> " + villageNames.size()
                + " village names, " + villages.size() + " village records, "
                + villagerNames.size() + " villager names, " + regions.size() + " regions"
                + (skippedLines > 0 || skippedRecords > 0
                        ? " (skipped " + skippedLines + " bad lines, "
                          + skippedRecords + " incomplete records)" : ""));
    }

    private static Double parseFinite(String value) {
        try {
            double d = Double.parseDouble(value);
            return Double.isFinite(d) ? d : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Names must be single-line: strip CR/LF so a name can never corrupt the file format. */
    static String sanitize(String name) {
        if (name == null) return null;
        return name.replace('\n', ' ').replace('\r', ' ');
    }

    private synchronized boolean save() {
        if (path == null) {
            Log.event("VillageStore.save -> path null; not persisting names");
            return false;
        }
        if (loadFailed) {
            Log.eventError("VillageStore.save REFUSED -> load failed earlier; "
                    + "not overwriting " + path, null);
            return false;
        }
        Path tmp = null;
        try {
            if (path.getParent() != null) Files.createDirectories(path.getParent());
            tmp = path.resolveSibling(path.getFileName() + ".tmp-" + UUID.randomUUID());
            int v = 0, vil = 0, r = 0;
            List<Integer> intIds = new ArrayList<>(villageNames.keySet());
            intIds.sort(Integer::compareTo);
            List<UUID> villageIds = new ArrayList<>(villages.keySet());
            villageIds.sort(Comparator.comparing(UUID::toString));
            List<UUID> villagerIds = new ArrayList<>(villagerNames.keySet());
            villagerIds.sort(Comparator.comparing(UUID::toString));
            List<UUID> regionIds = new ArrayList<>(regions.keySet());
            regionIds.sort(Comparator.comparing(UUID::toString));
            try (BufferedWriter w = Files.newBufferedWriter(tmp)) {
                w.write("# bens-villagers custom village/villager/group names (server)\n");
                for (int id : intIds) {
                    w.write("village." + id + "=" + sanitize(villageNames.get(id)) + "\n");
                    v++;
                }
                for (UUID id : villageIds) {
                    VillageRecord rec = villages.get(id);
                    // Village radius is COMPUTED (recomputed from POIs every sync by
                    // ServerMapGatherer) and is NEVER written here — persisting it
                    // froze a stale value that later broke matching. Regions below
                    // DO persist radius: they are user-edited geography.
                    w.write("village." + id + ".name=" + sanitize(rec.name()) + "\n");
                    w.write("village." + id + ".cx=" + rec.centerX() + "\n");
                    w.write("village." + id + ".cz=" + rec.centerZ() + "\n");
                    v++;
                }
                for (UUID id : villagerIds) {
                    w.write("villager." + id + "=" + sanitize(villagerNames.get(id)) + "\n");
                    vil++;
                }
                for (UUID id : regionIds) {
                    RegionRecord reg = regions.get(id);
                    w.write("region." + id + ".name=" + sanitize(reg.name()) + "\n");
                    w.write("region." + id + ".cx=" + reg.centerX() + "\n");
                    w.write("region." + id + ".cz=" + reg.centerZ() + "\n");
                    w.write("region." + id + ".radius=" + reg.radius() + "\n");
                    r++;
                }
                int n = 0;
                for (Center c : cleared) w.write("cleared." + n++ + "=" + c.x() + "," + c.z() + "\n");
                n = 0;
                for (Deed d : deeds) w.write("deed." + n++ + "=" + sanitize(d.write()) + "\n");
                for (Registrar g : registrars) {
                    w.write("registrar." + g.villager() + "=" + sanitize(g.write()) + "\n");
                }
                for (Death d : deaths.values()) w.write("death." + d.villager() + "=" + sanitize(d.write()) + "\n");
                for (var entry : cases.entrySet()) w.write("case." + entry.getKey() + "=" + entry.getValue().write() + "\n");
                for (var entry : alone.entrySet()) w.write("alone." + entry.getKey() + "=" + entry.getValue() + "\n");
                for (var entry : news.entrySet()) {
                    w.write("news." + entry.getKey() + "=" + String.join(";", entry.getValue().stream().map(UUID::toString).toList()) + "\n");
                }
                for (var entry : sold.entrySet()) {
                    w.write("sold." + entry.getKey() + "=" + String.join(";", entry.getValue().stream().map(UUID::toString).toList()) + "\n");
                }
                for (Resident resident : residents.values()) {
                    w.write("resident." + resident.id() + "=" + sanitize(resident.write()) + "\n");
                }
                w.flush();
            }
            // Keep the previous good file as .bak, then atomically replace. A crash
            // anywhere above leaves the original file untouched.
            Path bak = backupPath();
            if (Files.isRegularFile(path)) {
                Files.copy(path, bak, StandardCopyOption.REPLACE_EXISTING);
            }
            replace(tmp, path);
            tmp = null;
            Log.event("VillageStore.saved -> " + path + " (" + v
                    + " village, " + vil + " villager, " + r + " region entries)");
            return true;
        } catch (IOException e) {
            Log.eventError("VillageStore.save FAILED -> " + path
                    + " (original file untouched)", e);
            return false;
        } finally {
            if (tmp != null) {
                try { Files.deleteIfExists(tmp); } catch (IOException ignored) {}
            }
        }
    }

    /** Windows refuses while another program, such as a virus scanner, has the file open, which is soon over. */
    private static void replace(Path tmp, Path path) throws IOException {
        for (int tries = 1; ; tries++) {
            try {
                Files.move(tmp, path, StandardCopyOption.ATOMIC_MOVE);
                return;
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
                return;
            } catch (java.nio.file.AccessDeniedException e) {
                if (tries == 10) throw e;
                java.util.concurrent.locks.LockSupport.parkNanos(10_000_000);
            }
        }
    }
}
