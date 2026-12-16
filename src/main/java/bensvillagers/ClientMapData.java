package bensvillagers;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.fabricmc.loader.api.FabricLoader;

/**
 * Client-side cached copy of the world map data received from the server.
 *
 * Also holds pre-computed render caches and connectivity analysis so the HUD
 * renderer doesn't redo O(n^2) work every frame. Invalidated and rebuilt
 * whenever a new payload arrives from the server.
 *
 * Connectivity analysis mirrors the village HTML map:
 *   - numGroups: how many separate POI groups exist (linked within linkRange)
 *   - criticalLinks: links whose removal splits a group (removing one increases
 *     the group count)
 *   - borderlineLinks: links with distance 33-48 blocks
 *   - deadEnds: POIs with only one link
 */
public class ClientMapData {
    public List<MapPayload.VillagerRecord> villagers = new ArrayList<>();
    public List<MapPayload.PoiRecord> pois = new ArrayList<>();

    // Render caches (world-space, rebuilt on set())
    public List<MapPayload.PoiRecord> uniquePois = new ArrayList<>();
    public List<PoiLink> poiLinks = new ArrayList<>();
    public List<VillagerCommute> villagerCommutes = new ArrayList<>();

    // Connectivity analysis
    public int numGroups = 0;
    public List<PoiLink> criticalLinks = new ArrayList<>();
    public List<PoiLink> borderlineLinks = new ArrayList<>();
    public List<String> deadEnds = new ArrayList<>();

    // ---- Villages (connected POI groups) ----
    // Each village is one connected component of POIs (within link range). Used for
    // low-zoom aggregation (whole village -> one dot) and the Villages tab.
    public List<Village> villages = new ArrayList<>();
    // Biome-based default names shipped by the server, keyed by village id.
    public Map<Integer, String> defaultVillageNames = new HashMap<>();
    /** Server-assigned authoritative VillageRecord UUID per computed village id.
     *  Clients MUST use this for identity; geometric re-matching picks stale
     *  records (the recurring "Village 3" bug). Refreshed every payload. */
    public Map<Integer, java.util.UUID> villageRecordUuidById = new HashMap<>();
    // Custom user names, keyed by stable village signature (rounded center) and villager UUID.
    public Map<String, String> villageNames = new HashMap<>();
    public Map<UUID, String> villagerNames = new HashMap<>();
    // Custom names for map groups/regions, keyed by stable region UUID. Server
    // ships RegionRecord.name as authoritative; client holds optimistic overrides
    // until the server acks persistence.
    public Map<UUID, String> regionNames = new HashMap<>();
    // Server-owned region definitions (center + radius + name), keyed by UUID.
    public Map<UUID, RegionRecord> regionRecords = new HashMap<>();
    // Server-owned village resources (name + center + radius), keyed by UUID. These are
    // durable named areas, not the per-sync computed villages — villagers and POIs are
    // never locked into them; they just provide stable names + locations for villages.
    public Map<UUID, VillageRecord> villageRecords = new HashMap<>();
    // Currently selected village (id indexes into `villages`), -1 = none / auto.
    public int selectedVillageId = -1;
    /**
     * Map-session anchor: the Town Map block the player right-clicked to open the
     * map. The "current village" is pinned to the village containing/nearest this
     * point for the whole session (requirement: scrolling/panning/syncs must never
     * change which village is shown). Set by the OpenMapPayload handler; cleared
     * only when a new map session opens at a different block.
     */
    public double openAnchorX = 0, openAnchorZ = 0;
    public boolean hasOpenAnchor = false;
    /**
     * Pinned current village, identified by its durable stored-record UUID.
     * NOT the centroid-derived int id: that id drifts as chunks stream in and
     * POI claims churn during load (log 2026-12-10: pins 720→813→844→968 in
     * 3s), which is exactly the reported name-flip. The stored UUID is minted
     * once server-side and never changes for a given village.
     */
    public UUID pinnedVillageUuid = null;
    /** Pinned current village at a place/area (region UUID when pinned by area). */
    public UUID pinnedRegionUuid = null;
    /**
     * True once the anchor has been resolved to a stored village this session.
     * The pin LATCHES: while chunks stream in during load, the anchor's nearest
     * stored record changes 2–3 times (log 2026-12-10 09:54:49: Savanna →
     * Village 2 → torta ville in 3 s); re-pinning on every change is exactly
     * the reported flip. Resolution runs once; afterwards the pin only moves
     * on explicit selection or if the pinned village vanishes (split/merge).
     */
    public boolean anchorLatched = false;
    /**
     * Village-identity settle state (requirement 2026-12-10): NO village name
     * may be shown until identity is SETTLED — the computed village set has
     * been stable across consecutive syncs for a minimum window. Until then
     * the map shows an explicit Loading state and resolves no village at all.
     * This is what makes a wrong intermediate name impossible, rather than
     * merely unlikely: during load, chunks stream in and the village set
     * keeps changing, so the settle clock keeps resetting.
     */
    private String lastVillageSignature = null;
    private int stableVillageBuilds = 0;
    private long villageSignatureFirstSeenMs = 0;

    /** Reset settle tracking for a new map session (called on map open). */
    public void resetVillageIdentitySettle() {
        resetVillageIdentitySettle(anchorLatched && pinnedVillageUuid != null);
    }

    /**
     * Reset settle tracking on map open. {@code keepLatched}: when the same
     * block is re-clicked and identity already latched THIS session, keep the
     * latch and signature — re-opening must be instant, not a fresh 5 s
     * Loading. A load-time wrong name is impossible either way: the latch
     * only ever contains a previously settled village.
     */
    public void resetVillageIdentitySettle(boolean keepLatched) {
        if (keepLatched) return;
        lastVillageSignature = null;
        stableVillageBuilds = 0;
        villageSignatureFirstSeenMs = 0;
    }

    /** True when the computed village set is stable enough to TRUST identity. */
    public boolean isVillageIdentitySettled() {
        if (villages.isEmpty()) return false;
        // Latched fast path: a previously settled village is already trusted;
        // re-opening (or live claim churn afterward) must never force Loading.
        if (anchorLatched && pinnedVillageUuid != null) return true;
        return stableVillageBuilds >= SETTLE_MIN_STABLE_BUILDS
                && villageSignatureFirstSeenMs > 0
                && System.currentTimeMillis() - villageSignatureFirstSeenMs >= SETTLE_MIN_WINDOW_MS;
    }

    /** Number of computed villages in the latest payload (loading UX). */
    public int villageCount() { return villages.size(); }

    /** 0..1 settle progress for the loading card: fraction of the minimum
     *  stability window elapsed under the current signature (capped at 0.5
     *  until a stable rebuild has been seen). 1.0 when settled. */
    public double settleProgress() {
        if (isVillageIdentitySettled()) return 1.0;
        if (villages.isEmpty() || villageSignatureFirstSeenMs <= 0) return 0.0;
        double frac = (System.currentTimeMillis() - villageSignatureFirstSeenMs)
                / (double) SETTLE_MIN_WINDOW_MS;
        frac = Math.max(0.0, Math.min(1.0, frac));
        return stableVillageBuilds >= SETTLE_MIN_STABLE_BUILDS ? frac : frac * 0.5;
    }

    /** Consecutive syncs with an identical village signature required to settle. */
    public static final int SETTLE_MIN_STABLE_BUILDS = 1;
    /** Minimum wall-clock window the same signature must persist before settling. */
    public static final long SETTLE_MIN_WINDOW_MS = 1500L;

    /** Recompute the settle signature from the current village list (called per payload). */
    private void updateVillageSettleState() {
        StringBuilder sig = new StringBuilder();
        for (var v : villages) {
            sig.append(v.id()).append(':').append(v.pois().size())
               .append(':').append(v.beds()).append(',').append(v.jobs()).append(',').append(v.bells())
               .append('@').append(Math.round(v.cx())).append(',').append(Math.round(v.cz())).append(';');
        }
        String s = sig.toString();
        long now = System.currentTimeMillis();
        if (s.equals(lastVillageSignature)) {
            stableVillageBuilds++;
        } else {
            lastVillageSignature = s;
            stableVillageBuilds = 0;
            villageSignatureFirstSeenMs = now;
        }
    }

    private boolean namesLoaded = false;
    // True once a full POI-structure build has been performed; after that, payloads that
    // only move villagers can take the cheap fast path.
    private boolean structureInitialized = false;

    public int totalBeds = 0;
    public int totalJobs = 0;
    public int totalBells = 0;

    public void clear() {
        villagers.clear();
        pois.clear();
        uniquePois.clear();
        poiLinks.clear();
        villagerCommutes.clear();
        numGroups = 0;
        criticalLinks.clear();
        borderlineLinks.clear();
        deadEnds.clear();
        villages.clear();
        defaultVillageNames.clear();
        regionRecords.clear();
        villageRecords.clear();
        selectedVillageId = -1;
        totalBeds = 0;
        totalJobs = 0;
        totalBells = 0;
    }

    /**
     * Apply the server's custom village names. The payload's int-keyed map is the
     * authoritative set of user renames (the server no longer ships biome defaults
     * in it), so entries absent from the payload are dropped — EXCEPT ids with a
     * pending un-acked local rename, which are kept so an in-flight edit can't be
     * reverted by a snapshot that predates it. This also purges stale defaults
     * that older builds persisted into the client-local names file.
     */
    private void applyVillageNames(MapPayload payload) {
        var incoming = payload.villageNames();
        villageNames.keySet().removeIf(k -> {
            try {
                int id = Integer.parseInt(k);
                return !incoming.containsKey(id) && !NameSync.isPendingVillage(id);
            } catch (NumberFormatException e) {
                return true; // non-int keys are legacy junk; server is authoritative
            }
        });
        incoming.forEach((id, name) -> {
            if (!NameSync.isPendingVillage(id)) villageNames.put(String.valueOf(id), name);
        });
    }

    public void set(MapPayload payload) {
        if (payload == null) { clear(); return; }

        // --- Dedupe POIs by position + type (cheap O(n)) ---
        List<MapPayload.PoiRecord> newUnique = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (var p : payload.pois()) {
            String key = p.type() + "@" + Math.round(p.x()) + "@" + Math.round(p.z());
            if (seen.add(key)) newUnique.add(p);
        }

        // Fast path: if the POI structure (type + rounded position, in order) is
        // identical to what we already have, the expensive O(n^2) link + connectivity
        // rebuild is unnecessary — only villager positions changed. This is the common
        // case for streaming updates while the map is open.
        boolean structureChanged = newUnique.size() != uniquePois.size();
        if (!structureChanged) {
            for (int i = 0; i < newUnique.size(); i++) {
                MapPayload.PoiRecord a = newUnique.get(i);
                MapPayload.PoiRecord b = uniquePois.get(i);
                if (!a.type().equals(b.type())
                        || Math.round(a.x()) != Math.round(b.x())
                        || Math.round(a.z()) != Math.round(b.z())) {
                    structureChanged = true;
                    break;
                }
            }
        }

        villagers.clear();
        villagers.addAll(payload.villagers());
        pois.clear();
        pois.addAll(payload.pois());

        if (structureInitialized && !structureChanged) {
            // Fast path: POI structure unchanged — only villager positions moved.
            // Refresh the cheap per-villager data without redoing the O(n^2)
            // POI link + connectivity rebuild.
            villagerCommutes.clear();
            for (var v : payload.villagers()) {
                villagerCommutes.add(new VillagerCommute(v));
            }
            assignVillagers();
            // Server-owned names: server wins so renames by any player propagate to all.
            // Edits the client committed locally but hasn't had acked yet are guarded so
            // the server's snapshot (which may not include them yet) can't revert them.
            applyVillageNames(payload);
            payload.villagerNames().forEach((uuid, name) -> {
                if (!NameSync.isPendingVillager(uuid)) villagerNames.put(uuid, name);
            });
            payload.regionRecords().forEach((id, record) -> {
                if (!NameSync.isPendingRegion(id)) regionNames.put(id, record.name());
            });
            payload.regionRecords().forEach(regionRecords::put);
            payload.villageRecords().forEach((id, rec) -> villageRecords.put(id, rec));
            for (var vr : payload.villages()) {
                if (vr.recordUuid() != null) villageRecordUuidById.put(vr.id(), vr.recordUuid());
            }
            updateVillageSettleState();
            Log.d("[WorldMap][client] payload fast-path: villagers="
                    + payload.villagers().size() + " pois=" + payload.pois().size()
                    + " (connectivity rebuild skipped)");
            return;
        }

        // --- Full rebuild path (POI structure changed, or first ever payload) ---
        clear();
        villagers.addAll(payload.villagers());
        uniquePois.addAll(newUnique);
        structureInitialized = true;

        // Counts
        for (var p : uniquePois) {
            if (p.type().startsWith("bed")) totalBeds++;
            else if (p.type().startsWith("job")) totalJobs++;
            else if (p.type().startsWith("bell")) totalBells++;
        }

        // --- Pre-compute POI pairs within link range (48 blocks) ---
        double linkRange = 48.0;
        for (int i = 0; i < uniquePois.size(); i++) {
            for (int j = i + 1; j < uniquePois.size(); j++) {
                MapPayload.PoiRecord a = uniquePois.get(i);
                MapPayload.PoiRecord b = uniquePois.get(j);
                double d = Math.hypot(a.x() - b.x(), a.z() - b.z());
                if (d <= linkRange) {
                    poiLinks.add(new PoiLink(a, b, d));
                    if (d > 32.0) borderlineLinks.add(new PoiLink(a, b, d));
                }
            }
        }

        // --- Pre-compute villager commute pairs ---
        for (var v : payload.villagers()) {
            villagerCommutes.add(new VillagerCommute(v));
        }

        // --- Server-shipped biome default names + authoritative record UUIDs ---
        defaultVillageNames.clear();
        villageRecordUuidById.clear();
        for (var vr : payload.villages()) {
            defaultVillageNames.put(vr.id(), vr.defaultName());
            if (vr.recordUuid() != null) villageRecordUuidById.put(vr.id(), vr.recordUuid());
        }

        // --- Connectivity analysis (mirrors the HTML village map) ---
        computeConnectivity();

        // Server-owned names: server wins so renames by any player propagate to all.
        // Edits the client committed locally but hasn't had acked yet are guarded so
        // the server's snapshot (which may not include them yet) can't revert them.
        applyVillageNames(payload);
        payload.villagerNames().forEach((uuid, name) -> {
            if (!NameSync.isPendingVillager(uuid)) villagerNames.put(uuid, name);
        });
        payload.regionRecords().forEach((id, record) -> {
            if (!NameSync.isPendingRegion(id)) regionNames.put(id, record.name());
        });
        payload.regionRecords().forEach(regionRecords::put);
        payload.villageRecords().forEach((id, rec) -> villageRecords.put(id, rec));
        updateVillageSettleState();
    }

    private void computeConnectivity() {
        int n = uniquePois.size();
        if (n == 0) {
            numGroups = 0;
            return;
        }
        int[] parent = new int[n];
        for (int i = 0; i < n; i++) parent[i] = i;
        java.util.function.IntUnaryOperator find = i -> {
            int root = i;
            while (parent[root] != root) root = parent[root];
            while (parent[i] != root) {
                int next = parent[i];
                parent[i] = root;
                i = next;
            }
            return root;
        };
        java.util.function.BiConsumer<Integer, Integer> union = (a, b) -> {
            int ra = find.applyAsInt(a), rb = find.applyAsInt(b);
            if (ra != rb) parent[ra] = rb;
        };
        for (var link : poiLinks) {
            int i = uniquePois.indexOf(link.a());
            int j = uniquePois.indexOf(link.b());
            if (i >= 0 && j >= 0) union.accept(i, j);
        }
        Set<Integer> groups = new LinkedHashSet<>();
        for (int i = 0; i < n; i++) groups.add(find.applyAsInt(i));
        numGroups = groups.size();

        // ---- Build villages (connected POI components) ----
        // Map root -> list of member POI indices, preserving insertion order.
        Map<Integer, List<Integer>> membersByRoot = new HashMap<>();
        for (int i = 0; i < n; i++) {
            int root = find.applyAsInt(i);
            membersByRoot.computeIfAbsent(root, k -> new ArrayList<>()).add(i);
        }
        villages.clear();
        for (var rootEntry : membersByRoot.entrySet()) {
            List<Integer> idxs = rootEntry.getValue();
            double sx = 0, sz = 0;
            int beds = 0, jobs = 0, bells = 0;
            List<MapPayload.PoiRecord> pois = new ArrayList<>();
            for (int i : idxs) {
                MapPayload.PoiRecord p = uniquePois.get(i);
                sx += p.x(); sz += p.z();
                pois.add(p);
                if (p.type().startsWith("bed")) beds++;
                else if (p.type().startsWith("job")) jobs++;
                else if (p.type().startsWith("bell")) bells++;
            }
            double cx = sx / idxs.size();
            double cz = sz / idxs.size();
            double radius = 0;
            for (int i : idxs) {
                MapPayload.PoiRecord p = uniquePois.get(i);
                radius = Math.max(radius, Math.hypot(p.x() - cx, p.z() - cz));
            }
            radius = Math.max(radius + 8, 24); // padding + minimum radius
            // Deterministic id from center only — matches server (VillageComputer) so
            // server-shipped names line up with locally computed villages.
            int id = villageId(cx, cz);
            String defName = defaultVillageNames.get(id);
            villages.add(new Village(id, null, cx, cz, radius, pois, new ArrayList<>(), beds, jobs, bells, defName));
        }

        // ---- Deterministic order (matches VillageComputer) ----
        // membersByRoot is a HashMap: iteration order varies between rebuilds,
        // which silently re-pointed every index-based consumer (header, dots,
        // naming target) at a different village. Sort by the stable center id.
        villages.sort(Comparator.comparingInt(Village::id)
                .thenComparingDouble(Village::cx)
                .thenComparingDouble(Village::cz));

        // ---- Assign villagers to villages ----
        assignVillagers();

        if (!namesLoaded) { loadNames(); namesLoaded = true; }

        Log.d("[WorldMap][villages] numGroups=" + numGroups + " villages=" + villages.size()
                + " pois=" + uniquePois.size()
                + (villages.isEmpty() ? "" : " first[" + villages.get(0).pois().size() + " POI @" + Math.round(villages.get(0).cx()) + "," + Math.round(villages.get(0).cz()) + "]"));

        // Degree of each node (for dead ends)
        int[] deg = new int[n];
        for (var link : poiLinks) {
            int i = uniquePois.indexOf(link.a());
            int j = uniquePois.indexOf(link.b());
            if (i >= 0) deg[i]++;
            if (j >= 0) deg[j]++;
        }
        deadEnds.clear();
        for (int i = 0; i < n; i++) {
            if (deg[i] == 1) deadEnds.add(uniquePois.get(i).type() + " " + Math.round(uniquePois.get(i).x()) + "," + Math.round(uniquePois.get(i).z()));
        }

        // Critical links: removing one increases group count
        criticalLinks.clear();
        for (int skip = 0; skip < poiLinks.size(); skip++) {
            int[] p2 = new int[n];
            for (int i = 0; i < n; i++) p2[i] = i;
            java.util.function.IntUnaryOperator f2 = x -> {
                int r = x;
                while (p2[r] != r) r = p2[r];
                while (p2[x] != r) { int nx = p2[x]; p2[x] = r; x = nx; }
                return r;
            };
            java.util.function.BiConsumer<Integer, Integer> u2 = (a, b) -> {
                int ra = f2.applyAsInt(a), rb = f2.applyAsInt(b);
                if (ra != rb) p2[ra] = rb;
            };
            for (int k = 0; k < poiLinks.size(); k++) {
                if (k == skip) continue;
                var lk = poiLinks.get(k);
                int i = uniquePois.indexOf(lk.a());
                int j = uniquePois.indexOf(lk.b());
                if (i >= 0 && j >= 0) u2.accept(i, j);
            }
            Set<Integer> g2 = new LinkedHashSet<>();
            for (int i = 0; i < n; i++) g2.add(f2.applyAsInt(i));
            if (g2.size() > numGroups) criticalLinks.add(poiLinks.get(skip));
        }
    }

    /** (Re)assign each villager to its nearest/containing village. Cheap O(villagers × villages). */
    private void assignVillagers() {
        for (var vil : villages) vil.villagers().clear();
        for (var v : villagers) {
            boolean assigned = false;
            for (var vil : villages) {
                boolean nearBed = v.bedX() != null && Math.hypot(v.bedX() - vil.cx(), v.bedZ() - vil.cz()) <= vil.radius();
                boolean nearJob = v.jobX() != null && Math.hypot(v.jobX() - vil.cx(), v.jobZ() - vil.cz()) <= vil.radius();
                if (nearBed || nearJob) {
                    vil.villagers().add(v);
                    assigned = true;
                    break;
                }
            }
            if (!assigned && !villages.isEmpty()) {
                // Fall back to nearest village center.
                Village nearest = null;
                double bestD = Double.MAX_VALUE;
                for (var vil : villages) {
                    double d = Math.hypot(v.x() - vil.cx(), v.z() - vil.cz());
                    if (d < bestD) { bestD = d; nearest = vil; }
                }
                if (nearest != null) nearest.villagers().add(v);
            }
        }
    }

    /** A pre-computed link between two POIs within range. */
    public record PoiLink(MapPayload.PoiRecord a, MapPayload.PoiRecord b, double dist) {}

    /** A pre-computed villager commute (villager + optional bed/jobsite endpoints). */
    public record VillagerCommute(
            MapPayload.VillagerRecord villager,
            Double bedX, Double bedZ,
            Double jobX, Double jobZ
    ) {
        public VillagerCommute(MapPayload.VillagerRecord v) {
            this(v, v.bedX(), v.bedZ(), v.jobX(), v.jobZ());
        }
    }

    // ---- Village (connected POI component) ----
    /** One connected village/group of POIs, computed from link connectivity. */
    public record Village(
            int id,                // stable id (rounded center hash, unique per component)
            String name,           // user-set name or null -> "Village N"
            double cx, double cz,  // center of member POIs
            double radius,         // max distance from center to a member POI (+ padding)
            List<MapPayload.PoiRecord> pois,   // member POIs
            List<MapPayload.VillagerRecord> villagers, // villagers assigned here
            int beds, int jobs, int bells,
            String defaultName       // biome-based default (e.g. "Savanna Village")
    ) {}

    /** Stable village id from its center position (so names persist across payloads). */
    private static int villageId(double cx, double cz) {
        int ix = (int) Math.round(cx / 16);
        int iz = (int) Math.round(cz / 16);
        return 31 * ix + iz;
    }

    /**
     * The stored VillageRecord (durable, UUID-keyed) a computed village belongs
     * to: nearest stored center within max(stored radius, computed radius) of
     * the computed center — the same matching the server gatherer uses, so
     * client and server agree on identity. Null if none matches.
     */
    public VillageRecord storedRecordFor(Village v) {
        // Authoritative server assignment wins — geometric re-matching on the
        // client is what kept resurrecting stale records ("Village 3").
        java.util.UUID assigned = villageRecordUuidById.get(v.id());
        if (assigned != null) {
            VillageRecord rec = villageRecords.get(assigned);
            if (rec != null) return rec;
        }
        VillageRecord best = null;
        double bestD = Double.MAX_VALUE;
        for (var rec : villageRecords.values()) {
            double d = Math.hypot(rec.centerX() - v.cx(), rec.centerZ() - v.cz());
            double eff = Math.max(rec.radius(), v.radius());
            if (d <= eff && d < bestD) { bestD = d; best = rec; }
        }
        return best;
    }

    /**
     * Resolve the map's CURRENT village (requirement: anchored to the Town Map
     * block the map was opened from, stable for the whole session).
     *
     * <p>Identity is the durable stored-record UUID — never the centroid-derived
     * int id, which drifts while chunks stream in during load (the 2026-12-10
     * flip: pins 720→813→844→968 in 3 s). Resolution order:
     * <ol>
     *   <li>The village whose stored record matches the pinned UUID.</li>
     *   <li>The village whose stored record matches the pinned region UUID's
     *       area (explicit region pin).</li>
     *   <li>The village whose stored record CONTAINS the anchor point, else
     *       nearest stored record to the anchor.</li>
     *   <li>Containing/nearest computed village to the anchor (pre-first-sync
     *       or records absent).</li>
     * </ol>
     * Pure w.r.t. the lists: returns the village; the caller stores the pin.
     */
    public Village resolveCurrentVillage(List<Village> villages, UUID pinnedVillageUuid,
                                         UUID pinnedRegionUuid, double anchorX, double anchorZ) {
        if (villages == null || villages.isEmpty()) return null;
        // 1) Pinned stored village. After a split, TWO computed villages may map
        // to the pinned record (durable parent + transient fragment share the
        // parent name, distinct UUIDs) — or several fragments may geometrically
        // match the same record. Prefer the fragment CONTAINING the anchor;
        // the name is the same either way, but the Villagers tab must list the
        // fragment the block actually sits in.
        if (pinnedVillageUuid != null) {
            Village firstMatch = null;
            for (var v : villages) {
                var rec = storedRecordFor(v);
                if (rec != null && pinnedVillageUuid.equals(rec.id())) {
                    if (Math.hypot(v.cx() - anchorX, v.cz() - anchorZ) <= v.radius()) return v;
                    if (firstMatch == null) firstMatch = v;
                }
            }
            if (firstMatch != null) return firstMatch;
        }
        // 2) Pinned region/area: village whose stored record is nearest the region center.
        if (pinnedRegionUuid != null) {
            var region = regionRecords.get(pinnedRegionUuid);
            if (region != null) {
                Village best = null;
                double bestD = Double.MAX_VALUE;
                for (var v : villages) {
                    double d = Math.hypot(v.cx() - region.centerX(), v.cz() - region.centerZ());
                    if (d < bestD) { bestD = d; best = v; }
                }
                if (best != null) return best;
            }
        }
        // 3) Stored record containing / nearest the anchor.
        VillageRecord bestRec = null;
        double bestRecD = Double.MAX_VALUE;
        for (var rec : villageRecords.values()) {
            double d = Math.hypot(rec.centerX() - anchorX, rec.centerZ() - anchorZ);
            if (d <= rec.radius()) { bestRec = rec; bestRecD = d; break; }
            if (d < bestRecD) { bestRecD = d; bestRec = rec; }
        }
        if (bestRec != null) {
            Village firstMatch = null;
            for (var v : villages) {
                var rec = storedRecordFor(v);
                if (rec != null && bestRec.id().equals(rec.id())) {
                    if (Math.hypot(v.cx() - anchorX, v.cz() - anchorZ) <= v.radius()) return v;
                    if (firstMatch == null) firstMatch = v;
                }
            }
            if (firstMatch != null) return firstMatch;
        }
        // 4) Computed containing / nearest to anchor.
        Village nearest = null;
        double bestD = Double.MAX_VALUE;
        for (var v : villages) {
            double d = Math.hypot(v.cx() - anchorX, v.cz() - anchorZ);
            if (d <= v.radius()) return v;
            if (d < bestD) { bestD = d; nearest = v; }
        }
        return nearest;
    }

    /** Resolved display name for a village. Precedence: user custom name (int-keyed,
     *  set via the rename UI and confirmed by the server) → stored village resource
     *  name → biome default → "Village N". The custom name wins over the stored record
     *  so a rename can never be shadowed by a stale record name; the server keeps the
     *  two in sync on rename, and the stored record is the fallback that survives
     *  computed-id churn from POI connectivity changes. */
    public String villageName(Village v) {
        String custom = villageNames.get(String.valueOf(v.id()));
        if (custom != null && !custom.isEmpty()) return custom;
        // Stored record via the AUTHORITATIVE server assignment (storedRecordFor);
        // a private geometric loop here previously resurrected stale records.
        VillageRecord nearest = storedRecordFor(v);
        if (nearest != null && nearest.name() != null && !nearest.name().isEmpty()) {
            return nearest.name();
        }
        if (v.defaultName != null && !v.defaultName.isEmpty()) return v.defaultName;
        return "Village " + (v.id() + 1);
    }

    /** Resolved display name for a villager (custom name, else profession + level). */
    public String villagerName(MapPayload.VillagerRecord v) {
        String custom = villagerNames.get(v.uuid());
        if (custom != null && !custom.isEmpty()) return custom;
        return v.profession() + " (L" + v.level() + ")";
    }

    /** Persist custom names to a properties file in the fabric config dir. */
    private Path namesPath() {
        try {
            return FabricLoader.getInstance().getConfigDir()
                    .resolve("bens-villagers")
                    .resolve("names.properties");
        } catch (Throwable t) {
            return null; // FabricLoader unavailable (e.g. unit tests) — names just won't persist
        }
    }

    public void loadNames() {
        Path path = namesPath();
        if (path == null) return;
        try {
            if (!Files.isRegularFile(path)) return;
            try (BufferedReader r = Files.newBufferedReader(path)) {
                String line;
                while ((line = r.readLine()) != null) {
                    line = line.trim();
                    if (line.isEmpty() || line.startsWith("#")) continue;
                    int eq = line.indexOf('=');
                    if (eq < 0) continue;
                    String key = line.substring(0, eq);
                    String value = line.substring(eq + 1);
                    if (key.startsWith("village.")) villageNames.put(key.substring(8), value);
                    else if (key.startsWith("villager.")) villagerNames.put(UUID.fromString(key.substring(9)), value);
                    else if (key.startsWith("region.")) {
                        // key = region.<uuid>.name | .cx | .cz | .radius
                        String rest = key.substring(7);
                        int dot = rest.indexOf('.');
                        if (dot < 0) continue;
                        String uuidStr = rest.substring(0, dot);
                        String field = rest.substring(dot + 1);
                        try {
                            UUID id = UUID.fromString(uuidStr);
                            if (field.equals("name")) regionNames.put(id, value);
                        } catch (IllegalArgumentException ignored) {}
                    }
                }
            }
        } catch (IOException | IllegalArgumentException ignored) {
            // Best-effort; names just default.
        }
    }

    public void saveNames() {
        Path path = namesPath();
        if (path == null) return;
        try {
            Files.createDirectories(path.getParent());
            try (BufferedWriter w = Files.newBufferedWriter(path)) {
                w.write("# bens-villagers custom village/villager/cluster names\n");
                for (var e : villageNames.entrySet()) w.write("village." + e.getKey() + "=" + e.getValue() + "\n");
                for (var e : villagerNames.entrySet()) w.write("villager." + e.getKey() + "=" + e.getValue() + "\n");
                for (var e : regionNames.entrySet()) w.write("region." + e.getKey() + ".name=" + e.getValue() + "\n");
            }
        } catch (IOException ignored) {}
    }

    public void setVillageName(int id, String name) {
        if (name == null || name.isEmpty()) villageNames.remove(String.valueOf(id));
        else villageNames.put(String.valueOf(id), name);
        saveNames();
    }

    public void setVillagerName(UUID uuid, String name) {
        if (name == null || name.isEmpty()) villagerNames.remove(uuid);
        else villagerNames.put(uuid, name);
        saveNames();
    }

    /** Resolved display name for a region/group (client custom override, else server-default name). */
    public String regionName(UUID id, String defaultName) {
        String custom = regionNames.get(id);
        if (custom != null && !custom.isEmpty()) return custom;
        return defaultName;
    }

    /** True if this region/group has a user-set custom name (pending or persisted). */
    public boolean hasRegion(UUID id) {
        String custom = regionNames.get(id);
        return custom != null && !custom.isEmpty();
    }

    /** Optimistically set a region name client-side; persisted to server via NameChange-style flow. */
    public void setRegionName(UUID id, String name) {
        if (name == null || name.isEmpty()) regionNames.remove(id);
        else regionNames.put(id, name);
        saveNames();
    }
}