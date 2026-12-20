package bensvillagers;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * A village as its registrar sees it: the beds, workstations and bells linked by short walks.
 * They are also its road map, as no two neighbors on it are farther apart than villagers find their way.
 */
final class Settlement {
    /** A bed, workstation or bell. */
    record Spot(int x, int y, int z, boolean bed) {
        double distance(double px, double pz) {
            return Math.hypot(x - px, z - pz);
        }
    }

    final List<Spot> spots;

    Settlement(List<Spot> spots) {
        this.spots = List.copyOf(spots);
    }

    /** Groups spots by the same distance the map uses to tell villages apart. */
    static List<Settlement> group(Collection<Spot> all) {
        List<Spot> left = new ArrayList<>(all);
        List<Settlement> out = new ArrayList<>();
        while (!left.isEmpty()) {
            List<Spot> found = new ArrayList<>();
            ArrayDeque<Spot> next = new ArrayDeque<>(List.of(left.removeLast()));
            while (!next.isEmpty()) {
                Spot spot = next.poll();
                found.add(spot);
                left.removeIf(other -> other.distance(spot.x(), spot.z()) <= VillageComputer.LINK_RANGE && next.add(other));
            }
            out.add(new Settlement(found));
        }
        return out;
    }

    List<Spot> beds() {
        return spots.stream().filter(Spot::bed).toList();
    }

    boolean includes(double x, double z) {
        for (Spot spot : spots) if (spot.distance(x, z) <= VillageComputer.LINK_RANGE) return true;
        return false;
    }

    /**
     * The spots to walk by, from the one nearest the start to the one nearest the end. Prefers many
     * short walks to a few long ones. Empty if avoiding the blocked spots leaves no way.
     */
    List<Spot> route(double fromX, double fromZ, double toX, double toZ, Set<Spot> blocked) {
        List<Spot> open = spots.stream().filter(spot -> !blocked.contains(spot)).toList();
        int start = nearest(open, fromX, fromZ), end = nearest(open, toX, toZ);
        if (start < 0) return List.of();
        double[] cost = new double[open.size()];
        int[] previous = new int[open.size()];
        boolean[] done = new boolean[open.size()];
        Arrays.fill(cost, Double.MAX_VALUE);
        cost[start] = 0;
        previous[start] = -1;
        while (!done[end]) {
            int at = -1;
            for (int i = 0; i < cost.length; i++) {
                if (!done[i] && cost[i] < Double.MAX_VALUE && (at < 0 || cost[i] < cost[at])) at = i;
            }
            if (at < 0) return List.of();
            done[at] = true;
            Spot here = open.get(at);
            for (int i = 0; i < cost.length; i++) {
                double d = here.distance(open.get(i).x(), open.get(i).z());
                if (done[i] || d > VillageComputer.LINK_RANGE) continue;
                double next = cost[at] + d + d * d / 24 + 2 * Math.abs(here.y() - open.get(i).y());
                if (next < cost[i]) {
                    cost[i] = next;
                    previous[i] = at;
                }
            }
        }
        List<Spot> way = new ArrayList<>();
        for (int i = end; i >= 0; i = previous[i]) way.add(0, open.get(i));
        return way;
    }

    private static int nearest(List<Spot> spots, double x, double z) {
        int best = -1;
        for (int i = 0; i < spots.size(); i++) {
            if (best < 0 || spots.get(i).distance(x, z) < spots.get(best).distance(x, z)) best = i;
        }
        return best;
    }
}
