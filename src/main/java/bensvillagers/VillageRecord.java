package bensvillagers;

import java.util.UUID;

/**
 * One server-owned named village area.
 *
 * <p>Unlike the server-computed villages (re-derived every sync from POI
 * connectivity and keyed by a derived {@code int}), a {@code VillageRecord} is a
 * durable resource: it has a stable {@link #id()} (UUID), a user-editable name
 * and center, persisted server-side by {@link VillageStore} into
 * {@code worldmap_names.properties} as {@code village.<uuid>.name/.cx/.cz}.
 * Radius is computed from POIs every sync and is NEVER persisted (an older
 * {@code .radius} line in the file is ignored on load).
 *
 * <p>Villagers and POIs are never locked into a village — villagers still claim
 * beds/jobsites/bells directly, and computed villages (for villager grouping and
 * low-zoom aggregation) are separate from these named resources. A village is just
 * named map geography: a labeled zone the player can rename, move, resize or
 * delete, and the source of truth for a village's display name.
 */
public record VillageRecord(
        UUID id,
        String name,
        double centerX,
        double centerZ,
        double radius
) {
    /** Default radius (blocks) for a village created by the algorithm. */
    public static final double DEFAULT_RADIUS = 64.0;

    /** Default name for an algorithm-created village (numbered on the server). */
    public static String defaultName(int n) {
        return "Village " + n;
    }
}
