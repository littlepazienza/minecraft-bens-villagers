package bensvillagers;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiPredicate;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Where the water takes someone who drowned: 20 to 50 blocks along the water they went in by, down
 * to its bottom. The rivers of the game stand still, so which way is chance; water that really
 * flows takes them with it. All worked out at once, as nothing floats along for real.
 */
final class Drift {
    private static final int NEAREST = 20, FURTHEST = 50;
    /** Steps along the water, which may wind. */
    private static final int MOST_STEPS = 80;
    private static final int DEEPEST = 64;
    static final int RIVER_DEPTH = 12;
    /** The furthest down a waterfall. */
    private static final int FALL = 12;

    /** @param in where they went into the water @param bed the ground they came to rest in */
    record Rest(BlockPos in, BlockPos bed) {}

    private record Step(BlockPos surface, int steps, Step from) {}

    private Drift() {}

    /** @return null where there is nowhere to go, as in a pond or a well */
    static Rest settle(ServerLevel level, BlockPos at, BiPredicate<ServerLevel, BlockPos> holds) {
        BlockPos in = surfaceAbove(level, isWater(level, at) ? at : at.above());
        if (in == null) return null;
        List<Step> reached = new ArrayList<>();
        for (Step step : flood(level, in).values()) {
            double far = away(in, step.surface());
            if (far >= NEAREST && far <= FURTHEST) reached.add(step);
        }
        Vec3 flow = level.getFluidState(in).getFlow(level, in);
        if (flow.x * flow.x + flow.z * flow.z > 0.001) {
            List<Step> along = reached.stream().filter(s -> (s.surface().getX() - in.getX()) * flow.x
                    + (s.surface().getZ() - in.getZ()) * flow.z > 0).toList();
            if (!along.isEmpty()) reached = new ArrayList<>(along);
        }
        java.util.Random random = new java.util.Random(level.getRandom().nextLong());
        int wanted = NEAREST + random.nextInt(FURTHEST - NEAREST + 1);
        Collections.shuffle(reached, random);
        reached.sort(Comparator.comparingInt(s -> (int) Math.abs(away(in, s.surface()) - wanted)));
        BlockPos deep = null;
        for (Step step : reached) {
            BlockPos bed = bottom(level, step.surface());
            if (bed == null || !holds.test(level, bed)) continue;
            // Not down a flooded cave under the river, unless it is deep everywhere, as at sea.
            if (step.surface().getY() - bed.getY() <= RIVER_DEPTH) return new Rest(in, bed);
            if (deep == null) deep = bed;
        }
        return deep == null ? null : new Rest(in, deep);
    }

    /** The way along the water from where someone went in to above where they lie, every few blocks. */
    static List<BlockPos> way(ServerLevel level, BlockPos in, BlockPos bed, int every) {
        List<BlockPos> way = new ArrayList<>();
        BlockPos start = surfaceAbove(level, in);
        if (start != null) {
            Step end = flood(level, start).get(BlockPos.asLong(bed.getX(), 0, bed.getZ()));
            for (Step s = end; s != null; s = s.from()) if (s == end || s.steps() % every == 0) way.addFirst(s.surface());
        }
        // The water has been dug away or dammed since: straight there, then.
        if (way.isEmpty()) {
            double far = away(in, bed);
            for (int i = 0; i <= far; i += every) {
                way.add(BlockPos.containing(in.getX() + (bed.getX() - in.getX()) * i / far, in.getY(),
                        in.getZ() + (bed.getZ() - in.getZ()) * i / far));
            }
        }
        return way;
    }

    static double away(BlockPos a, BlockPos b) {
        return Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ());
    }

    /** All the water that hangs together with a place, one step for each column, nearest first. */
    private static Map<Long, Step> flood(ServerLevel level, BlockPos start) {
        Map<Long, Step> seen = new HashMap<>();
        ArrayDeque<Step> next = new ArrayDeque<>();
        Step first = new Step(start, 0, null);
        seen.put(BlockPos.asLong(start.getX(), 0, start.getZ()), first);
        next.add(first);
        while (!next.isEmpty()) {
            Step step = next.poll();
            if (step.steps() >= MOST_STEPS) continue;
            for (Direction direction : Direction.Plane.HORIZONTAL) {
                BlockPos beside = step.surface().relative(direction);
                long column = BlockPos.asLong(beside.getX(), 0, beside.getZ());
                if (seen.containsKey(column) || away(start, beside) > FURTHEST + 8 || !level.isLoaded(beside)) continue;
                BlockPos surface = surfaceBeside(level, beside);
                if (surface == null) continue;
                Step found = new Step(surface, step.steps() + 1, step);
                seen.put(column, found);
                next.add(found);
            }
        }
        return seen;
    }

    private static BlockPos surfaceBeside(ServerLevel level, BlockPos beside) {
        // Level or down, never up: a stream that comes down to the river takes nobody up it.
        if (isWater(level, beside)) return beside;
        BlockPos.MutableBlockPos pos = beside.mutable();
        for (int i = 0; i < FALL; i++, pos.move(Direction.DOWN)) {
            if (isWater(level, pos)) return pos.immutable();
            if (!level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()) return null;
        }
        return null;
    }

    private static BlockPos surfaceAbove(ServerLevel level, BlockPos at) {
        if (!isWater(level, at)) return null;
        BlockPos.MutableBlockPos pos = at.mutable();
        for (int i = 0; i < DEEPEST && isWater(level, pos.above()); i++) pos.move(Direction.UP);
        return pos.immutable();
    }

    private static BlockPos bottom(ServerLevel level, BlockPos surface) {
        BlockPos.MutableBlockPos pos = surface.mutable();
        for (int i = 0; i < DEEPEST; i++, pos.move(Direction.DOWN)) if (!isWater(level, pos)) return pos.immutable();
        return null;
    }

    private static boolean isWater(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.getFluidState().is(FluidTags.WATER) && state.getCollisionShape(level, pos).isEmpty();
    }
}
