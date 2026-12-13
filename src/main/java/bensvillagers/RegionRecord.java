package bensvillagers;

import java.util.UUID;

/**
 * One server-owned group / region of POIs.
 *
 * <p>Regions are the durable, editable replacement for the old client-recomputed
 * "clusters". A region has a stable {@link #id()} (UUID) so renames and moves
 * survive POI churn and server restarts. Its {@link #centerX()}/{@link #centerZ()}
 * and {@link #radius()} define a circular area; any POI within that radius (or
 * nearest to the center when no region is close enough) belongs to it.
 *
 * <p>Persisted server-side by {@link VillageStore} (the sole writer) into {@code worldmap_names.properties}
 * as {@code region.<uuid>.name / .cx / .cz / .radius}, so the file is hand-editable.
 */
public record RegionRecord(
        UUID id,
        String name,
        double centerX,
        double centerZ,
        double radius
) {
    /** Default radius (blocks) for a region created by the algorithm. */
    public static final double DEFAULT_RADIUS = 48.0;

    /** Default name for an algorithm-created region (numbered on the server). */
    public static String defaultName(int n) {
        return "Area " + n;
    }
}
