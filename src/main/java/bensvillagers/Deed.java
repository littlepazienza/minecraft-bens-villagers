package bensvillagers;

import java.util.UUID;

/**
 * A deed in use: one bed or workstation kept for one villager, or for nobody when
 * {@code owner} is null. The position of a bed is its head.
 *
 * @param name the owner's name when the deed was written, for when they aren't loaded
 * @param delivered whether a registrar has brought it to the owner; until then the place is only held for them
 */
record Deed(int x, int y, int z, Kind kind, UUID owner, String name, boolean delivered) {
    enum Kind { BED, JOB }

    Deed(int x, int y, int z, Kind kind, UUID owner, String name) {
        this(x, y, z, kind, owner, name, true);
    }

    Deed deliver() {
        return new Deed(x, y, z, kind, owner, name);
    }

    boolean isAt(int px, int py, int pz) {
        return x == px && y == py && z == pz;
    }

    /** One line for the world's names file. The name comes last, as it may contain commas. */
    String write() {
        return x + "," + y + "," + z + "," + kind + (delivered ? "" : "*") + "," + (owner == null ? "-" : owner) + "," + name;
    }

    /** @throws IllegalArgumentException if the line is not a deed */
    static Deed parse(String line) {
        String[] p = line.split(",", 6);
        if (p.length != 6) throw new IllegalArgumentException(line);
        return new Deed(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]),
                Kind.valueOf(p[3].replace("*", "")), p[4].equals("-") ? null : UUID.fromString(p[4]), p[5],
                !p[3].endsWith("*"));
    }
}
