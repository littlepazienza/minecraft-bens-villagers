package bensvillagers;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import bensvillagers.Settlement.Spot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.schedule.Activity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * A registrar's working day: bring new deeds to their owners, find a bed for anyone without one,
 * and look in on everybody once. They walk from one bed, workstation or bell to the next.
 */
final class Rounds {
    /** The round starts with the working day; new deeds and homeless villagers still come first. */
    private static final int ROUND_START = 2000;
    private static final double MEETING_RANGE = 4, BELL_RANGE = 8;
    /** Anyone this near and in sight is met on the way, so a big village takes fewer walks. */
    private static final double GREETING_RANGE = 6;
    /** Farther than this a villager may not find a bed alone, so the registrar leads them there. */
    private static final double LEAD_DISTANCE = 64;
    /** The game makes villagers give up their job or bed when they are too far from it. */
    private static final double HOME_DISTANCE = 60;
    /** Closer than this, straight there; further, by a planned walk. */
    private static final double NEAR = 6;
    private static final float SPEED = 0.6f;
    private static final int PATIENCE = 12, MAX_FAILURES = 5, SKIP_TICKS = 24000;

    private enum Kind { VISIT, BURY, LEAD, RETURN, TEST }

    /** @param villager whom to visit, whose deed to end, or whom to lead; null for a return
     *  @param urgency lower is more pressing */
    private record Goal(Kind kind, UUID villager, BlockPos place, int urgency) {}

    private static final class Round {
        Goal goal;
        /** The walk being planned, and once planned the points to walk by. */
        RoutePlanner.Search planning;
        RoutePlanner.Search planned;
        List<BlockPos> route;
        BlockPos routeGoal;
        boolean routeToEdge;
        int next;
        WalkTarget target;
        BlockPos aim;
        double closest;
        int waited, failures;
        long retargetAt;
    }

    private record Attempt(UUID registrar, UUID villager) {}

    /** Where a registrar on her rounds last moved from, and since when. */
    private record Still(BlockPos at, long since, int tries) {}

    /** On her rounds and not two blocks from here in this long: wedged in a corner. */
    private static final long WEDGED_TICKS = 600;
    private final Map<UUID, Still> still = new HashMap<>();
    /** Per registrar: blocks where she was held up, which looked walkable and weren't, until when. */
    private final Map<UUID, Map<BlockPos, Long>> trouble = new HashMap<>();

    private java.util.Set<BlockPos> troubleFor(ServerLevel level, Villager villager) {
        Map<BlockPos, Long> mine = trouble.get(villager.getUUID());
        if (mine == null) return java.util.Set.of();
        mine.values().removeIf(until -> level.getGameTime() >= until);
        return java.util.Set.copyOf(mine.keySet());
    }

    /** The stretch of the walk she was held up on gets dearer for a day. */
    private void heldUp(ServerLevel level, Villager villager, Round round) {
        RoutePlanner.Search search = round.planned;
        if (search == null || round.route == null || round.next >= search.waypointAt.length) return;
        int to = search.waypointAt[round.next], from = round.next == 0 ? 0 : search.waypointAt[round.next - 1];
        Map<BlockPos, Long> mine = trouble.computeIfAbsent(villager.getUUID(), id -> new HashMap<>());
        for (int i = Math.max(1, from); i <= to; i++) mine.put(search.path.get(i), level.getGameTime() + SKIP_TICKS);
    }

    private record Tossed(ItemEntity item, Villager to, long at) {}

    private final Supplier<VillageStore> store;
    private final Census census;
    private final Deeds deeds;
    private final Map<UUID, Round> rounds = new HashMap<>();
    /** Who couldn't reach whom, and the game time until which to leave it. Another registrar may know a way. */
    private final Map<Attempt, Long> skipped = new HashMap<>();
    private final Set<UUID> following = new HashSet<>();
    private final List<Tossed> tossed = new ArrayList<>();

    Rounds(Supplier<VillageStore> store, Census census, Deeds deeds) {
        this.store = store;
        this.census = census;
        this.deeds = deeds;
    }

    void reset() {
        rounds.clear();
        still.clear();
        trouble.clear();
        skipped.clear();
        following.clear();
        tossed.clear();
    }

    /** While under way, a villager must not give up a job or bed for being far from it. */
    boolean isUnderWay(Villager villager) {
        return rounds.containsKey(villager.getUUID()) || following.contains(villager.getUUID());
    }

    boolean wasNotReached(UUID villager) {
        return skipped.keySet().stream().anyMatch(attempt -> attempt.villager().equals(villager));
    }

    static long day(ServerLevel level) {
        return level.getOverworldClockTime() / 24000;
    }

    void tick(ServerLevel level, boolean second) {
        catchTossed(level);
        if (test != null) testTick(level);
        if (second) {
            skipped.values().removeIf(until -> level.getGameTime() >= until);
            following.clear();
        }
        Set<UUID> working = new HashSet<>();
        for (Registrar registrar : store.get().allRegistrars()) {
            Villager villager = Deeds.find(level, registrar.villager());
            if (villager == null) continue;
            working.add(registrar.villager());
            step(level, registrar, villager, second);
        }
        if (second) rounds.keySet().retainAll(working);
        // The walks being planned share a little of each tick.
        List<RoutePlanner.Search> searches = new ArrayList<>();
        for (Round round : rounds.values()) {
            if (round.planning != null && round.planning.status == RoutePlanner.Status.SEARCHING) searches.add(round.planning);
        }
        for (RoutePlanner.Search search : searches) search.advance(PLANNING_NANOS / searches.size());
    }

    /** How much of each tick planning walks may take, all registrars together. */
    private static final long PLANNING_NANOS = 2_000_000;

    private void step(ServerLevel level, Registrar registrar, Villager villager, boolean second) {
        Brain<Villager> brain = villager.getBrain();
        if (villager.isSleeping()) {
            end(villager);
            return;
        }
        // Keeps the round for afterwards.
        if (villager.isTrading() || brain.isActive(Activity.PANIC) || brain.isActive(Activity.HIDE)
                || brain.isActive(Activity.RAID) || brain.isActive(Activity.PRE_RAID)) return;
        Settlement village = census.at(level, registrar.x(), registrar.z());
        if (village == null) return;
        if (second) {
            double range = brain.isActive(Activity.MEET) ? BELL_RANGE : GREETING_RANGE;
            for (Villager other : level.getEntitiesOfClass(Villager.class, villager.getBoundingBox().inflate(range), Villager::isAlive)) {
                if (!other.isSleeping() && (other == villager || other.distanceTo(villager) <= MEETING_RANGE
                        || villager.hasLineOfSight(other))) meet(level, village, villager, other);
            }
        }
        Round round = rounds.get(villager.getUUID());
        boolean over = round == null || isOver(level, villager, round.goal);
        if (second && (over || level.getGameTime() % 100 < 20)) {
            Goal next = choose(level, registrar, village, villager);
            // A new deed or someone without a bed doesn't wait for the end of a long walk.
            if (!over && (next == null || next.urgency() >= round.goal.urgency())) next = round.goal;
            if (next == null) {
                end(villager);
                return;
            }
            if (over || next != round.goal) {
                round = new Round();
                round.goal = next;
                rounds.put(villager.getUUID(), round);
                hold(villager, new ItemStack(ModItems.DEED_BOOK));
            }
        }
        if (round != null) walk(level, village, villager, round, second);
    }

    /**
     * How far ahead the game's path finder looks for them. A villager walks to its own bed and
     * work, 16 blocks; a registrar crosses town, and finds the stairs or the bridge further off.
     */
    private static final double LOOK_AHEAD = 48, USUAL_LOOK_AHEAD = 16;

    /**
     * On her rounds she keeps out of the water where she can, as a player would take the bridge:
     * a stream's current carries her off and a steep bank keeps her in. Only where there is no
     * dry way, or she is already on the wrong side, does she swim.
     */
    private static void keepDry(Villager villager, boolean dry) {
        var water = net.minecraft.world.level.pathfinder.PathType.WATER;
        float malus = dry ? RoutePlanner.waterCost : water.getMalus();
        if (villager.getPathfindingMalus(water) != malus) villager.setPathfindingMalus(water, malus);
    }

    private static void lookAhead(Villager villager, double range) {
        var attribute = villager.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.FOLLOW_RANGE);
        if (attribute == null || attribute.getBaseValue() == range) return;
        attribute.setBaseValue(range);
        villager.getNavigation().updatePathfinderMaxVisitedNodes();
    }

    private void end(Villager villager) {
        lookAhead(villager, USUAL_LOOK_AHEAD);
        keepDry(villager, false);
        still.remove(villager.getUUID());
        if (rounds.remove(villager.getUUID()) == null) return;
        villager.getBrain().eraseMemory(MemoryModuleType.CANT_REACH_WALK_TARGET_SINCE);
        hold(villager, ItemStack.EMPTY);
    }

    private static void hold(Villager villager, ItemStack stack) {
        if (stack.isEmpty() && !villager.getMainHandItem().is(ModItems.DEED_BOOK)) return;
        villager.setItemSlot(EquipmentSlot.MAINHAND, stack);
        villager.setDropChance(EquipmentSlot.MAINHAND, 0);
    }

    // ---- What to do next ----

    private Goal choose(ServerLevel level, Registrar registrar, Settlement village, Villager villager) {
        Brain<Villager> brain = villager.getBrain();
        BlockPos map = new BlockPos(registrar.x(), registrar.y(), registrar.z());
        BlockPos base = map;
        if (brain.isActive(Activity.REST)) {
            BlockPos home = Census.homeOf(level, villager);
            if (home != null) base = home;
        } else if (brain.isActive(Activity.MEET)) {
            base = brain.getMemory(MemoryModuleType.MEETING_POINT).map(GlobalPos::pos).orElse(map);
        } else if (brain.isActive(Activity.WORK)) {
            Goal goal = errand(level, village, villager);
            if (goal != null) return goal;
        }
        return far(villager, base, HOME_DISTANCE) ? new Goal(Kind.RETURN, null, base, 4) : null;
    }

    /** The most pressing errand, and among those the nearest. */
    private Goal errand(ServerLevel level, Settlement village, Villager villager) {
        // With more than one registrar in a village, each sees first to those nearer their own
        // Town Map than anyone else's, and then helps out with whoever is left.
        Registrar me = null;
        List<Registrar> colleagues = new ArrayList<>();
        for (Registrar r : store.get().allRegistrars()) {
            if (r.villager().equals(villager.getUUID())) me = r;
            else if (village.includes(r.x(), r.z()) && Deeds.find(level, r.villager()) != null) colleagues.add(r);
        }
        Goal best = null;
        double bestScore = Double.MAX_VALUE;
        boolean rounds = level.getOverworldClockTime() % 24000 >= ROUND_START;
        long today = day(level);
        for (Resident resident : census.residents(village)) {
            if (resident.id().equals(villager.getUUID()) || skipped.containsKey(new Attempt(villager.getUUID(), resident.id())) || isTaken(resident.id(), villager)) continue;
            BlockPos place = new BlockPos(resident.x(), resident.y(), resident.z());
            Kind kind = Kind.VISIT;
            BlockPos destination = place;
            int urgency;
            if (resident.dead()) {
                kind = Kind.BURY;
                urgency = 2;
            } else {
                Villager other = Deeds.find(level, resident.id());
                if (other == null || other.isSleeping()) continue;
                boolean surfing = census.isCouchSurfing(resident);
                if (hasUndelivered(resident.id())) {
                    urgency = 0;
                } else if (census.isHomeless(resident) || surfing && census.isFounded(level, village)) {
                    Spot bed = census.bedFor(level, village, other);
                    if (bed == null) urgency = 3;
                    else {
                        urgency = 1;
                        // A child nearer than that claims one by itself.
                        if (bed.distance(other.getX(), other.getZ()) > LEAD_DISTANCE) {
                            kind = Kind.LEAD;
                            destination = Census.posOf(bed);
                        } else if (resident.child()) urgency = 3;
                    }
                } else if (surfing) {
                    urgency = 1; // the deed for the bed they sleep in
                } else urgency = 3;
                if (urgency == 3) {
                    if (!rounds || resident.seen() == today) continue;
                    // Those missed yesterday come first, or the far end of a big village never has its turn.
                    if (resident.seen() < today - 1) urgency = 2;
                }
            }
            double score = urgency * 10000 + Math.sqrt(place.distSqr(villager.blockPosition()));
            if (me != null && !colleagues.isEmpty()) {
                double mine = place.distSqr(new BlockPos(me.x(), me.y(), me.z()));
                for (Registrar r : colleagues) {
                    if (place.distSqr(new BlockPos(r.x(), r.y(), r.z())) < mine) {
                        score += 5000;
                        break;
                    }
                }
            }
            if (score < bestScore) {
                bestScore = score;
                best = new Goal(kind, resident.id(), destination, urgency);
            }
        }
        return best;
    }

    private boolean isTaken(UUID resident, Villager by) {
        for (var entry : rounds.entrySet()) {
            if (!entry.getKey().equals(by.getUUID()) && resident.equals(entry.getValue().goal.villager())) return true;
        }
        return false;
    }

    private boolean hasUndelivered(UUID villager) {
        return store.get().allDeeds().stream().anyMatch(d -> villager.equals(d.owner()) && !d.delivered());
    }

    /** Whether a goal is reached, or makes no sense anymore. */
    private boolean isOver(ServerLevel level, Villager villager, Goal goal) {
        if (goal.kind() == Kind.TEST) return false; // the walking test decides
        Activity expected = goal.kind() == Kind.RETURN ? null : Activity.WORK;
        if (expected != null && !villager.getBrain().isActive(expected)) return true;
        if (goal.kind() == Kind.RETURN) return !far(villager, goal.place(), 12);
        Resident resident = store.get().resident(goal.villager());
        if (resident == null || skipped.containsKey(new Attempt(villager.getUUID(), goal.villager()))) return true;
        if (goal.kind() == Kind.BURY) return !resident.dead();
        Villager other = Deeds.find(level, goal.villager());
        if (other == null) return true;
        if (goal.kind() == Kind.LEAD) {
            return resident.child() ? !census.isHomeless(resident) : store.get().deedOf(resident.id(), Deed.Kind.BED) != null;
        }
        return resident.seen() == day(level) && !hasUndelivered(goal.villager())
                && !other.blockPosition().closerThan(villager.blockPosition(), 2 * MEETING_RANGE)
                || other.blockPosition().closerThan(villager.blockPosition(), MEETING_RANGE);
    }

    private static boolean far(Villager villager, BlockPos place, double distance) {
        return Math.hypot(place.getX() - villager.getX(), place.getZ() - villager.getZ()) > distance;
    }

    // ---- Getting there ----

    private void walk(ServerLevel level, Settlement village, Villager villager, Round round, boolean second) {
        lookAhead(villager, LOOK_AHEAD);
        keepDry(villager, true);
        Goal goal = round.goal;
        if (second && unwedge(level, villager, goal.place())) return;
        boolean visit = goal.kind() == Kind.VISIT || goal.kind() == Kind.TEST && goal.villager() != null;
        Villager other = visit || goal.kind() == Kind.LEAD ? Deeds.find(level, goal.villager()) : null;
        BlockPos place = visit && other != null ? other.blockPosition() : goal.place();
        if (goal.kind() == Kind.LEAD && other != null) {
            following.add(other.getUUID());
            follow(level, other, villager);
            // Never out of sight of whoever follows.
            if (far(villager, other.blockPosition(), 12)) place = other.blockPosition();
            else if (!far(villager, goal.place(), 8)) {
                moveIn(level, village, villager, other, goal.place());
                return;
            }
        }
        if (goal.kind() == Kind.BURY && !far(villager, place, MEETING_RANGE)) {
            bury(level, goal.villager());
            return;
        }

        // Down off a garden fence at once: nothing can be planned from up there.
        if (isPerched(level, villager)) {
            BlockPos off = stepTo(level, villager.blockPosition(), 2, place);
            if (off != null) {
                villager.getNavigation().stop();
                villager.teleportTo(off.getX() + 0.5, off.getY(), off.getZ() + 0.5);
                return;
            }
        }

        // Close by, straight there. Further, by the way planned all the way there.
        BlockPos aim;
        if (villager.blockPosition().closerThan(place, NEAR)) {
            aim = place;
            round.route = null;
            round.planning = null;
        } else {
            if (round.route != null && !round.routeToEdge && !round.routeGoal.closerThan(place, NEAR)) {
                round.route = null; // whoever she's going to has moved off
            }
            if (round.route == null) {
                if (round.planning == null) round.planning = RoutePlanner.plan(level, villager, place, troubleFor(level, villager));
                RoutePlanner.Search search = round.planning;
                if (search.status == RoutePlanner.Status.SEARCHING) return; // carries on with what she's doing meanwhile
                round.planning = null;
                Log.event("ROUTE " + deeds.nameOf(villager) + " " + search);
                if (search.status == RoutePlanner.Status.NO_WAY) {
                    giveUp(level, villager, goal);
                    return;
                }
                round.planned = search;
                round.route = search.waypoints;
                round.routeGoal = search.goal;
                round.routeToEdge = search.toEdge;
                round.next = 0;
            }
            // On to the next point; past any she has already come by.
            for (int i = Math.min(round.route.size() - 1, round.next + 3); i >= round.next; i--) {
                if (passed(villager, round.route.get(i))) {
                    round.next = i + 1;
                    break;
                }
            }
            if (round.next >= round.route.size()) {
                // At the end of the way: on into land that has loaded since, or to wherever they've gone.
                round.route = null;
                if (++round.failures >= MAX_FAILURES) giveUp(level, villager, goal);
                return;
            }
            aim = round.route.get(round.next);
        }
        if (round.aim == null || !round.aim.equals(aim)) {
            round.aim = aim;
            round.closest = Double.MAX_VALUE;
            round.waited = 0;
            round.retargetAt = 0;
        }
        if (second && !progresses(villager, round)) {
            // Something in the way that wasn't when the walk was planned: plan it again from here.
            Log.event("ROUTE " + deeds.nameOf(villager) + " held up at " + villager.blockPosition().toShortString()
                    + " on the way to " + aim.toShortString());
            if (round.route != null) heldUp(level, villager, round);
            round.route = null;
            round.planning = null;
            round.aim = null;
            if (++round.failures >= MAX_FAILURES) giveUp(level, villager, goal);
            return;
        }
        // Anything else on their mind would lead them astray. A failed attempt isn't repeated every tick.
        Brain<Villager> brain = villager.getBrain();
        WalkTarget current = brain.getMemory(MemoryModuleType.WALK_TARGET).orElse(null);
        if ((current == null || current != round.target) && level.getGameTime() >= round.retargetAt) {
            round.target = new WalkTarget(round.aim, SPEED, aim == place ? 2 : 0);
            round.retargetAt = level.getGameTime() + 10;
            brain.setMemory(MemoryModuleType.WALK_TARGET, round.target);
        }
        brain.eraseMemory(MemoryModuleType.CANT_REACH_WALK_TARGET_SINCE);
    }

    /** Close enough to a point on the way to go on to the next. */
    private static boolean passed(Villager villager, BlockPos point) {
        return Math.hypot(point.getX() + 0.5 - villager.getX(), point.getZ() + 0.5 - villager.getZ()) < 1.5
                && Math.abs(point.getY() - villager.getY()) < 2.5;
    }

    /**
     * Wedged between a fence and a step, or anywhere else the path finder can't plan from: after
     * half a minute without getting anywhere she steps across to the nearest open ground.
     */
    private boolean unwedge(ServerLevel level, Villager villager, BlockPos toward) {
        Still last = still.get(villager.getUUID());
        long now = level.getGameTime();
        BlockPos at = villager.blockPosition();
        if (last == null || !last.at().closerThan(at, 8)) {
            still.put(villager.getUUID(), new Still(at, now, 0));
            return false;
        }
        if (!last.at().closerThan(at, 2)) {
            // Moving, but still in the same hole as the last time she stepped out of one.
            still.put(villager.getUUID(), new Still(at, now, last.tries()));
            return false;
        }
        if (now - last.since() < WEDGED_TICKS) return false;
        // Toward where she is going; further each time she ends up back in the same hole.
        BlockPos out = stepTo(level, at, Math.min(4 + 3 * last.tries(), 10), toward);
        still.put(villager.getUUID(), new Still(out == null ? at : out, now, last.tries() + 1));
        Log.event("REGISTRAR " + deeds.nameOf(villager) + " is wedged at " + at.toShortString()
                + (out == null ? ", nowhere to step to" : ", steps across to " + out.toShortString()));
        if (out == null) return false;
        villager.getNavigation().stop();
        villager.teleportTo(out.getX() + 0.5, out.getY(), out.getZ() + 0.5);
        return true;
    }

    /**
     * On top of a fence or wall, where one ends up by stepping out of a door onto the garden fence.
     * The game's path finder never plans from there, so they would stand there for good.
     */
    private static boolean isPerched(ServerLevel level, Villager villager) {
        if (!villager.onGround()) return false;
        BlockPos below = BlockPos.containing(villager.getX(), villager.getY() - 0.6, villager.getZ());
        var state = level.getBlockState(below);
        return state.is(net.minecraft.tags.BlockTags.FENCES) || state.is(net.minecraft.tags.BlockTags.WALLS)
                || state.is(net.minecraft.tags.BlockTags.FENCE_GATES);
    }

    /** The open ground within {@code reach} that is nearest {@code toward}, not where she stands. */
    private static BlockPos stepTo(ServerLevel level, BlockPos at, int reach, BlockPos toward) {
        BlockPos out = null;
        for (BlockPos p : BlockPos.betweenClosed(at.offset(-reach, -2, -reach), at.offset(reach, 3, reach))) {
            if (p.distSqr(at) < 2 || !standable(level, p)) continue;
            if (out == null || p.distSqr(toward) < out.distSqr(toward)) out = p.immutable();
        }
        return out;
    }

    private static boolean standable(ServerLevel level, BlockPos pos) {
        BlockPos below = pos.below();
        return level.getFluidState(pos).isEmpty() && level.getFluidState(pos.above()).isEmpty()
                && level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()
                && level.getBlockState(pos.above()).getCollisionShape(level, pos.above()).isEmpty()
                && level.getBlockState(below).isFaceSturdy(level, below, net.minecraft.core.Direction.UP);
    }

    private static boolean progresses(Villager villager, Round round) {
        double distance = Math.sqrt(round.aim.distSqr(villager.blockPosition()));
        if (distance < round.closest - 1) {
            round.closest = distance;
            round.waited = 0;
        } else {
            round.waited++;
        }
        return round.waited < PATIENCE;
    }

    private void giveUp(ServerLevel level, Villager villager, Goal goal) {
        Log.event("REGISTRAR " + deeds.nameOf(villager) + " found no way: " + goal + " from " + villager.blockPosition().toShortString());
        if (goal.villager() != null) skipped.put(new Attempt(villager.getUUID(), goal.villager()), level.getGameTime() + SKIP_TICKS);
        end(villager);
    }

    private static void follow(ServerLevel level, Villager follower, Villager leader) {
        if (!follower.blockPosition().closerThan(leader.blockPosition(), 3) && level.getGameTime() % 10 == 0) {
            follower.getBrain().setMemory(MemoryModuleType.WALK_TARGET, new WalkTarget(leader, SPEED, 2));
        }
        follower.getBrain().eraseMemory(MemoryModuleType.CANT_REACH_WALK_TARGET_SINCE);
    }

    // ---- Dev: the walking test ----

    /** Sends the registrar to every spot of her village in turn, then across it end to end, and logs each walk. */
    private static final class WalkTest {
        UUID registrar;
        final List<Goal> targets = new ArrayList<>();
        int index = -1, arrived, failed;
        long legStart, legLimit, endAtMillis;
        BlockPos from;
    }

    private WalkTest test;

    /**
     * Dev only: sends the registrar to every villager of her village, then every bed, workstation
     * and bell in use, nearest first, then between the two farthest apart, and logs each walk.
     */
    String startWalkTest(ServerLevel level, int minutes) {
        Registrar registrar = store.get().allRegistrars().stream().findFirst().orElse(null);
        Villager villager = registrar == null ? null : Deeds.find(level, registrar.villager());
        Settlement village = registrar == null ? null : census.at(level, registrar.x(), registrar.z());
        if (villager == null || village == null) return "no registrar with a village loaded";
        WalkTest t = new WalkTest();
        t.registrar = villager.getUUID();
        t.endAtMillis = System.currentTimeMillis() + minutes * 60_000L;
        List<Goal> left = new ArrayList<>();
        for (Resident resident : census.residents(village)) {
            Villager other = Deeds.find(level, resident.id());
            if (other != null && other != villager && !resident.dead()) left.add(new Goal(Kind.TEST, other.getUUID(), other.blockPosition(), -1));
        }
        int people = left.size();
        List<BlockPos> road = village.road().stream().map(Census::posOf).toList();
        for (BlockPos spot : road) left.add(new Goal(Kind.TEST, null, spot, -1));
        BlockPos at = villager.blockPosition();
        while (!left.isEmpty()) {
            BlockPos here = at;
            Goal next = left.stream().min(java.util.Comparator.comparingDouble(g -> g.place().distSqr(here))).orElseThrow();
            left.remove(next);
            t.targets.add(next);
            at = next.place();
        }
        BlockPos a = null, b = null;
        for (BlockPos p : road) for (BlockPos q : road) if (a == null || p.distSqr(q) > a.distSqr(b)) { a = p; b = q; }
        if (a != null) for (BlockPos p : List.of(a, b, a)) t.targets.add(new Goal(Kind.TEST, null, p, -1));
        test = t;
        Log.event("WALKTEST start: " + t.targets.size() + " walks: " + people + " villagers, " + road.size() + " spots in use (of "
                + village.spots.size() + "), farthest apart " + (a == null ? 0 : Math.round(Math.sqrt(a.distSqr(b))))
                + " blocks, timebox " + minutes + " min");
        return "started";
    }

    private void testTick(ServerLevel level) {
        WalkTest t = test;
        Villager villager = Deeds.find(level, t.registrar);
        if (villager == null) { endTest(level, "registrar not loaded"); return; }
        if (System.currentTimeMillis() > t.endAtMillis) { endTest(level, "timebox reached"); return; }
        // Keep it a working day, and keep the player beside her so her chunks stay loaded.
        if (level.getOverworldClockTime() % 24000 > 8000) {
            level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack(), "time set 2000");
        }
        if (villager.isSleeping()) villager.stopSleeping();
        if (level.getGameTime() % 20 == 0) {
            for (var player : level.players()) {
                if (player.isSpectator()) player.teleportTo(villager.getX(), villager.getY() + 14, villager.getZ()); // looking down on her
            }
        }
        if (t.index >= 0) {
            Goal goal = t.targets.get(t.index);
            Villager other = goal.villager() == null ? null : Deeds.find(level, goal.villager());
            BlockPos target = other != null ? other.blockPosition() : goal.place();
            Round round = rounds.get(t.registrar);
            long ticks = level.getGameTime() - t.legStart;
            String leg = "WALKTEST " + (t.index + 1) + "/" + t.targets.size() + " " + t.from.toShortString() + " -> "
                    + (other != null ? deeds.nameOf(other) + " at " : "") + target.toShortString()
                    + " (" + Math.round(Math.sqrt(t.from.distSqr(target))) + " blocks): ";
            if (villager.position().distanceTo(net.minecraft.world.phys.Vec3.atBottomCenterOf(target)) <= MEETING_RANGE) {
                t.arrived++;
                Log.event(leg + "ARRIVED in " + ticks / 20 + " s");
            } else if (round == null || round.goal != goal || ticks > t.legLimit) {
                t.failed++;
                Log.event(leg + "FAILED " + (ticks > t.legLimit ? "too slow" : "gave up") + " after " + ticks / 20
                        + " s at " + villager.blockPosition().toShortString() + (villager.isInWater() ? " in water" : ""));
            } else return;
        }
        if (++t.index >= t.targets.size()) { endTest(level, "done"); return; }
        Goal goal = t.targets.get(t.index);
        Villager other = goal.villager() == null ? null : Deeds.find(level, goal.villager());
        BlockPos target = other != null ? other.blockPosition() : goal.place();
        t.from = villager.blockPosition();
        t.legStart = level.getGameTime();
        t.legLimit = 1400 + 20L * Math.round(Math.sqrt(t.from.distSqr(target))); // 70 s, time for a stuck walk to be noticed, plus a block a second
        Round round = new Round();
        round.goal = goal;
        rounds.put(t.registrar, round);
    }

    private void endTest(ServerLevel level, String why) {
        Log.event("WALKTEST end (" + why + "): arrived " + test.arrived + ", failed " + test.failed + ", of "
                + test.targets.size());
        Villager villager = Deeds.find(level, test.registrar);
        if (villager != null) end(villager);
        test = null;
    }

    // ---- On arrival ----

    /** Everything a registrar settles with a villager in front of them. */
    private void meet(ServerLevel level, Settlement village, Villager registrar, Villager other) {
        boolean self = other == registrar;
        BlockPos home = Census.homeOf(level, other);
        if (!other.isBaby() && store.get().deedOf(other.getUUID(), Deed.Kind.BED) == null) {
            if (home != null && !census.isFounded(level, village)) {
                // The bed they sleep in, written down and handed over below.
                deeds.grant(level, other, home, false);
            } else if (level.getGameTime() % 100 < 20) {
                Spot bed = census.bedFor(level, village, other);
                if (bed != null && (self || bed.distance(other.getX(), other.getZ()) <= LEAD_DISTANCE)) {
                    deeds.grant(level, other, Census.posOf(bed), false);
                }
            }
        }
        if (deeds.deliver(level, other) && !self) toss(level, registrar, other);
        skipped.keySet().removeIf(attempt -> attempt.villager().equals(other.getUUID()));
        census.met(other, day(level));
    }

    private void moveIn(ServerLevel level, Settlement village, Villager registrar, Villager other, BlockPos bed) {
        if (!other.isBaby()) {
            if (deeds.grant(level, other, bed, true)) toss(level, registrar, other);
        } else {
            village.beds().stream().filter(b -> Census.posOf(b).equals(bed)).findFirst()
                    .filter(b -> store.get().deedAt(b.x(), b.y(), b.z()) == null)
                    .flatMap(b -> Census.claim(level, b))
                    .ifPresent(pos -> other.getBrain().setMemory(MemoryModuleType.HOME, GlobalPos.of(level.dimension(), pos)));
        }
        Log.event("REGISTRAR led " + deeds.nameOf(other) + " to " + bed.toShortString());
        end(registrar);
    }

    private void bury(ServerLevel level, UUID dead) {
        Resident resident = store.get().resident(dead);
        for (Deed deed : store.get().allDeeds()) {
            if (dead.equals(deed.owner())) deeds.remove(level, deed);
        }
        if (resident != null) {
            census.remove(resident);
            deeds.deaths.noticed(dead);
            Log.event("REGISTRAR noticed the death of " + resident.name());
        }
    }

    /** For show: the deed itself is in the book, so nothing can be lost on the way. */
    private void toss(ServerLevel level, Villager from, Villager to) {
        Vec3 throwing = to.position().subtract(from.position()).scale(0.1);
        ItemEntity item = new ItemEntity(level, from.getX(), from.getEyeY() - 0.3, from.getZ(), new ItemStack(ModItems.DEED),
                throwing.x, 0.2, throwing.z);
        item.setNeverPickUp();
        level.addFreshEntity(item);
        tossed.add(new Tossed(item, to, level.getGameTime() + 15));
        BehaviorUtils.lookAtEntity(from, to);
        BehaviorUtils.lookAtEntity(to, from);
    }

    private void catchTossed(ServerLevel level) {
        for (Tossed toss : List.copyOf(tossed)) {
            if (level.getGameTime() < toss.at()) continue;
            tossed.remove(toss);
            if (toss.to().isAlive()) {
                toss.to().take(toss.item(), 1);
                level.playSound(null, toss.to().blockPosition(), SoundEvents.VILLAGER_YES, SoundSource.NEUTRAL, 1f, 1f);
                level.sendParticles(ParticleTypes.HAPPY_VILLAGER, toss.to().getX(), toss.to().getEyeY(), toss.to().getZ(),
                        6, 0.3, 0.3, 0.3, 0);
            }
            toss.item().discard();
        }
    }
}
