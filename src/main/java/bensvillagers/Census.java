package bensvillagers;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import bensvillagers.Settlement.Spot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.Path;

/**
 * Counts villagers against beds in villages with a registrar, so there are never more births than
 * beds. Without a registrar there is no settlement here, and the game's own rules apply.
 */
final class Census {
    private static final int MAP_INTERVAL = 100;
    private static final int SAVE_INTERVAL = 1200;
    /** Seconds someone must be missing where they were last, in case they are only slow to load. */
    private static final int MISSING_CHECKS = 10;
    /** A day: how long a village keeps its rules without a registrar. */
    private static final long VACANCY = 24000;

    private final Supplier<VillageStore> store;
    private List<Settlement> settlements = List.of();
    private final Map<UUID, Integer> missing = new HashMap<>();
    /** Registrars who are gone, and when: their village keeps its rules for a day, until someone takes the job. */
    private final Map<Registrar, Long> vacated = new HashMap<>();
    /** Beds a registrar found no way to, and until when nobody is sent to one. */
    private final Map<BlockPos, Long> unreachable = new HashMap<>();
    /** Free beds, whether a villager could walk to them at all, and until when to take that for granted. */
    private final Map<BlockPos, Access> access = new HashMap<>();
    private static final int ACCESS_INTERVAL = 1200;
    /** How much of a second's check may go to looking at beds; the others wait for the next. */
    private static final long ACCESS_NANOS = 3_000_000;

    private record Access(boolean shutOff, long until) {}

    private long mappedAt = Long.MIN_VALUE, savedAt;
    private List<Registrar> mappedFor = List.of();
    private boolean changed;

    Census(Supplier<VillageStore> store) {
        this.store = store;
    }

    void reset() {
        settlements = List.of();
        missing.clear();
        vacated.clear();
        unreachable.clear();
        access.clear();
        mappedAt = Long.MIN_VALUE;
        savedAt = 0;
        mappedFor = List.of();
        changed = false;
    }

    // ---- Villages ----

    /** A registrar is gone. Their village goes back to the game's own rules a day later. */
    void vacate(Registrar registrar, long now) {
        vacated.put(registrar, now);
    }

    /** Registrars, and the places of those gone less than a day ago. */
    private List<Registrar> keepers(long now) {
        vacated.entrySet().removeIf(entry -> {
            if (now - entry.getValue() < VACANCY) return false;
            Log.event("VILLAGE of " + entry.getKey().name() + " at " + entry.getKey().x() + "," + entry.getKey().z()
                    + " has had no registrar for a day: the game's own rules again");
            return true;
        });
        if (vacated.isEmpty()) return store.get().allRegistrars();
        List<Registrar> all = new ArrayList<>(store.get().allRegistrars());
        all.addAll(vacated.keySet());
        return all;
    }

    /** The village around a position, or null if no registrar looks after one there. */
    Settlement at(ServerLevel level, double x, double z) {
        if (level.dimension() != Level.OVERWORLD || store.get() == null) return null;
        long now = level.getGameTime();
        List<Registrar> registrars = keepers(now);
        if (!registrars.equals(mappedFor) || mappedAt == Long.MIN_VALUE || now - mappedAt >= MAP_INTERVAL) {
            settlements = map(level, registrars);
            mappedFor = registrars;
            mappedAt = now;
        }
        for (Settlement settlement : settlements) if (settlement.includes(x, z)) return settlement;
        return null;
    }

    /** The village a villager lives in, which is where their bed is if they have one. */
    Settlement of(ServerLevel level, Villager villager) {
        BlockPos home = homeOf(level, villager);
        Settlement there = home == null ? null : at(level, home.getX(), home.getZ());
        if (there != null) return there.holds(home.getX(), home.getY(), home.getZ()) ? there : null;
        return at(level, villager.getX(), villager.getZ());
    }

    /** Whether a bed is deep under a village, or high above it: no registrar should have given it out. */
    boolean isOutOfTown(ServerLevel level, BlockPos bed) {
        Settlement village = at(level, bed.getX(), bed.getZ());
        return village != null && !village.holds(bed.getX(), bed.getY(), bed.getZ());
    }

    private static List<Settlement> map(ServerLevel level, List<Registrar> registrars) {
        Set<Spot> spots = new HashSet<>();
        Set<Spot> used = new HashSet<>();
        for (Registrar r : registrars) {
            level.getPoiManager().getInRange(type -> type.is(PoiTypes.HOME) || type.is(PoiTypes.MEETING)
                            || VillagerProfession.ALL_ACQUIRABLE_JOBS.test(type),
                    new BlockPos(r.x(), r.y(), r.z()), (int) Registrar.REACH, PoiManager.Occupancy.ANY).forEach(poi -> {
                BlockPos pos = poi.getPos();
                Spot spot = new Spot(pos.getX(), pos.getY(), pos.getZ(), poi.getPoiType().is(PoiTypes.HOME));
                spots.add(spot);
                if (poi.getPoiType().is(PoiTypes.MEETING) || poi.getFreeTickets() < poi.getPoiType().value().maxTickets()) used.add(spot);
            });
        }
        List<Settlement> out = Settlement.group(spots).stream()
                .filter(s -> registrars.stream().anyMatch(r -> s.holds(r.x(), r.y(), r.z()))).toList();
        for (Settlement settlement : out) {
            Set<Spot> mine = new HashSet<>(settlement.spots);
            mine.retainAll(used);
            settlement.used = mine;
        }
        return out;
    }

    // ---- The roll ----

    /** Once a second: brings the roll up to date with the villagers who are loaded. */
    void update(ServerLevel level, List<Villager> villagers, Deeds deeds) {
        if (keepers(level.getGameTime()).isEmpty()) return; // the roll waits for the next one
        lookAtBeds(level, villagers, deeds);
        Set<UUID> here = new HashSet<>();
        for (Villager villager : villagers) {
            here.add(villager.getUUID());
            Resident old = store.get().resident(villager.getUUID());
            Settlement village = of(level, villager);
            if (village == null) {
                if (old != null) remove(old);
                continue;
            }
            BlockPos home = homeOf(level, villager);
            if (old == null && home != null && !villager.isBaby() && !isFounded(level, village)) {
                // Everyone keeps the bed they had, even where no registrar can get to. The registrar
                // brings them the deed. In a village built with an office, beds are the registrar's to give.
                deeds.grant(level, villager, home, false);
            }
            BlockPos at = villager.blockPosition();
            Resident now = new Resident(villager.getUUID(), at.getX(), at.getY(), at.getZ(), home != null,
                    villager.isBaby(), false, old == null ? -1 : old.seen(), deeds.nameOf(villager));
            if (!now.sameAs(old)) changed = true;
            store.get().putResident(now);
        }
        for (Resident resident : store.get().allResidents()) {
            Death death = resident.dead() ? store.get().death(resident.id()) : null;
            if (death != null && isOutOfTown(level, new BlockPos(resident.x(), resident.y(), resident.z()))
                    && (resident.x() != death.sceneX() || resident.y() != death.sceneY() || resident.z() != death.sceneZ())) {
                // Their bed was one no registrar goes to, as in a trial chamber: looked for where it happened.
                store.get().putResident(new Resident(resident.id(), death.sceneX(), death.sceneY(), death.sceneZ(), false, false,
                        true, resident.seen(), resident.name()));
                changed = true;
            }
            if (resident.dead() || here.contains(resident.id())
                    || !level.isPositionEntityTicking(new BlockPos(resident.x(), resident.y(), resident.z()))) {
                missing.remove(resident.id());
            } else if (missing.merge(resident.id(), 1, Integer::sum) >= MISSING_CHECKS) {
                missing.remove(resident.id());
                gone(resident.id(), resident.name());
            }
        }
        if (changed && level.getGameTime() - savedAt >= SAVE_INTERVAL) save(level);
    }

    void save(ServerLevel level) {
        if (store.get() == null) return;
        store.get().saveResidents();
        savedAt = level.getGameTime();
        changed = false;
    }

    /**
     * Someone died. They stay on the roll until a registrar hears of it or comes by the place a deed
     * names, or without a deed, by where they were last seen.
     */
    void gone(UUID id, String name) {
        Deed deed = store.get().deedOf(id, Deed.Kind.BED);
        if (deed == null) deed = store.get().deedOf(id, Deed.Kind.JOB);
        Resident old = store.get().resident(id);
        if (deed != null) {
            store.get().putResident(new Resident(id, deed.x(), deed.y(), deed.z(), false, false, true,
                    old == null ? -1 : old.seen(), name));
            changed = true;
        } else if (old != null) {
            Death death = store.get().death(id);
            if (death == null || death.noted() || death.state() == Death.State.BACK) { // gone, but not dead
                remove(old);
                return;
            }
            store.get().putResident(new Resident(id, old.x(), old.y(), old.z(), false, false, true, old.seen(), name));
            changed = true;
        }
    }

    void remove(Resident resident) {
        store.get().removeResident(resident.id());
        changed = true;
    }

    void met(Villager villager, long day) {
        Resident resident = store.get().resident(villager.getUUID());
        if (resident == null || resident.seen() == day) return;
        store.get().putResident(resident.seenOn(day));
        changed = true;
    }

    List<Resident> residents(Settlement village) {
        List<Resident> out = new ArrayList<>();
        for (Resident r : store.get().allResidents()) if (village.includes(r.x(), r.z())) out.add(r);
        return out;
    }

    /** Whether someone has no bed and none on the way. */
    boolean isHomeless(Resident resident) {
        return !resident.dead() && !resident.bed() && store.get().deedOf(resident.id(), Deed.Kind.BED) == null;
    }

    /**
     * Whether the village was built with its registrar's office, and that registrar still keeps it.
     * There, nobody had a bed before the registrar, so nobody keeps one without a deed.
     */
    boolean isFounded(ServerLevel level, Settlement village) {
        for (Registrar r : store.get().allRegistrars()) {
            if (!village.includes(r.x(), r.z())) continue;
            Villager registrar = Deeds.find(level, r.villager());
            if (registrar != null && RegistrarOffices.isFounder(registrar)) return true;
        }
        return false;
    }

    /** An adult sleeping in a bed with no deed, until the registrar gives them one. */
    boolean isCouchSurfing(Resident resident) {
        return !resident.dead() && !resident.child() && resident.bed() && store.get().deedOf(resident.id(), Deed.Kind.BED) == null;
    }

    // ---- Beds ----

    /**
     * Finds out which beds nobody could walk to, those not looked at for longest first. Whoever has
     * the deed to one gives it up for a free one, unless they are in there with it.
     */
    private void lookAtBeds(ServerLevel level, List<Villager> villagers, Deeds deeds) {
        if (villagers.isEmpty()) return;
        long now = level.getGameTime(), began = System.nanoTime();
        Villager walker = villagers.stream().filter(v -> !v.isBaby()).findFirst().orElse(villagers.getFirst());
        List<BlockPos> due = new ArrayList<>();
        for (Settlement village : settlements) {
            for (Spot bed : village.beds()) {
                Access known = access.get(posOf(bed));
                if (village.isInTown(bed) && (known == null || now >= known.until()) && (isFree(level, bed) || ownerOf(level, bed) != null)) due.add(posOf(bed));
            }
        }
        due.sort(Comparator.comparingLong(bed -> access.containsKey(bed) ? access.get(bed).until() : Long.MIN_VALUE));
        for (BlockPos bed : due) {
            Set<BlockPos> inside = BedAccess.shutInWith(level, walker, bed);
            boolean shutOff = inside != null;
            Access before = access.put(bed, new Access(shutOff, now + ACCESS_INTERVAL));
            if (shutOff != (before != null && before.shutOff())) {
                Log.event("DEED bed at " + bed.toShortString() + (shutOff ? " can't be walked to: skipped" : " can be walked to now"));
            }
            Villager owner = shutOff ? ownerOf(level, new Spot(bed.getX(), bed.getY(), bed.getZ(), true)) : null;
            if (owner != null && !owner.isSleeping() && inside.stream().noneMatch(p -> p.closerThan(owner.blockPosition(), 2))) {
                Settlement village = at(level, bed.getX(), bed.getZ());
                if (village != null && spareBeds(level, village) > 0) {
                    Deeds.forget(owner, MemoryModuleType.HOME, GlobalPos.of(level.dimension(), bed));
                    deeds.remove(level, store.get().deedAt(bed.getX(), bed.getY(), bed.getZ()));
                    return; // one at a time, or two would give theirs up for the same free bed
                }
            }
            if (System.nanoTime() - began > ACCESS_NANOS) return;
        }
    }

    private Villager ownerOf(ServerLevel level, Spot bed) {
        Deed deed = store.get().deedAt(bed.x(), bed.y(), bed.z());
        return deed == null ? null : Deeds.find(level, deed.owner());
    }

    /** One not looked at yet waits its turn, a second or two. */
    private boolean canBeWalkedTo(Spot bed) {
        Access known = access.get(posOf(bed));
        return known != null && !known.shutOff();
    }

    /** Beds nobody claims, no deed is for, that can be walked to and nobody failed to get to today. */
    List<Spot> freeBeds(ServerLevel level, Settlement village) {
        long now = level.getGameTime();
        unreachable.values().removeIf(until -> now >= until);
        return village.beds().stream().filter(bed -> village.isInTown(bed) && !unreachable.containsKey(posOf(bed))
                && canBeWalkedTo(bed) && isFree(level, bed)).toList();
    }

    /** There is no way to a bed: the next one is tried, and this one again after a day. */
    void foundNoWayTo(BlockPos bed, long now) {
        unreachable.put(bed.immutable(), now + VACANCY);
    }

    private boolean isFree(ServerLevel level, Spot bed) {
        BlockPos pos = posOf(bed);
        return store.get().deedAt(bed.x(), bed.y(), bed.z()) == null && level.getPoiManager()
                .find(type -> type.is(PoiTypes.HOME), pos::equals, pos, 1, PoiManager.Occupancy.HAS_SPACE).isPresent();
    }

    /**
     * Beds left for a child once everyone without one is counted. Villagers who aren't loaded
     * still hold their beds, so this can be too low but never too high.
     */
    int spareBeds(ServerLevel level, Settlement village) {
        int homeless = (int) residents(village).stream().filter(this::isHomeless).count();
        return freeBeds(level, village).size() - homeless;
    }

    /**
     * Where a child would sleep whose parents found no bed in reach: any free one in the village.
     * Claims it, as the game does.
     */
    Optional<BlockPos> claimFarBed(ServerLevel level, Villager parent) {
        Settlement village = at(level, parent.getX(), parent.getZ());
        if (village == null) return Optional.empty();
        return freeBeds(level, village).stream().min((a, b) -> Double.compare(
                        a.distance(parent.getX(), parent.getZ()), b.distance(parent.getX(), parent.getZ())))
                .flatMap(bed -> claim(level, bed));
    }

    static Optional<BlockPos> claim(ServerLevel level, Spot bed) {
        BlockPos pos = posOf(bed);
        return level.getPoiManager().take(type -> type.is(PoiTypes.HOME), (type, at) -> at.equals(pos), pos, 1);
    }

    /**
     * The bed to give someone: the free one nearest their work. If there is none, a child makes
     * room, since a child may sleep anywhere. Null if neither exists.
     */
    Spot bedFor(ServerLevel level, Settlement village, Villager villager) {
        BlockPos near = villager.getBrain().getMemory(MemoryModuleType.JOB_SITE).map(GlobalPos::pos)
                .orElse(villager.blockPosition());
        List<Spot> beds = new ArrayList<>(freeBeds(level, village));
        // The bed they sleep in without a deed is theirs to have, if it is nearest their work.
        BlockPos own = homeOf(level, villager);
        if (own != null && store.get().deedAt(own.getX(), own.getY(), own.getZ()) == null && village.includes(own.getX(), own.getZ())) {
            beds.add(new Spot(own.getX(), own.getY(), own.getZ(), true));
        }
        if (beds.isEmpty() && !villager.isBaby()) {
            for (Villager child : Deeds.villagers(level)) {
                BlockPos home = child.isBaby() ? homeOf(level, child) : null;
                if (home != null && store.get().deedAt(home.getX(), home.getY(), home.getZ()) == null
                        && village.includes(home.getX(), home.getZ())) {
                    beds.add(new Spot(home.getX(), home.getY(), home.getZ(), true));
                }
            }
        }
        beds.sort((a, b) -> Double.compare(a.distance(near.getX(), near.getZ()), b.distance(near.getX(), near.getZ())));
        // Prefer one they can walk to. How to reach a distant one can't be known from here.
        for (Spot bed : beds.subList(0, Math.min(beds.size(), 6))) {
            if (!posOf(bed).closerThan(villager.blockPosition(), WALKABLE)) return bed;
            Path path = villager.getNavigation().createPath(posOf(bed), 1);
            if (path != null && path.canReach()) return bed;
        }
        return beds.isEmpty() ? null : beds.getFirst();
    }

    /** Whether someone can walk to a bed this near is asked of the game's own path finder. */
    static final double WALKABLE = 32;

    static BlockPos homeOf(ServerLevel level, Villager villager) {
        return villager.getBrain().getMemory(MemoryModuleType.HOME)
                .filter(home -> home.dimension() == level.dimension()).map(GlobalPos::pos).orElse(null);
    }

    static BlockPos posOf(Spot spot) {
        return new BlockPos(spot.x(), spot.y(), spot.z());
    }
}
