package bensvillagers;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.NodeEvaluator;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;

/**
 * Whether a villager could walk to a bed at all. Villagers don't climb, so a bed in a loft with
 * only a ladder up to it is no use to them.
 *
 * Asked from the bed's side, by the game's own rules: from which blocks can one step next to the
 * bed, from which to those, and so on. If that comes to an end after a few, the bed is shut off.
 */
final class BedAccess {
    /** This many blocks that lead to the bed, or one this far off: it is not shut off. */
    private static final int ENOUGH = 400, FAR = 24;
    /** The game lets villagers jump down this far. */
    private static final int DROP = 3;

    /** The game's rules, for blocks nobody has walked to yet. */
    private static final class Rules extends WalkNodeEvaluator {
        /** A block one can stand or swim in, or null. */
        Node at(BlockPos pos) {
            PathType type = getCachedPathType(pos.getX(), pos.getY(), pos.getZ());
            float cost = mob.getPathfindingMalus(type);
            if (type == PathType.OPEN || cost < 0) return null;
            Node node = getNode(pos);
            node.type = type;
            node.costMalus = Math.max(node.costMalus, cost);
            return node;
        }
    }

    private BedAccess() {}

    static boolean isShutOff(ServerLevel level, Villager walker, BlockPos bed) {
        return shutInWith(level, walker, bed) != null;
    }

    /**
     * @param walker any grown villager: they all walk alike
     * @return the few blocks from which one can get to a bed that is shut off, or null if it isn't
     */
    static Set<BlockPos> shutInWith(ServerLevel level, Villager walker, BlockPos bed) {
        if (!level.isLoaded(bed)) return null; // seen to once it is
        BlockState state = level.getBlockState(bed);
        if (!state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) return null;
        BlockPos foot = bed.relative(state.getValue(BlockStateProperties.HORIZONTAL_FACING).getOpposite());
        int around = FAR + 4;
        Rules rules = new Rules();
        NodeEvaluator own = walker.getNavigation().getNodeEvaluator();
        rules.setCanOpenDoors(own.canOpenDoors());
        rules.setCanPassDoors(own.canPassDoors());
        rules.setCanFloat(own.canFloat());
        rules.setCanWalkOverFences(own.canWalkOverFences());
        rules.prepare(new PathNavigationRegion(level, bed.offset(-around, -around, -around), bed.offset(around, around, around)), walker);
        try {
            Set<BlockPos> seen = new HashSet<>();
            ArrayDeque<BlockPos> next = new ArrayDeque<>();
            for (BlockPos half : new BlockPos[] {bed, foot}) {
                for (BlockPos beside : BlockPos.betweenClosed(half.offset(-1, -1, -1), half.offset(1, 1, 1))) {
                    if (rules.at(beside) != null && seen.add(beside.immutable())) next.add(beside.immutable());
                }
            }
            Node[] steps = new Node[32];
            while (!next.isEmpty()) {
                BlockPos to = next.poll();
                if (seen.size() >= ENOUGH || Math.abs(to.getX() - bed.getX()) > FAR || Math.abs(to.getZ() - bed.getZ()) > FAR
                        || !level.isLoaded(to)) return null;
                for (BlockPos from : BlockPos.betweenClosed(to.offset(-1, -1, -1), to.offset(1, DROP, 1))) {
                    if (seen.contains(from)) continue;
                    Node node = rules.at(from);
                    if (node != null && leads(rules, steps, node, to)) {
                        seen.add(from.immutable());
                        next.add(from.immutable());
                    }
                }
            }
            return seen;
        } finally {
            rules.done();
        }
    }

    private static boolean leads(Rules rules, Node[] steps, Node from, BlockPos to) {
        int count = rules.getNeighbors(steps, from);
        for (int i = 0; i < count; i++) {
            if (steps[i].x == to.getX() && steps[i].y == to.getY() && steps[i].z == to.getZ()) return true;
        }
        return false;
    }
}
