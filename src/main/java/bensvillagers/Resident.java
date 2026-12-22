package bensvillagers;

import java.util.UUID;

/**
 * A villager on the registrar's roll. Saved with the world, so villagers who aren't loaded still count.
 *
 * @param x    where they were last, or for someone dead, the place their deed is for if they had one
 * @param bed  whether they have a bed, with or without a deed
 * @param dead they died, but no registrar has noticed yet
 * @param seen the day a registrar last met them, or -1
 */
record Resident(UUID id, int x, int y, int z, boolean bed, boolean child, boolean dead, long seen, String name) {

    /** Whether anything but their position differs. */
    boolean sameAs(Resident o) {
        return o != null && bed == o.bed && child == o.child && dead == o.dead && seen == o.seen && name.equals(o.name);
    }

    Resident seenOn(long day) {
        return new Resident(id, x, y, z, bed, child, dead, day, name);
    }

    String write() {
        String marks = (bed ? "B" : "") + (child ? "C" : "") + (dead ? "D" : "");
        return x + "," + y + "," + z + "," + marks + "," + seen + "," + name;
    }

    /** @throws IllegalArgumentException if the line is not a resident's */
    static Resident parse(UUID id, String line) {
        String[] p = line.split(",", 6);
        if (p.length != 6) throw new IllegalArgumentException(line);
        return new Resident(id, Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]),
                p[3].contains("B"), p[3].contains("C"), p[3].contains("D"), Long.parseLong(p[4]), p[5]);
    }
}
