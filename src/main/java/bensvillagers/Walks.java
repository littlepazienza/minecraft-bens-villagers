package bensvillagers;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.schedule.Activity;

/**
 * Long walks home, to work and to the bell. The game's own path finder does the short ones. When
 * one is too long for it, or it finds no way, the whole walk is planned with {@link RoutePlanner}
 * and walked point by point. Only when that finds no way either does the game's own rule go on to
 * make them give the place up, and not even then if they have the deed to it.
 *
 * Asked every tick or two, and only while they are at work, at the bell or going to bed: someone
 * who flees, hides or goes to a raid stops asking, and their walk waits or is dropped.
 */
final class Walks {
    /** Further than this in a straight line is long: the game's path finder looks about 48 blocks. */
    private static final double LONG = 40;
    /** This close the game's own rule decides, so a bed behind a wall is still given up. */
    private static final double NEAR = 4;
    /** How long the game gets to find a way to somewhere closer by. */
    private static final int STUCK_TICKS = 100;
    /** How long they stand and wait for a plan before setting off on their own. */
    private static final int WAIT_TICKS = 100;
    /** Not getting any closer to the next point in this long: something is in the way. */
    private static final int PATIENCE_TICKS = 240;
    private static final int MAX_FAILURES = 5;
    /** Not asked for this long: they are doing something else, and the walk is dropped. */
    private static final int FORGOTTEN_TICKS = 200;
    private static final int DAY = 24000, SHORT_WHILE = 1200;
    /** Fewer blocks than this looked at: shut in where they stand, which may be over in a minute. */
    private static final int SHUT_IN = 200;
    /** Further than this from every point of a new plan, it is no use to them any more. */
    private static final double STRAYED = 12;
    /** How many walks are planned at the same time; the others wait their turn. */
    private static final int AT_ONCE = 4;
    /** How much of each tick planning may take, all villagers together. */
    private static final long PLANNING_NANOS = 1_000_000;
    /** A bell may hang in a tower: under it is close enough. */
    private static final double BELL_REACH = 6;

    /** How a walk someone was sent on is going. */
    enum Going { ON_THE_WAY, THERE, NO_WAY }

    private record Trip(UUID villager, BlockPos place) {}

    private static final class Walk {
        final BlockPos place;
        final double reach;
        /** On business: nothing else on their mind comes first. */
        final boolean firm;
        final Set<BlockPos> trouble = new HashSet<>();
        RoutePlanner.Search search, planned;
        int next, failures;
        double closest = Double.MAX_VALUE;
        long asked, searchedSince, progressed;
        WalkTarget target;

        Walk(BlockPos place, double reach, boolean firm, long now) {
            this.firm = firm;
            this.place = place;
            this.reach = reach;
            asked = progressed = now;
        }
    }

    private final Deeds deeds;
    private final Map<UUID, Walk> walks = new HashMap<>();
    private final ArrayDeque<RoutePlanner.Search> searches = new ArrayDeque<>();
    /** Where someone found no way to, and the game time until which it isn't tried again. */
    private final Map<Trip, Long> noWay = new HashMap<>();

    Walks(Deeds deeds) {
        this.deeds = deeds;
    }

    void reset() {
        walks.clear();
        searches.clear();
        noWay.clear();
    }

    /** One of the walks being planned gets this tick's time; the next one gets the next tick's. */
    void tick(ServerLevel level) {
        long now = level.getGameTime();
        if (now % 20 == 0) {
            walks.values().removeIf(walk -> now - walk.asked > FORGOTTEN_TICKS);
            noWay.values().removeIf(until -> now >= until);
            Set<RoutePlanner.Search> wanted = new HashSet<>();
            for (Walk walk : walks.values()) if (walk.search != null) wanted.add(walk.search);
            searches.retainAll(wanted);
        }
        RoutePlanner.Search search = searches.poll();
        if (search == null) return;
        search.advance(PLANNING_NANOS);
        if (search.status == RoutePlanner.Status.SEARCHING) searches.add(search);
    }

    /**
     * A villager is about to go to a place they remember.
     *
     * @param tooFar where the game's own rule stops walking there, and only wanders that way
     * @return whether this sees to it; if not, the game's own rule does
     */
    boolean go(ServerLevel level, Villager villager, MemoryModuleType<GlobalPos> memory, float speed, int tooFar) {
        Brain<Villager> brain = villager.getBrain();
        if (!brain.isActive(Activity.WORK) && !brain.isActive(Activity.REST) && !brain.isActive(Activity.MEET)) return false;
        GlobalPos goal = brain.getMemory(memory).orElse(null);
        if (goal == null || goal.dimension() != level.dimension() || villager.isPassenger()) return false;
        BlockPos place = goal.pos();
        UUID id = villager.getUUID();
        Walk walk = walks.get(id);
        if (walk != null && !walk.place.equals(place)) {
            walks.remove(id);
            walk = null;
        }
        double distance = Math.sqrt(place.distSqr(villager.blockPosition()));
        double reach = memory == MemoryModuleType.MEETING_POINT ? BELL_REACH : RoutePlanner.GOAL_REACH;
        if (distance <= Math.max(NEAR, reach)) {
            walks.remove(id);
            return false;
        }

        long now = level.getGameTime();
        if (walk == null) {
            if (noWay.containsKey(new Trip(id, place))) {
                if (!deeds.isTheirs(level, id, place)) return false;
                // It stays theirs. They go as near as they can, and try again tomorrow.
                brain.eraseMemory(MemoryModuleType.CANT_REACH_WALK_TARGET_SINCE);
                return place.distManhattan(villager.blockPosition()) > tooFar;
            }
            boolean stuck = brain.getMemory(MemoryModuleType.CANT_REACH_WALK_TARGET_SINCE)
                    .filter(since -> now - since > STUCK_TICKS).isPresent();
            if (distance <= LONG && !stuck) return false;
            walk = new Walk(place, reach, false, now);
            walks.put(id, walk);
        }
        return goOn(level, villager, walk, speed, now);
    }

    boolean foundNoWay(UUID villager, BlockPos place) {
        return noWay.containsKey(new Trip(villager, place));
    }

    /** Someone whose walks are planned elsewhere found no way. */
    void noteNoWay(ServerLevel level, UUID villager, BlockPos place) {
        noWay.put(new Trip(villager, place), level.getGameTime() + DAY);
    }

    /**
     * Sends a villager on business somewhere, however far. Asked every tick until they are there.
     *
     * @param reach how close to the place is close enough
     */
    Going send(ServerLevel level, Villager villager, BlockPos place, double reach, float speed) {
        UUID id = villager.getUUID();
        if (Math.sqrt(place.distSqr(villager.blockPosition())) <= reach + 1.5) {
            walks.remove(id);
            return Going.THERE;
        }
        Trip trip = new Trip(id, place);
        if (noWay.containsKey(trip)) return Going.NO_WAY;
        long now = level.getGameTime();
        Walk walk = walks.get(id);
        if (walk == null || !walk.place.equals(place)) {
            walk = new Walk(place, reach, true, now);
            walks.put(id, walk);
        }
        goOn(level, villager, walk, speed, now);
        return noWay.containsKey(trip) ? Going.NO_WAY : Going.ON_THE_WAY;
    }

    private boolean goOn(ServerLevel level, Villager villager, Walk walk, float speed, long now) {
        if (now - walk.asked > 20) walk.progressed = now; // was busy with something else
        walk.asked = now;
        villager.getBrain().eraseMemory(MemoryModuleType.CANT_REACH_WALK_TARGET_SINCE);
        if (villager.isTrading()) {
            walk.progressed = now;
            return true;
        }

        if (walk.planned == null) return plan(level, villager, walk, now);
        follow(villager, walk, speed, now);
        return true;
    }

    private boolean plan(ServerLevel level, Villager villager, Walk walk, long now) {
        if (walk.search == null) {
            if (searches.size() >= AT_ONCE) return false;
            walk.search = RoutePlanner.plan(level, villager, walk.place, Set.copyOf(walk.trouble), walk.reach);
            walk.searchedSince = now;
            if (walk.search.status == RoutePlanner.Status.SEARCHING) searches.add(walk.search);
        }
        RoutePlanner.Search search = walk.search;
        if (search.status == RoutePlanner.Status.SEARCHING) return now - walk.searchedSince < WAIT_TICKS;
        walk.search = null;
        Log.event("WALK " + deeds.nameOf(villager) + " " + search);
        if (search.status == RoutePlanner.Status.NO_WAY) {
            giveUp(villager, walk, now + (search.expanded < SHUT_IN ? SHORT_WHILE : DAY));
            return false;
        }
        // They may have gone on a little meanwhile: join the way where it is nearest.
        List<BlockPos> points = search.waypoints;
        double nearest = Double.MAX_VALUE;
        for (int i = 0; i < points.size(); i++) {
            double d = Math.sqrt(points.get(i).distSqr(villager.blockPosition()));
            if (d < nearest) {
                nearest = d;
                walk.next = i;
            }
        }
        if (nearest > STRAYED) {
            failed(villager, walk, now);
            return false;
        }
        walk.planned = search;
        walk.closest = Double.MAX_VALUE;
        walk.progressed = now;
        return true;
    }

    private void follow(Villager villager, Walk walk, float speed, long now) {
        List<BlockPos> points = walk.planned.waypoints;
        for (int i = Math.min(points.size() - 1, walk.next + 3); i >= walk.next; i--) {
            if (Rounds.passed(villager, points.get(i))) {
                walk.next = i + 1;
                walk.closest = Double.MAX_VALUE;
                break;
            }
        }
        if (walk.next >= points.size()) {
            // There, or at the end of the land that was loaded: from here the next plan goes on.
            boolean toEdge = walk.planned.toEdge;
            walk.planned = null;
            if (!toEdge) failed(villager, walk, now);
            return;
        }
        BlockPos aim = points.get(walk.next);
        double distance = Math.sqrt(aim.distSqr(villager.blockPosition()));
        if (distance < walk.closest - 1) {
            walk.closest = distance;
            walk.progressed = now;
        } else if (now - walk.progressed > PATIENCE_TICKS) {
            Log.event("WALK " + deeds.nameOf(villager) + " held up at " + villager.blockPosition().toShortString()
                    + " on the way to " + aim.toShortString());
            int[] at = walk.planned.waypointAt;
            for (int i = walk.next == 0 ? 1 : at[walk.next - 1]; i <= at[walk.next]; i++) walk.trouble.add(walk.planned.path.get(i));
            walk.planned = null;
            failed(villager, walk, now);
            return;
        }
        // Whatever else they stop for, such as food on the ground, comes first.
        Brain<Villager> brain = villager.getBrain();
        WalkTarget current = brain.getMemory(MemoryModuleType.WALK_TARGET).orElse(null);
        if (current != null && (current != walk.target && !walk.firm || current.getTarget().currentBlockPosition().equals(aim))) return;
        walk.target = new WalkTarget(aim, speed, 0);
        brain.setMemory(MemoryModuleType.WALK_TARGET, walk.target);
    }

    private void failed(Villager villager, Walk walk, long now) {
        if (++walk.failures >= MAX_FAILURES) giveUp(villager, walk, now + DAY);
    }

    private void giveUp(Villager villager, Walk walk, long until) {
        Log.event("WALK " + deeds.nameOf(villager) + " found no way to " + walk.place.toShortString());
        walks.remove(villager.getUUID());
        noWay.put(new Trip(villager.getUUID(), walk.place), until);
    }
}
