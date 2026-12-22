package bensvillagers;

import java.util.UUID;

/**
 * What the registrar writes down when a villager on the roll dies, and what has become of them since.
 * The villager themself, to bring back, is kept in a file of its own (see {@link Deaths}).
 *
 * @param x       where their remains, keepsake or holder was last known
 * @param bedY    the y of the bed their deed was for, or {@link #NO_BED}
 * @param day     the day they died
 * @param noted   a registrar has noticed; only then does the record show and a map lead to it
 * @param mapped  a registrar has sold a map to them
 * @param tainted they died as a zombie villager
 * @param holder  the mob carrying their keepsake, or the zombie villager or witch they became
 * @param killer  the player who killed them
 * @param ritual  the day the witch doctor began bringing them back
 * @param known   it is known how they died: someone saw it and told, the inspector has been there, or nothing is left to look into
 * @param found   where their remains lie is known; not so for the drowned, whom the water carried off
 * @param sceneX  where it happened, which stays the same wherever they end up; for the drowned, where they went in
 */
record Death(UUID villager, String name, Cause cause, State state, int x, int y, int z,
             int bedX, int bedY, int bedZ, long day, boolean noted, boolean mapped, boolean tainted,
             UUID holder, UUID killer, String killerName, long ritual,
             boolean known, boolean found, int sceneX, int sceneY, int sceneZ) {

    static final int NO_BED = Integer.MIN_VALUE;

    enum Cause { FELL, DROWNED, ZOMBIE, TURNED, RAID, LAVA, LIGHTNING, PLAYER, OTHER }

    enum State {
        /** Remains in the ground at x, y, z. */
        REMAINS,
        /** A mob holds the keepsake. */
        CARRIED,
        /** A raider got away with the keepsake to the outpost at x, z; it is put in the chest once that is loaded. */
        TAKEN,
        /** In the chest of an outpost, at x, y, z. */
        OUTPOST,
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
                || state == State.TAKEN || state == State.OUTPOST
                || state == State.ZOMBIE_VILLAGER || state == State.WITCH;
    }

    boolean hasBed() {
        return bedY != NO_BED;
    }

    /** Every change goes through here; what isn't named stays as it was. */
    private Death change(State newState, int nx, int ny, int nz, boolean nowNoted, boolean nowMapped, boolean nowTainted,
            UUID newHolder, long ritualDay, boolean nowKnown, boolean nowFound) {
        return new Death(villager, name, cause, newState, nx, ny, nz, bedX, bedY, bedZ, day, nowNoted, nowMapped, nowTainted,
                newHolder, killer, killerName, ritualDay, nowKnown, nowFound, sceneX, sceneY, sceneZ);
    }

    Death with(State newState, int nx, int ny, int nz) {
        return change(newState, nx, ny, nz, noted, mapped, tainted, holder, ritual, known, found);
    }

    Death with(State newState) {
        return with(newState, x, y, z);
    }

    Death heldBy(UUID newHolder) {
        return change(state, x, y, z, noted, mapped, tainted, newHolder, ritual, known, found);
    }

    Death markNoted() {
        return change(state, x, y, z, true, mapped, tainted, holder, ritual, known, found);
    }

    Death markMapped() {
        return change(state, x, y, z, noted, true, tainted, holder, ritual, known, found);
    }

    Death markKnown() {
        return change(state, x, y, z, noted, mapped, tainted, holder, ritual, true, found);
    }

    Death markFound() {
        return change(state, x, y, z, noted, mapped, tainted, holder, ritual, known, true);
    }

    /** The water took them from where they went in to where they lie, and nobody knows where that is. */
    Death driftedTo(int rx, int ry, int rz, int inX, int inY, int inZ) {
        return new Death(villager, name, cause, State.REMAINS, rx, ry, rz, bedX, bedY, bedZ, day, noted, mapped, tainted,
                holder, killer, killerName, ritual, known, false, inX, inY, inZ);
    }

    Death tainted(int nx, int ny, int nz) {
        return change(State.REMAINS, nx, ny, nz, noted, mapped, true, null, ritual, known, found);
    }

    Death ritualOn(long ritualDay, int ax, int ay, int az) {
        return change(State.RITUAL, ax, ay, az, noted, mapped, tainted, holder, ritualDay, known, found);
    }

    /** Their remains lie somewhere nobody has found yet. */
    boolean lost() {
        return !found && state == State.REMAINS;
    }

    String write() {
        String flags = (noted ? "N" : "") + (mapped ? "M" : "") + (tainted ? "T" : "")
                + (known ? "K" : "") + (found ? "F" : "") + "@" + sceneX + ";" + sceneY + ";" + sceneZ;
        return cause + "," + state + "," + x + "," + y + "," + z + "," + bedX + "," + bedY + "," + bedZ + ","
                + day + "," + flags + "," + (holder == null ? "-" : holder) + "," + (killer == null ? "-" : killer)
                + "," + (killerName == null ? "-" : killerName) + "," + ritual + "," + name;
    }

    /** @throws IllegalArgumentException if the line is not a death's */
    static Death parse(UUID villager, String line) {
        String[] p = line.split(",", 15);
        if (p.length != 15) throw new IllegalArgumentException(line);
        int x = Integer.parseInt(p[2]), y = Integer.parseInt(p[3]), z = Integer.parseInt(p[4]);
        // Before there were inspectors, a death in the book had its cause and place with it.
        String[] flags = p[9].split("@", 2);
        boolean old = flags.length < 2, noted = flags[0].contains("N");
        String[] scene = old ? new String[] {p[2], p[3], p[4]} : flags[1].split(";", 3);
        if (scene.length != 3) throw new IllegalArgumentException(line);
        return new Death(villager, p[14], Cause.valueOf(p[0]), State.valueOf(p[1]), x, y, z,
                Integer.parseInt(p[5]), Integer.parseInt(p[6]), Integer.parseInt(p[7]), Long.parseLong(p[8]),
                noted, flags[0].contains("M"), flags[0].contains("T"),
                p[10].equals("-") ? null : UUID.fromString(p[10]), p[11].equals("-") ? null : UUID.fromString(p[11]),
                p[12].equals("-") ? null : p[12], Long.parseLong(p[13]),
                old ? noted : flags[0].contains("K"), old || flags[0].contains("F"),
                Integer.parseInt(scene[0]), Integer.parseInt(scene[1]), Integer.parseInt(scene[2]));
    }
}
