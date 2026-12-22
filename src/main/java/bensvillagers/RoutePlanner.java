package bensvillagers;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.NodeEvaluator;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;

/**
 * Plans a whole walk, from where a villager stands to where they are going, however far, the way
 * the game's own path finder plans a short one: the same rules for what can be walked on, stepped
 * up, jumped down and opened, and the same A* search, but with no limit on how far it looks. It
 * only ends at the goal, or once there is truly no way. A few thousand steps of it at a time, so a
 * long search takes a few seconds and never holds up the game.
 *
 * Swimming costs {@link #waterCost} a block, so a bridge well out of the way wins over the river.
 * A dirt path is a little cheaper than open ground, so the roads people build are taken.
 * Chunks that aren't loaded have no ground in them: a goal in one is aimed at where the
 * straight line toward it leaves the loaded land, and planned again from there.
 */
final class RoutePlanner {
    /** What one block of swimming costs, against one of walking. */
    static float waterCost = 40;
    /** What a block along a dirt path costs. */
    static final float PATH_COST = 0.8f;
    /** The most blocks one search looks at before deciding there is no way. */
    static final int MAX_NODES = 150_000;
    /** How long one search may take, in ticks, before deciding there is no way. */
    static final int MAX_TICKS = 2400;
    /** Close enough to the goal: a bed or workstation is a block one stands next to. */
    static final double GOAL_REACH = 2.2;
    /** How far apart the points to walk by are; each step between them is for the game's own path finder. */
    static final int WAYPOINT_EVERY = 5;
    /** The extra cost of a block where she was held up before: it looked walkable and wasn't. */
    static final float TROUBLE_COST = 60;
    /** How far around the start and goal the search may go looking for a way round. */
    private static final int MARGIN = 96;

    enum Status { SEARCHING, FOUND, NO_WAY }

    private record Entry(float f, Node node) {}

    static final class Search {
        final BlockPos from, goal;
        /** The goal was in unloaded land: this only goes as far as the loaded land does. */
        final boolean toEdge;
        private final double reach;
        private final WalkNodeEvaluator evaluator = new WalkNodeEvaluator();
        private final PathNavigationRegion region;
        /** Nodes to look at next, cheapest first; an entry whose node has since been found cheaper is stale. */
        private final PriorityQueue<Entry> open = new PriorityQueue<>(Comparator.comparingDouble(Entry::f));
        private final Node[] neighbors = new Node[32];
        private final Node start;
        Status status = Status.SEARCHING;
        int expanded, ticks, waterBlocks, length;
        long nanos;
        List<BlockPos> waypoints = List.of();
        /** Every block of the walk, and for each waypoint where it is among them. */
        List<BlockPos> path = List.of();
        int[] waypointAt = new int[0];
        private final java.util.Set<BlockPos> trouble;
        String why = "";

        private Search(ServerLevel level, Mob mob, BlockPos from, BlockPos goal, boolean toEdge, java.util.Set<BlockPos> trouble,
                double reach) {
            this.reach = reach;
            this.trouble = trouble;
            this.from = from;
            this.goal = goal;
            this.toEdge = toEdge;
            BlockPos min = new BlockPos(Math.min(from.getX(), goal.getX()) - MARGIN, level.getMinY(), Math.min(from.getZ(), goal.getZ()) - MARGIN);
            BlockPos max = new BlockPos(Math.max(from.getX(), goal.getX()) + MARGIN, level.getMaxY(), Math.max(from.getZ(), goal.getZ()) + MARGIN);
            region = new PathNavigationRegion(level, min, max);
            NodeEvaluator own = mob.getNavigation().getNodeEvaluator();
            evaluator.setCanOpenDoors(own.canOpenDoors());
            evaluator.setCanPassDoors(own.canPassDoors());
            evaluator.setCanFloat(own.canFloat());
            evaluator.setCanWalkOverFences(own.canWalkOverFences());
            evaluator.prepare(region, mob);
            start = evaluator.getStart();
            if (start == null) {
                finish(Status.NO_WAY, "can't start from here");
                return;
            }
            start.g = 0;
            start.h = estimate(start);
            start.f = start.h;
            open.add(new Entry(start.f, start));
        }

        private float estimate(Node node) {
            return node.distanceTo(goal) * PATH_COST;
        }

        /** Searches on for up to {@code budget} nanoseconds. */
        void advance(long budget) {
            if (status != Status.SEARCHING) return;
            ticks++;
            long began = System.nanoTime(), until = began + budget;
            try {
                while (!open.isEmpty()) {
                    if ((expanded & 63) == 0 && System.nanoTime() > until) return;
                    Entry entry = open.poll();
                    Node node = entry.node();
                    if (node.closed || entry.f() > node.f) continue;
                    node.closed = true;
                    expanded++;
                    if (node.distanceTo(goal) <= reach) {
                        found(node);
                        return;
                    }
                    if (expanded >= MAX_NODES || ticks >= MAX_TICKS) {
                        finish(Status.NO_WAY, "looked at " + expanded + " blocks");
                        return;
                    }
                    int count = evaluator.getNeighbors(neighbors, node);
                    for (int i = 0; i < count; i++) {
                        Node next = neighbors[i];
                        if (next.closed) continue;
                        float step = node.distanceTo(next) + next.costMalus;
                        if (onPath(next)) step *= PATH_COST;
                        if (!trouble.isEmpty() && trouble.contains(new BlockPos(next.x, next.y, next.z))) step += TROUBLE_COST;
                        float g = node.g + step;
                        if ((next.cameFrom == null && next != start) || g < next.g) {
                            next.g = g;
                            next.cameFrom = node;
                            next.h = estimate(next);
                            next.f = g + next.h;
                            open.add(new Entry(next.f, next));
                        }
                    }
                }
                finish(Status.NO_WAY, "no way on, " + expanded + " blocks looked at");
            } finally {
                nanos += System.nanoTime() - began;
            }
        }

        private boolean onPath(Node node) {
            return region.getBlockState(new BlockPos(node.x, node.y - 1, node.z)).is(Blocks.DIRT_PATH);
        }

        private void found(Node end) {
            List<Node> nodes = new ArrayList<>();
            for (Node n = end; n != null; n = n.cameFrom) nodes.add(0, n);
            List<BlockPos> points = new ArrayList<>(), all = new ArrayList<>();
            List<Integer> at = new ArrayList<>();
            for (int i = 0; i < nodes.size(); i++) {
                Node n = nodes.get(i);
                all.add(n.asBlockPos());
                if (i == 0) continue;
                if (n.type == PathType.WATER) waterBlocks++;
                if (i % WAYPOINT_EVERY == 0 || i == nodes.size() - 1) {
                    points.add(n.asBlockPos());
                    at.add(i);
                }
            }
            length = nodes.size();
            waypoints = List.copyOf(points);
            path = List.copyOf(all);
            waypointAt = at.stream().mapToInt(Integer::intValue).toArray();
            finish(Status.FOUND, "");
        }

        private void finish(Status status, String why) {
            this.status = status;
            this.why = why;
            open.clear();
            evaluator.done();
        }

        @Override
        public String toString() {
            return from.toShortString() + " -> " + goal.toShortString() + (toEdge ? " (edge of loaded land)" : "") + ": "
                    + (status == Status.FOUND ? length + " blocks, " + waterBlocks + " swimming" : status + " " + why)
                    + ", " + expanded + " looked at in " + ticks + " ticks, " + nanos / 1_000_000 + " ms";
        }
    }

    private RoutePlanner() {}

    /** Begins planning a walk for {@code mob} from where they stand to {@code goal}. */
    static Search plan(ServerLevel level, Mob mob, BlockPos goal, java.util.Set<BlockPos> trouble) {
        return plan(level, mob, goal, trouble, GOAL_REACH);
    }

    /** @param reach how close to the goal is close enough */
    static Search plan(ServerLevel level, Mob mob, BlockPos goal, java.util.Set<BlockPos> trouble, double reach) {
        BlockPos from = mob.blockPosition();
        if (level.isLoaded(goal)) return new Search(level, mob, from, goal, false, trouble, reach);
        return new Search(level, mob, from, edgeToward(level, from, goal), true, trouble, GOAL_REACH);
    }

    /** The last loaded ground on the straight line from {@code from} toward {@code goal}. */
    static BlockPos edgeToward(ServerLevel level, BlockPos from, BlockPos goal) {
        double dx = goal.getX() - from.getX(), dz = goal.getZ() - from.getZ();
        int steps = (int) Math.ceil(Math.hypot(dx, dz));
        BlockPos last = from;
        for (int i = 1; i <= steps; i++) {
            BlockPos p = BlockPos.containing(from.getX() + dx * i / steps, from.getY(), from.getZ() + dz * i / steps);
            if (!level.isLoaded(p)) break;
            last = p;
        }
        // A little short of the very edge, where the ground beyond can't be seen.
        int back = Math.min(8, (int) Math.hypot(last.getX() - from.getX(), last.getZ() - from.getZ()));
        int x = (int) Math.round(last.getX() - dx / Math.max(1, steps) * back);
        int z = (int) Math.round(last.getZ() - dz / Math.max(1, steps) * back);
        return new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
    }
}
