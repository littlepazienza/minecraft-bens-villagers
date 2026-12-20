package bensvillagers;

import java.util.UUID;

/**
 * What the registrar writes down when a villager with a deed dies, and what has become of them since.
 * The villager themself, to bring back, is kept in a file of its own (see {@link Deaths}).
 *
 * @param x       where their remains, keepsake or holder was last known; while carried, where they died
 * @param bedY    the y of the bed their deed was for, or {@link #NO_BED}
 * @param day     the day they died
 * @param noted   a registrar has noticed; only then does the record show and a map lead to it
 * @param mapped  a registrar has sold a map to them
 * @param tainted they died as a zombie villager
 * @param holder  the mob carrying their keepsake, or the zombie villager or witch they became
 * @param killer  the player who killed them
 * @param ritual  the day the witch doctor began bringing them back
 */
record Death(UUID villager, String name, Cause cause, State state, int x, int y, int z,
             int bedX, int bedY, int bedZ, long day, boolean noted, boolean mapped, boolean tainted,
             UUID holder, UUID killer, String killerName, long ritual) {

    static final int NO_BED = Integer.MIN_VALUE;

    enum Cause { FELL, DROWNED, ZOMBIE, TURNED, RAID, LAVA, LIGHTNING, PLAYER, OTHER }

    enum State {
        /** Remains in the ground at x, y, z. */
        REMAINS,
        /** A mob holds the keepsake. */
        CARRIED,
        /** The keepsake lies on the ground. */
        LOOSE,
        /** Alive as a zombie villager. */
        ZOMBIE_VILLAGER,
        /** Alive as a witch. */
        WITCH,
        /** Nothing is left. */
        GONE,
        /** Someone has the keepsake. */
        RECOVERED,
        /** The witch doctor is bringing them back, at the altar at x, y, z. */
        RITUAL,
        /** Alive again. */
        BACK
    }

    /** Whether there is still something to find. */
    boolean open() {
        return state == State.REMAINS || state == State.CARRIED || state == State.LOOSE
                || state == State.ZOMBIE_VILLAGER || state == State.WITCH;
    }

    boolean hasBed() {
        return bedY != NO_BED;
    }

    Death with(State newState, int nx, int ny, int nz) {
        return new Death(villager, name, cause, newState, nx, ny, nz, bedX, bedY, bedZ, day, noted, mapped, tainted,
                holder, killer, killerName, ritual);
    }

    Death with(State newState) {
        return with(newState, x, y, z);
    }

    Death heldBy(UUID newHolder) {
        return new Death(villager, name, cause, state, x, y, z, bedX, bedY, bedZ, day, noted, mapped, tainted,
                newHolder, killer, killerName, ritual);
    }

    Death markNoted() {
        return new Death(villager, name, cause, state, x, y, z, bedX, bedY, bedZ, day, true, mapped, tainted,
                holder, killer, killerName, ritual);
    }

    Death markMapped() {
        return new Death(villager, name, cause, state, x, y, z, bedX, bedY, bedZ, day, noted, true, tainted,
                holder, killer, killerName, ritual);
    }

    Death tainted(int nx, int ny, int nz) {
        return new Death(villager, name, cause, State.REMAINS, nx, ny, nz, bedX, bedY, bedZ, day, noted, mapped, true,
                null, killer, killerName, ritual);
    }

    Death ritualOn(long ritualDay, int ax, int ay, int az) {
        return new Death(villager, name, cause, State.RITUAL, ax, ay, az, bedX, bedY, bedZ, day, noted, mapped, tainted,
                holder, killer, killerName, ritualDay);
    }

    String write() {
        String flags = (noted ? "N" : "") + (mapped ? "M" : "") + (tainted ? "T" : "");
        return cause + "," + state + "," + x + "," + y + "," + z + "," + bedX + "," + bedY + "," + bedZ + ","
                + day + "," + flags + "," + (holder == null ? "-" : holder) + "," + (killer == null ? "-" : killer)
                + "," + (killerName == null ? "-" : killerName) + "," + ritual + "," + name;
    }

    /** @throws IllegalArgumentException if the line is not a death's */
    static Death parse(UUID villager, String line) {
        String[] p = line.split(",", 15);
        if (p.length != 15) throw new IllegalArgumentException(line);
        return new Death(villager, p[14], Cause.valueOf(p[0]), State.valueOf(p[1]),
                Integer.parseInt(p[2]), Integer.parseInt(p[3]), Integer.parseInt(p[4]),
                Integer.parseInt(p[5]), Integer.parseInt(p[6]), Integer.parseInt(p[7]), Long.parseLong(p[8]),
                p[9].contains("N"), p[9].contains("M"), p[9].contains("T"),
                p[10].equals("-") ? null : UUID.fromString(p[10]), p[11].equals("-") ? null : UUID.fromString(p[11]),
                p[12].equals("-") ? null : p[12], Long.parseLong(p[13]));
    }
}
