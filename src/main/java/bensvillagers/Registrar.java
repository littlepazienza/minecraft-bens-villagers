package bensvillagers;

import java.util.UUID;

/**
 * A villager known to work at the Town Map at this position. Saved with the world, because a
 * registrar who merely isn't loaded still keeps the deeds.
 */
record Registrar(UUID villager, int x, int y, int z, String name) {
    /** Blocks around the Town Map, ignoring height, in which its registrar keeps deeds. */
    static final double REACH = 256;

    boolean keeps(int px, int pz) {
        return Math.hypot(x - px, z - pz) <= REACH;
    }

    boolean isAt(int px, int py, int pz) {
        return x == px && y == py && z == pz;
    }

    String write() {
        return x + "," + y + "," + z + "," + name;
    }

    /** @throws IllegalArgumentException if the line is not a registrar's */
    static Registrar parse(UUID villager, String line) {
        String[] p = line.split(",", 4);
        if (p.length != 4) throw new IllegalArgumentException(line);
        return new Registrar(villager, Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]), p[3]);
    }
}
