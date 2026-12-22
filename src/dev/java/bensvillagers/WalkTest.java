package bensvillagers;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.phys.Vec3;

/**
 * Sends the registrar to every villager of her village, then every bed, workstation and bell in
 * use, nearest first, then between the two farthest apart, and logs each walk.
 */
final class WalkTest {
    private record Target(UUID villager, BlockPos place) {}

    private static WalkTest test;

    private final UUID registrar;
    private final List<Target> targets = new ArrayList<>();
    private final long endAtMillis;
    private int index = -1, arrived, failed;
    private long legStart, legLimit;
    private BlockPos from;
    private Object walk;

    private WalkTest(UUID registrar, int minutes) {
        this.registrar = registrar;
        this.endAtMillis = System.currentTimeMillis() + minutes * 60_000L;
    }

    private static Rounds rounds() {
        return VillagerHooks.deeds == null ? null : VillagerHooks.deeds.rounds;
    }

    static String start(ServerLevel level, int minutes) {
        Rounds rounds = rounds();
        if (rounds == null) return "no deeds";
        Registrar registrar = rounds.store.get().allRegistrars().stream().findFirst().orElse(null);
        Villager villager = registrar == null ? null : Deeds.find(level, registrar.villager());
        Settlement village = registrar == null ? null : rounds.census.at(level, registrar.x(), registrar.z());
        if (villager == null || village == null) return "no registrar with a village loaded";
        WalkTest t = new WalkTest(villager.getUUID(), minutes);
        List<Target> left = new ArrayList<>();
        for (Resident resident : rounds.census.residents(village)) {
            Villager other = Deeds.find(level, resident.id());
            if (other != null && other != villager && !resident.dead()) left.add(new Target(other.getUUID(), other.blockPosition()));
        }
        int people = left.size();
        List<BlockPos> road = village.road().stream().map(Census::posOf).toList();
        for (BlockPos spot : road) left.add(new Target(null, spot));
        BlockPos at = villager.blockPosition();
        while (!left.isEmpty()) {
            BlockPos here = at;
            Target next = left.stream().min(Comparator.comparingDouble(g -> g.place().distSqr(here))).orElseThrow();
            left.remove(next);
            t.targets.add(next);
            at = next.place();
        }
        BlockPos a = null, b = null;
        for (BlockPos p : road) for (BlockPos q : road) if (a == null || p.distSqr(q) > a.distSqr(b)) { a = p; b = q; }
        if (a != null) for (BlockPos p : List.of(a, b, a)) t.targets.add(new Target(null, p));
        test = t;
        Log.event("WALKTEST start: " + t.targets.size() + " walks: " + people + " villagers, " + road.size() + " spots in use (of "
                + village.spots.size() + "), farthest apart " + (a == null ? 0 : Math.round(Math.sqrt(a.distSqr(b))))
                + " blocks, timebox " + minutes + " min");
        return "started";
    }

    static void tick(ServerLevel level) {
        if (test != null && rounds() != null) test.step(level, rounds());
    }

    private void step(ServerLevel level, Rounds rounds) {
        Villager villager = Deeds.find(level, registrar);
        if (villager == null) { end(level, rounds, "registrar not loaded"); return; }
        if (System.currentTimeMillis() > endAtMillis) { end(level, rounds, "timebox reached"); return; }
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
        if (index >= 0) {
            Target goal = targets.get(index);
            Villager other = goal.villager() == null ? null : Deeds.find(level, goal.villager());
            BlockPos target = other != null ? other.blockPosition() : goal.place();
            long ticks = level.getGameTime() - legStart;
            String leg = "WALKTEST " + (index + 1) + "/" + targets.size() + " " + from.toShortString() + " -> "
                    + (other != null ? rounds.deeds.nameOf(other) + " at " : "") + target.toShortString()
                    + " (" + Math.round(Math.sqrt(from.distSqr(target))) + " blocks): ";
            if (villager.position().distanceTo(Vec3.atBottomCenterOf(target)) <= Rounds.MEETING_RANGE) {
                arrived++;
                Log.event(leg + "ARRIVED in " + ticks / 20 + " s");
            } else if (!rounds.onTestWalk(registrar, walk) || ticks > legLimit) {
                failed++;
                Log.event(leg + "FAILED " + (ticks > legLimit ? "too slow" : "gave up") + " after " + ticks / 20
                        + " s at " + villager.blockPosition().toShortString() + (villager.isInWater() ? " in water" : ""));
            } else return;
        }
        if (++index >= targets.size()) { end(level, rounds, "done"); return; }
        Target goal = targets.get(index);
        Villager other = goal.villager() == null ? null : Deeds.find(level, goal.villager());
        BlockPos target = other != null ? other.blockPosition() : goal.place();
        from = villager.blockPosition();
        legStart = level.getGameTime();
        legLimit = 1400 + 20L * Math.round(Math.sqrt(from.distSqr(target))); // 70 s, time for a stuck walk to be noticed, plus a block a second
        walk = rounds.sendOnTestWalk(registrar, goal.villager(), goal.place());
    }

    private void end(ServerLevel level, Rounds rounds, String why) {
        Log.event("WALKTEST end (" + why + "): arrived " + arrived + ", failed " + failed + ", of " + targets.size());
        Villager villager = Deeds.find(level, registrar);
        if (villager != null) rounds.endTestWalk(villager);
        test = null;
    }
}
