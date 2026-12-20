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
    /** Passing this near a spot on the way is enough, as some are behind walls. */
    private static final double PASSING_RANGE = 10;
    /** Farther than this a villager may not find a bed alone, so the registrar leads them there. */
    private static final double LEAD_DISTANCE = 64;
    /** The game makes villagers give up their job or bed when they are too far from it. */
    private static final double HOME_DISTANCE = 60;
    private static final double DIRECT_DISTANCE = 32;
    private static final float SPEED = 0.6f;
    private static final int PATIENCE = 12, MAX_FAILURES = 5, SKIP_TICKS = 24000, SHORE_REACH = 10;

    private enum Kind { VISIT, BURY, LEAD, RETURN }

    /** @param villager whom to visit, whose deed to end, or whom to lead; null for a return
     *  @param urgency lower is more pressing */
    private record Goal(Kind kind, UUID villager, BlockPos place, int urgency) {}

    private static final class Round {
        Goal goal;
        List<Spot> way;
        final Set<Spot> blocked = new HashSet<>();
        WalkTarget target;
        BlockPos aim;
        /** In water: the bank they are climbing out at, and banks that didn't work. */
        BlockPos shore;
        final Set<BlockPos> badShores = new HashSet<>();
        double closest;
        int waited, failures, unreachable;
        long retargetAt;
    }

    private record Attempt(UUID registrar, UUID villager) {}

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
    }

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

    private void end(Villager villager) {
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
        Goal goal = round.goal;
        Villager other = goal.kind() == Kind.VISIT || goal.kind() == Kind.LEAD ? Deeds.find(level, goal.villager()) : null;
        BlockPos place = goal.kind() == Kind.VISIT && other != null ? other.blockPosition() : goal.place();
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

        // Straight there from nearby, else by way of the next spot on the road map.
        BlockPos aim = place;
        if (villager.isInWater() && !villager.blockPosition().closerThan(place, MEETING_RANGE)) {
            // Out of the water first, on the side they are heading for.
            if (round.shore == null) round.shore = shoreNear(level, villager, place, round.badShores);
            if (round.shore != null) aim = round.shore;
        } else {
            round.shore = null;
            round.badShores.clear();
        }
        if (round.shore != null && aim == round.shore) {
            // nothing more to plan until they are ashore
        } else if (far(villager, place, DIRECT_DISTANCE)) {
            if (round.way == null) {
                round.way = new ArrayList<>(village.route(villager.getX(), villager.getZ(), place.getX(), place.getZ(), round.blocked));
            }
            while (!round.way.isEmpty() && !far(villager, Census.posOf(round.way.getFirst()), PASSING_RANGE)) round.way.removeFirst();
            if (!round.way.isEmpty()) aim = Census.posOf(round.way.getFirst());
        } else {
            round.way = null;
        }
        if (round.aim == null || !round.aim.closerThan(aim, 3)) {
            round.aim = aim;
            round.closest = Double.MAX_VALUE;
            round.waited = 0;
            round.retargetAt = 0;
        }
        if (second && aim == place && cannotReach(villager, place)) {
            if (++round.unreachable >= 3) {
                giveUp(level, villager, goal);
                return;
            }
        } else if (second) round.unreachable = 0;
        boolean stuck = second && !progresses(villager, round);
        if (stuck && round.shore != null && aim == round.shore) {
            // That bank is too steep. Try another; being stuck in a river is no reason to give up on anyone.
            round.badShores.add(round.shore);
            round.shore = null;
            round.waited = 0;
            round.closest = Double.MAX_VALUE;
            if (round.badShores.size() >= MAX_FAILURES) {
                Log.event("REGISTRAR " + deeds.nameOf(villager) + " can't climb out of the water at "
                        + villager.blockPosition().toShortString());
                giveUp(level, villager, goal);
                return;
            }
        } else if (stuck) {
            round.failures++;
            round.waited = 0;
            round.closest = Double.MAX_VALUE;
            if (round.way != null && !round.way.isEmpty()) {
                round.blocked.add(round.way.getFirst());
                round.way = null;
            } else {
                round.failures = MAX_FAILURES;
            }
            if (round.failures >= MAX_FAILURES) {
                giveUp(level, villager, goal);
                return;
            }
        }
        if (round.shore != null && aim == round.shore) {
            // Path finding from water often finds nothing: swim straight for the bank and climb out.
            BlockPos shore = round.shore;
            villager.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            villager.getNavigation().stop();
            villager.getMoveControl().setWantedPosition(shore.getX() + 0.5, shore.getY(), shore.getZ() + 0.5, 1.0);
            if (Math.hypot(shore.getX() + 0.5 - villager.getX(), shore.getZ() + 0.5 - villager.getZ()) < 2.5
                    || villager.horizontalCollision) villager.getJumpControl().jump();
            villager.getLookControl().setLookAt(shore.getX() + 0.5, shore.getY() + 1, shore.getZ() + 0.5);
            return;
        }
        // Anything else on their mind would lead them astray. A failed attempt isn't repeated every tick.
        Brain<Villager> brain = villager.getBrain();
        WalkTarget current = brain.getMemory(MemoryModuleType.WALK_TARGET).orElse(null);
        if ((current == null || current != round.target) && level.getGameTime() >= round.retargetAt) {
            round.target = new WalkTarget(round.aim, SPEED, 2);
            round.retargetAt = level.getGameTime() + 10;
            brain.setMemory(MemoryModuleType.WALK_TARGET, round.target);
        }
        brain.eraseMemory(MemoryModuleType.CANT_REACH_WALK_TARGET_SINCE);
    }

    /**
     * The nearest dry block to stand on, at most one step above the water, that leads toward
     * {@code toward}. Null if there is none in reach.
     */
    private static BlockPos shoreNear(ServerLevel level, Villager villager, BlockPos toward, Set<BlockPos> bad) {
        BlockPos at = villager.blockPosition();
        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int dx = -SHORE_REACH; dx <= SHORE_REACH; dx++) {
            for (int dz = -SHORE_REACH; dz <= SHORE_REACH; dz++) {
                for (int dy = -1; dy <= 1; dy++) {
                    p.set(at.getX() + dx, at.getY() + dy, at.getZ() + dz);
                    if (bad.contains(p) || !standable(level, p)) continue;
                    double score = Math.sqrt(p.distSqr(at)) + 0.3 * Math.sqrt(p.distSqr(toward));
                    if (score < bestScore) {
                        bestScore = score;
                        best = p.immutable();
                    }
                }
            }
        }
        return best;
    }

    private static boolean standable(ServerLevel level, BlockPos pos) {
        BlockPos below = pos.below();
        return level.getFluidState(pos).isEmpty() && level.getFluidState(pos.above()).isEmpty()
                && level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()
                && level.getBlockState(pos.above()).getCollisionShape(level, pos.above()).isEmpty()
                && level.getBlockState(below).isFaceSturdy(level, below, net.minecraft.core.Direction.UP);
    }

    /**
     * The game's own path finder found no way all the way there, e.g. to a bed under a river:
     * following its best try would only take them to the nearest point, often the water above.
     */
    private static boolean cannotReach(Villager villager, BlockPos place) {
        net.minecraft.world.level.pathfinder.Path path = villager.getNavigation().getPath();
        return path != null && path.getTarget().closerThan(place, 3) && !path.canReach()
                && path.getEndNode() != null && path.getEndNode().asBlockPos().distSqr(place) > MEETING_RANGE * MEETING_RANGE;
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
