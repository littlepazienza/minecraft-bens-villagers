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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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

    /**
     * Server-side settle state (2026-12-13): persistent identity changes —
     * creating durable records, deleting absorbed records — are only allowed
     * once the computed village set is STABLE (same signature across
     * consecutive syncs for a minimum window). While chunks stream in at
     * load, the village set changes every sync; acting then is how a phantom
     * "Savanna Village" record got persisted and the real torta ville record
     * stale-GC'd in the same load. Gatherer instances are per-call, so this
     * state lives in static fields keyed by store identity.
     */
    private static String lastVillageSetSignature = null;
    private static int stableVillageSetBuilds = 0;
    private static long villageSetFirstSeenMs = 0;
    private static final int SETTLE_STABLE_BUILDS = 2;
    private static final long SETTLE_WINDOW_MS = 3000L;
    /** Provisional (transient) records for not-yet-settled new villages, by signature. */
    private static final Map<String, VillageRecord> pendingProvisionals = new HashMap<>();

    private static boolean villageSetSettled(List<VillageComputer.Village> vills) {
        StringBuilder sig = new StringBuilder();
        for (var v : vills) {
            sig.append(v.id()).append(':').append(v.pois().size())
               .append('@').append(Math.round(v.cx())).append(',').append(Math.round(v.cz())).append(';');
        }
        String s = sig.toString();
        long now = System.currentTimeMillis();
        if (s.equals(lastVillageSetSignature)) {
            stableVillageSetBuilds++;
        } else {
            lastVillageSetSignature = s;
            stableVillageSetBuilds = 0;
            villageSetFirstSeenMs = now;
        }
        return stableVillageSetBuilds >= SETTLE_STABLE_BUILDS
                && villageSetFirstSeenMs > 0
                && now - villageSetFirstSeenMs >= SETTLE_WINDOW_MS;
    }

    /** Max blocks from a POI to a region center to assign it to that region. */
    private static final double REGION_ASSIGN_RANGE = 64.0;

    public ServerMapGatherer(ServerLevel world, VillageStore names, Map<Integer, String> biomeNameCache) {
        this.world = world;
        this.names = names;
        this.biomeNameCache = biomeNameCache;
    }

    public MapPayload buildPayload() {
        List<MapPayload.PoiRecord> pois = new ArrayList<>();
        Set<Settlement.Spot> claims = new HashSet<>();
        List<Villager> villagers = new ArrayList<>();
        world.getEntities(EntityTypeTest.forClass(Villager.class), e -> true, villagers);

        List<MapPayload.VillagerRecord> records = new ArrayList<>();
        Map<UUID, String> nameTags = new HashMap<>();
        for (Villager villager : villagers) {
            if (villager.getCustomName() != null) {
                nameTags.put(villager.getUUID(), villager.getCustomName().getString());
            }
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
                claims.add(new Settlement.Spot(bp.getX(), bp.getY(), bp.getZ(), true));
            }
            Optional<GlobalPos> job = brain.getMemory(MemoryModuleType.JOB_SITE);
            if (job.isPresent()) {
                BlockPos jp = job.get().pos();
                jobX = (double) jp.getX(); jobY = (double) jp.getY(); jobZ = (double) jp.getZ();
                pois.add(new MapPayload.PoiRecord("jobsite", jp.getX(), jp.getZ(), 1));
                claims.add(new Settlement.Spot(jp.getX(), jp.getY(), jp.getZ(), false));
            }
            Optional<GlobalPos> meeting = brain.getMemory(MemoryModuleType.MEETING_POINT);
            if (meeting.isPresent()) {
                BlockPos mp = meeting.get().pos();
                bellX = (double) mp.getX(); bellY = (double) mp.getY(); bellZ = (double) mp.getZ();
                pois.add(new MapPayload.PoiRecord("bell", mp.getX(), mp.getZ(), 1));
                claims.add(new Settlement.Spot(mp.getX(), mp.getY(), mp.getZ(), false));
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
        // Nothing deep under a village, such as a trial chamber's beds and barrels, is part of it.
        Set<String> inTown = new HashSet<>();
        for (Settlement.Spot spot : Settlement.withoutDepths(claims)) inTown.add(spot.x() + "," + spot.z());
        dedupedPois.values().removeIf(p -> !inTown.contains((int) p.x() + "," + (int) p.z()));
        pois = new ArrayList<>(dedupedPois.values());

        // ---- Server-maintained regions (groups) ----
        // Regions are durable, UUID-keyed groupings maintained by the server.
        // Each POI is assigned to the nearest region center within range; POIs
        // farther than REGION_ASSIGN_RANGE from every region spawn a new region
        // with a fresh UUID, except where a player deleted or moved one away. Regions are never auto-removed or auto-moved — only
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
            if (nearest == null && !names.isCleared(p.x(), p.z(), REGION_ASSIGN_RANGE)) {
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
        List<VillageComputer.Village> vills = VillageComputer.compute(pois, records, /*claimedOnly=*/ true);
        Map<UUID, String> villagerNames = new HashMap<>();
        Map<UUID, Integer> villagerVillage = new HashMap<>();
        List<MapPayload.VillageRecord> villageRecords = new ArrayList<>();
        for (var v : vills) {
            // Biome default name is computed once per village id (the cache lives on
            // the server) instead of re-reading world biomes every sync.
            String defaultName = biomeNameCache.computeIfAbsent(v.id(), k -> biomeDefaultName(v.cx(), v.cz()));
            // VillageRecord summary is BUILT AFTER lineage resolution (below),
            // which assigns the authoritative record UUID per computed village.
            for (var vil : v.villagers()) {
                String vn = names.villagerName(vil.uuid());
                if (vn == null) vn = nameTags.get(vil.uuid());
                villagerNames.put(vil.uuid(), vn == null ? vil.profession() + " (L" + vil.level() + ")" : vn);
                villagerVillage.put(vil.uuid(), v.id());
            }
        }

        Map<UUID, RegionRecord> regionRecords = new HashMap<>();
        for (var reg : regions) {
            regionRecords.put(reg.id(), reg);
        }

        // ---- Server-owned village resources (durable, UUID-keyed named villages) ----
        // Identity is by POI LINEAGE, not geometry (2026-12-12 requirements):
        // every POI remembers the village that last owned it. A computed village
        // inherits the majority-vote lineage record of its POIs, so:
        //  - SPLIT: both fragments inherit the PARENT record's name (one keeps
        //    the durable record; the other gets a TRANSIENT fragment record
        //    with the same name — never persisted, so a remerge leaves no
        //    trace in the file and no phantom "Savanna Village"/"Village 3").
        //  - MERGE: the bigger village's record survives; the smaller one's
        //    durable record (if any) is DELETED from the file, transient
        //    fragments are dropped. This is why a remerged village correctly
        //    reappears under the parent name with no user action.
        // Geometry is only the bootstrap fallback (first sighting after a
        // restart, or a genuinely new village area) — and a NEW durable record
        // is only created for a village with NO lineage at all.
        List<VillageRecord> resolvedRecords = resolveVillages(vills, villageSetSettled(vills));
        // Ship durable + transient-fragment records so clients resolve identity
        // the same way the server does (fragments carry the parent name).
        Map<UUID, VillageRecord> villageRecordMap = new HashMap<>();
        for (var rec : names.allVillagesAndFragments()) {
            villageRecordMap.put(rec.id(), rec);
        }

        // Build per-village summaries NOW, with the authoritative record UUID
        // from lineage resolution (clients must not re-derive identity geometrically).
        for (int i = 0; i < vills.size(); i++) {
            var v = vills.get(i);
            String defaultName = biomeNameCache.computeIfAbsent(v.id(), k -> biomeDefaultName(v.cx(), v.cz()));
            villageRecords.add(new MapPayload.VillageRecord(
                    v.id(), v.cx(), v.cz(), v.radius(), v.beds(), v.jobs(), v.bells(),
                    v.pois().size(), v.villagers().size(), defaultName, resolvedRecords.get(i).id()));
        }

        return new MapPayload(records, pois, villageRecords, customNames(vills, resolvedRecords), villagerNames, villagerVillage,
                Map.<String, String>of(), regionRecords, villageRecordMap);
    }

    /**
     * Names players gave, by computed id; biome defaults travel in VillageRecord.defaultName instead.
     * An id only stands for a village's position, so a name stored under it may have been given to
     * another village that was once centered there. The matched record's name is the right one,
     * unless that is still an automatic name waiting to be replaced.
     */
    Map<Integer, String> customNames(List<VillageComputer.Village> vills, List<VillageRecord> records) {
        Map<Integer, String> out = new HashMap<>();
        for (int i = 0; i < vills.size(); i++) {
            String stored = names.villageName(vills.get(i).id());
            if (stored == null || stored.isEmpty()) continue;
            VillageRecord record = records.get(i);
            boolean waiting = !names.isTransientVillage(record.id()) && isAutoVillageName(record.name());
            out.put(vills.get(i).id(), waiting ? stored : record.name());
        }
        return out;
    }

    /**
     * Matches every computed village to its record, handling splits and merges as described in
     * {@link #buildPayload}. Returns the records in the order of the villages.
     *
     * @param settled whether the set of villages has been stable; until then nothing is saved or deleted
     */
    List<VillageRecord> resolveVillages(List<VillageComputer.Village> vills, boolean settled) {
        List<VillageRecord> storedVillages = new ArrayList<>(names.allVillages());
        List<VillageRecord> matchSnapshot = new ArrayList<>(names.allVillagesAndFragments());
        int nextVillageNum = storedVillages.size() + 1;

        // Pass 1: resolve each computed village to a record UUID.
        // votes: computed village index -> (record UUID -> POI votes)
        List<Map<UUID, Integer>> votes = new ArrayList<>();
        Map<UUID, Integer> recordVotesGlobal = new HashMap<>();
        for (var vil : vills) {
            Map<UUID, Integer> v = new HashMap<>();
            for (var p : vil.pois()) {
                UUID owner = names.villageForPoi(VillageStore.poiKey(p.type(), p.x(), p.z()));
                if (owner != null) {
                    v.merge(owner, 1, Integer::sum);
                    recordVotesGlobal.merge(owner, 1, Integer::sum);
                }
            }
            votes.add(v);
        }
        // Each record is claimed (durably) by the computed village with the most
        // votes for it; losers become transient fragments inheriting its name.
        Map<UUID, Integer> recordWinner = new HashMap<>(); // recordUuid -> village index
        for (int i = 0; i < vills.size(); i++) {
            for (var e : votes.get(i).entrySet()) {
                Integer cur = recordWinner.get(e.getKey());
                if (cur == null || e.getValue() > votes.get(cur).getOrDefault(e.getKey(), 0)) {
                    recordWinner.put(e.getKey(), i);
                }
            }
        }

        java.util.Set<UUID> claimedRecords = new java.util.HashSet<>();
        List<VillageRecord> resolvedRecords = new ArrayList<>(); // parallel to vills
        for (int i = 0; i < vills.size(); i++) {
            var vil = vills.get(i);
            VillageRecord resolved = null;
            // (1) Lineage majority vote.
            Map<UUID, Integer> v = votes.get(i);
            if (!v.isEmpty()) {
                UUID bestOwner = null;
                int bestVotes = -1;
                for (var e : v.entrySet()) {
                    if (e.getValue() > bestVotes) { bestVotes = e.getValue(); bestOwner = e.getKey(); }
                }
                VillageRecord parent = names.villageRecordAny(bestOwner);
                if (parent != null) {
                    // Winner test FIRST, before any claimed check: villages are
                    // processed in list order, so a loser processed before the
                    // winner would otherwise find the parent "unclaimed" and
                    // steal it as a fallback — both halves then resolve to the
                    // same durable record and display its name twice (bug seen
                    // 2026-12-13: two "torta ville (2)" halves, no fragment).
                    if (recordWinner.getOrDefault(bestOwner, -1) == i && !names.isTransientVillage(bestOwner)) {
                        resolved = parent; // durable winner keeps the record
                    } else if (names.isTransientVillage(bestOwner)) {
                        // Fragment of a fragment: keep following the same transient
                        // record while it still exists (stable split identity).
                        resolved = parent;
                    } else if (!names.isTransientVillage(bestOwner)) {
                        // Loser half of a split: ALWAYS a directional transient
                        // fragment, regardless of processing order.
                        // Split fragment: TRANSIENT record DERIVED from the parent
                        // name but UNIQUE (requirement: two villages can never
                        // share a name). Directional suffix vs parent center,
                        // e.g. "torta ville · West"; uniquified against all
                        // records. Reuse an existing fragment for this village's
                        // POIs so its UUID/name stay stable across syncs.
                        VillageRecord frag = findFragmentFor(names, parent, vil);
                        if (frag == null) {
                            String fragName = names.uniqueVillageName(
                                    parent.name() + " · " + directionSuffix(
                                            vil.cx() - parent.centerX(), vil.cz() - parent.centerZ()),
                                    null);
                            frag = new VillageRecord(UUID.randomUUID(), fragName,
                                    vil.cx(), vil.cz(), vil.radius());
                            names.setTransientVillage(frag);
                            Log.event("VILLAGE split fragment (transient, not persisted) id=" + frag.id()
                                    + " name='" + fragName + "' parent='" + parent.name() + "' @ "
                                    + Math.round(vil.cx()) + "," + Math.round(vil.cz()));
                        }
                        resolved = frag;
                    }
                }
            }
            // (2) Geometric bootstrap (first sighting after a restart, or a
            // genuinely new area). Criterion is DISK OVERLAP between the
            // computed village disc and the stored disc — the old
            // center-within-max(radius) test near-missed at load (400,595 vs
            // stored center 89 blocks away with 83-block effective radius)
            // and minted a phantom. Overlap is the correct "same place" test
            // for two discs describing one village at different load stages.
            if (resolved == null) {
                // Name match beats geometry: this computed village's int-keyed
                // custom name identifies its record exactly. Without this, a
                // load-time fragment nearest a NEIGHBORING record steals that
                // record and heals its name onto it (2026-12-13: the merged
                // torta ville village latched onto the "Village 3" record
                // because a partial fragment at 484,611 overlapped it most).
                String customName = names.villageName(vil.id());
                if (customName != null && !customName.isEmpty()) {
                    for (var rec : matchSnapshot) {
                        if (!claimedRecords.contains(rec.id())
                                && !names.isTransientVillage(rec.id())
                                && customName.equalsIgnoreCase(rec.name())) {
                            resolved = rec;
                            Log.event("VILLAGE bootstrap name-match id=" + rec.id()
                                    + " name='" + rec.name() + "' for village at center="
                                    + Math.round(vil.cx()) + "," + Math.round(vil.cz()));
                            break;
                        }
                    }
                }
            }
            if (resolved == null) {
                VillageRecord nearest = null;
                double bestOverlap = 0;
                for (var rec : matchSnapshot) {
                    if (claimedRecords.contains(rec.id())) continue;
                    double d = Math.hypot(vil.cx() - rec.centerX(), vil.cz() - rec.centerZ());
                    double overlap = vil.radius() + rec.radius() - d;
                    if (overlap > 0 && overlap > bestOverlap) { bestOverlap = overlap; nearest = rec; }
                }
                if (nearest != null && !names.isTransientVillage(nearest.id())) {
                    resolved = nearest;
                } else {
                    // No lineage, no overlapping record: genuinely new village.
                    // PROVISIONAL (transient) until the village set settles;
                    // only then is it persisted durably. A load-time partial
                    // fragment therefore can never write a phantom record.
                    String sigKey = vil.id() + "@" + Math.round(vil.cx()) + "," + Math.round(vil.cz());
                    VillageRecord prov = pendingProvisionals.get(sigKey);
                    if (prov == null) {
                        String custom = names.villageName(vil.id());
                        String displayName = custom != null && !custom.isEmpty() ? custom
                                : biomeNameCache.computeIfAbsent(vil.id(),
                                        k -> biomeDefaultName(vil.cx(), vil.cz()));
                        if (displayName == null || displayName.isEmpty()) {
                            displayName = VillageRecord.defaultName(nextVillageNum++);
                        }
                        displayName = names.uniqueVillageName(displayName, null);
                        prov = new VillageRecord(UUID.randomUUID(), displayName,
                                vil.cx(), vil.cz(), vil.radius());
                        pendingProvisionals.put(sigKey, prov);
                        names.setTransientVillage(prov);
                    }
                    resolved = prov;
                    if (settled) {
                        // Stable at last: promote provisional -> durable.
                        pendingProvisionals.remove(sigKey);
                        names.dropTransientVillage(prov.id());
                        names.setVillage(resolved);
                        storedVillages.add(resolved);
                        matchSnapshot.add(resolved);
                        Log.event("VILLAGE created (settled) id=" + resolved.id()
                                + " name='" + resolved.name() + "' center=" + Math.round(vil.cx())
                                + "," + Math.round(vil.cz()) + " radius=" + resolved.radius());
                    }
                }
            }
            // A new village's POIs point at its provisional record after the first sync, so the
            // lineage vote finds it before the bootstrap above can promote it. Without this the
            // village stays provisional for good and gets a new UUID whenever its center moves.
            if (settled && names.isTransientVillage(resolved.id())) {
                UUID provisional = resolved.id();
                if (pendingProvisionals.values().removeIf(r -> r.id().equals(provisional))) {
                    names.dropTransientVillage(provisional);
                    names.setVillage(resolved);
                    storedVillages.add(resolved);
                    matchSnapshot.add(resolved);
                    Log.event("VILLAGE created (settled) id=" + resolved.id()
                            + " name='" + resolved.name() + "' center=" + Math.round(vil.cx())
                            + "," + Math.round(vil.cz()) + " radius=" + resolved.radius());
                }
            }
            claimedRecords.add(resolved.id());
            resolvedRecords.add(resolved);
        }

        // Pass 2: merge absorption + stale transient cleanup.
        // A durable record that received NO winning village this sync but whose
        // POIs were absorbed by a bigger village is deleted from the file
        // (requirement: bigger absorbs smaller; only the smaller's saved
        // fields are deleted). Transient fragments with no village are dropped.
        java.util.Set<UUID> resolvedIds = new java.util.HashSet<>();
        for (var r : resolvedRecords) resolvedIds.add(r.id());
        // Prune provisionals whose village vanished during load drift.
        {
            java.util.Set<String> liveKeys = new java.util.HashSet<>();
            for (var vil : vills) {
                liveKeys.add(vil.id() + "@" + Math.round(vil.cx()) + "," + Math.round(vil.cz()));
            }
            var it = pendingProvisionals.entrySet().iterator();
            while (it.hasNext()) {
                var e = it.next();
                if (!liveKeys.contains(e.getKey())) {
                    names.dropTransientVillage(e.getValue().id());
                    it.remove();
                }
            }
        }
        for (var rec : matchSnapshot) {
            if (resolvedIds.contains(rec.id())) continue;
            if (names.isTransientVillage(rec.id())) {
                names.dropTransientVillage(rec.id());
                continue;
            }
            // ABSORPTION only, and only when settled: the record's POIs voted
            // but it lost to a bigger village, AND the village set is stable.
            // Absence alone NEVER deletes — that stale-GC is what deleted the
            // real torta ville record during load (2026-12-13). Records for
            // areas whose chunks haven't loaded are indistinguishable from
            // orphans; only positive absorption evidence may delete.
            boolean absorbed = settled && recordVotesGlobal.getOrDefault(rec.id(), 0) > 0;
            if (absorbed) {
                names.deleteVillageRecord(rec.id());
                storedVillages.removeIf(r -> r.id().equals(rec.id()));
                Log.event("VILLAGE absorbed (merged) id=" + rec.id() + " name='" + rec.name()
                        + "' -> record deleted from file");
            }
        }

        // Pass 3: heal/refresh durable resolved records (name from int custom
        // when record carries an auto name; recomputed center/radius).
        // Transient fragments refresh in memory only (never persisted).
        for (int i = 0; i < vills.size(); i++) {
            var vil = vills.get(i);
            VillageRecord nearest = resolvedRecords.get(i);
            boolean transientFrag = names.isTransientVillage(nearest.id());
            String custom = names.villageName(vil.id());
            String healedName = nearest.name();
            if (!transientFrag && custom != null && !custom.isEmpty()
                    && isAutoVillageName(nearest.name()) && !custom.equals(nearest.name())
                    && !nameOwnedByOther(storedVillages, custom, nearest.id())) {
                healedName = custom;
            }
            // Even a directly-resolved record must never heal INTO a name
            // another durable record owns (that is how "Village 3" became
            // "torta ville (2)" at load on 2026-12-13).
            if (!transientFrag && nameOwnedByOther(storedVillages, healedName, nearest.id())) {
                Log.event("VILLAGE heal suppressed name collision name='" + healedName
                        + "' for record " + nearest.id() + " (owned by another record)");
                healedName = nearest.name();
            }
            boolean centerMoved = Math.hypot(vil.cx() - nearest.centerX(),
                    vil.cz() - nearest.centerZ()) > 4.0;
            boolean radiusChanged = Math.abs(vil.radius() - nearest.radius()) > 4.0;
            if (!healedName.equals(nearest.name()) || centerMoved || radiusChanged) {
                VillageRecord healed = new VillageRecord(nearest.id(), healedName,
                        centerMoved ? vil.cx() : nearest.centerX(),
                        centerMoved ? vil.cz() : nearest.centerZ(),
                        radiusChanged ? vil.radius() : nearest.radius());
                if (transientFrag || !settled) {
                    // Unsettled (load in progress): refresh in memory only via the
                    // transient map is wrong for durable records — instead update
                    // the in-memory store record WITHOUT persisting is not
                    // available, so simply defer the heal until settled. The
                    // client settle gate hides names meanwhile, so no stale
                    // center/radius can be displayed as identity.
                    if (transientFrag) names.setTransientVillage(healed);
                } else {
                    names.setVillage(healed);
                    int idx = -1;
                    for (int s = 0; s < storedVillages.size(); s++) {
                        if (storedVillages.get(s).id().equals(healed.id())) { idx = s; break; }
                    }
                    if (idx >= 0) storedVillages.set(idx, healed);
                    Log.event("VILLAGE healed record id=" + healed.id() + " name='" + healedName
                            + "' center=" + Math.round(healed.centerX()) + "," + Math.round(healed.centerZ())
                            + " radius=" + Math.round(healed.radius()));
                }
                resolvedRecords.set(i, healed);
                nearest = healed;
            }
            Log.event("VILLAGE kept existing name='" + nearest.name()
                    + "' for village at center=" + Math.round(vil.cx()) + "," + Math.round(vil.cz())
                    + (transientFrag ? " (transient fragment)" : ""));
            // Seed/refresh POI lineage — ONLY when the village set is settled
            // (or the record is a transient fragment). Seeding during load
            // locks in whichever record a partial fragment happened to resolve
            // to; the 2026-12-13 load steal persisted because every torta POI
            // was seeded to the wrong record before the set stabilized.
            if (settled || transientFrag) {
                for (var p : vil.pois()) {
                    names.assignPoiToVillage(VillageStore.poiKey(p.type(), p.x(), p.z()), nearest.id());
                }
            }
            // Link computed id -> durable record so UI renames update both stores.
            names.linkComputedVillage(vil.id(), nearest.id());
        }
        return resolvedRecords;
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

    /** Compass direction of a fragment relative to its parent center (8-way). */
    static String directionSuffix(double dx, double dz) {
        if (Math.abs(dx) < 1.0 && Math.abs(dz) < 1.0) return "Fragment";
        double angle = Math.atan2(dz, dx); // radians, +x east, +z south
        String[] dirs = {"East", "Southeast", "South", "Southwest", "West", "Northwest", "North", "Northeast"};
        int idx = (int) Math.round(angle / (Math.PI / 4.0));
        idx = ((idx % 8) + 8) % 8;
        return dirs[idx];
    }

    /**
     * Existing transient fragment of {@code parent} already serving this computed
     * village's POIs (majority lineage), or null. Reusing it keeps a split
     * fragment's UUID stable across syncs instead of minting a new one per sync.
     */
    private static VillageRecord findFragmentFor(VillageStore names, VillageRecord parent,
                                                 VillageComputer.Village vil) {
        Map<UUID, Integer> votes = new HashMap<>();
        for (var p : vil.pois()) {
            UUID owner = names.villageForPoi(VillageStore.poiKey(p.type(), p.x(), p.z()));
            if (owner != null && names.isTransientVillage(owner)) {
                votes.merge(owner, 1, Integer::sum);
            }
        }
        UUID best = null;
        int bestVotes = 0;
        for (var e : votes.entrySet()) {
            if (e.getValue() > bestVotes) { bestVotes = e.getValue(); best = e.getKey(); }
        }
        if (best == null) return null;
        VillageRecord frag = names.villageRecordAny(best);
        // Only reuse fragments derived from THIS parent (directional name);
        // a fragment of a different parent must never be adopted.
        if (frag == null || frag.name() == null
                || !frag.name().toLowerCase(java.util.Locale.ROOT)
                        .startsWith(parent.name().toLowerCase(java.util.Locale.ROOT) + " · ")) {
            return null;
        }
        return frag;
    }

    /** True when a durable record OTHER than {@code excludeId} already owns this name. */
    static boolean nameOwnedByOther(java.util.Collection<VillageRecord> records, String name, UUID excludeId) {
        if (name == null) return false;
        for (var r : records) {
            if (!r.id().equals(excludeId) && name.equalsIgnoreCase(r.name())) return true;
        }
        return false;
    }

    /** True for names the mod generated itself ("Village", "Village 12") — not user edits. */
    private static boolean isAutoVillageName(String name) {
        if (name == null) return true;
        String n = name.trim();
        if (n.equals("Village")) return true;
        if (!n.startsWith("Village ")) return false;
        String rest = n.substring("Village ".length()).trim();
        if (rest.isEmpty()) return false;
        for (int i = 0; i < rest.length(); i++) {
            if (!Character.isDigit(rest.charAt(i))) return false;
        }
        return true;
    }
}