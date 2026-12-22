package bensvillagers;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** A village as its registrar sees it: the beds, workstations and bells linked by short walks. */
final class Settlement {
    /** A bed, workstation or bell. */
    record Spot(int x, int y, int z, boolean bed) {
        double distance(double px, double pz) {
            return Math.hypot(x - px, z - pz);
        }

        /** A short walk away, and not far above or below: a trial chamber under a village is no part of it. */
        boolean links(int px, int py, int pz) {
            return distance(px, pz) <= VillageComputer.LINK_RANGE && Math.abs(y - py) <= TOWN_HEIGHT;
        }
    }

    final List<Spot> spots;
    /**
     * The spots someone uses: claimed beds and workstations, and bells. The game lets a villager
     * claim only what it can walk to, so these are places one can get to. Beds and workstations
     * nobody uses may be anywhere, a store room or a cellar deep underground.
     */
    Set<Spot> used = Set.of();

    Settlement(List<Spot> spots) {
        this.spots = List.copyOf(spots);
    }

    List<Spot> road() {
        return spots.stream().filter(used::contains).toList();
    }

    /** Whether a spot nobody uses is still part of the town people live in: level with a used one nearby. */
    boolean isInTown(Spot spot) {
        if (used.contains(spot)) return true;
        for (Spot other : used) {
            if (other.links(spot.x(), spot.y(), spot.z())) return true;
        }
        return false;
    }

    static final int TOWN_HEIGHT = 24;

    /** Groups spots by the distance the map uses to tell villages apart, and by height. */
    static List<Settlement> group(Collection<Spot> all) {
        List<Spot> left = new ArrayList<>(all);
        List<Settlement> out = new ArrayList<>();
        while (!left.isEmpty()) {
            List<Spot> found = new ArrayList<>();
            ArrayDeque<Spot> next = new ArrayDeque<>(List.of(left.removeLast()));
            while (!next.isEmpty()) {
                Spot spot = next.poll();
                found.add(spot);
                left.removeIf(other -> other.links(spot.x(), spot.y(), spot.z()) && next.add(other));
            }
            out.add(new Settlement(found));
        }
        return out;
    }

    /** The spots left once those deep under, or high above, a bigger village are taken out. */
    static Set<Spot> withoutDepths(Collection<Spot> all) {
        List<Settlement> groups = group(all);
        Set<Spot> out = new HashSet<>();
        for (Settlement mine : groups) {
            boolean under = groups.stream().anyMatch(other -> other.spots.size() > mine.spots.size()
                    && mine.spots.stream().anyMatch(spot -> other.includes(spot.x(), spot.z())));
            if (!under) out.addAll(mine.spots);
        }
        return out;
    }

    /** Whether a place is linked to this village, height counted. */
    boolean holds(int x, int y, int z) {
        for (Spot spot : spots) if (spot.links(x, y, z)) return true;
        return false;
    }

    List<Spot> beds() {
        return spots.stream().filter(Spot::bed).toList();
    }

    boolean includes(double x, double z) {
        for (Spot spot : spots) if (spot.distance(x, z) <= VillageComputer.LINK_RANGE) return true;
        return false;
    }
}
