package bensvillagers;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Shared registry of client-committed edits awaiting server acknowledgement.
 *
 * <p>While an edit is pending, the client keeps its optimistic local value and
 * prevents incoming server MapPayloads from reverting it. The edit is retried
 * automatically until an ack ({@link NameChangeAckPayload} or
 * {@link RegionEditAckPayload}) confirms persistence.
 *
 * <p>Tracks two kinds of pending edits: name edits ({@link NameChangePayload})
 * and region edits ({@link RegionEditPayload}).
 */
public final class NameSync {
    private NameSync() {
    }

    /** Composite key for name edits: {@code v:<id>} village, {@code u:<uuid>} villager, {@code r:<uuid>} region. */
    public static String nameKeyOf(int kind, int id, UUID uuid, String key) {
        return switch (kind) {
            case 1 -> "v:" + id;
            case 2 -> "u:" + (uuid == null ? "" : uuid);
            case 3 -> "r:" + (uuid == null ? "" : uuid);
            default -> "?" + kind;
        };
    }

    public static final Map<String, NameSync.PendingEdit> PENDING_NAMES = new ConcurrentHashMap<>();
    public static final Map<UUID, NameSync.PendingEdit> PENDING_REGIONS = new ConcurrentHashMap<>();

    /* ---------- name edits ---------- */

    public static boolean isPendingName(String key) {
        return PENDING_NAMES.containsKey(key);
    }

    public static boolean isPendingVillage(int id) {
        return PENDING_NAMES.containsKey("v:" + id);
    }

    public static boolean isPendingVillager(UUID uuid) {
        return PENDING_NAMES.containsKey("u:" + (uuid == null ? "" : uuid));
    }

    public static void clearPendingName(String key) {
        PENDING_NAMES.remove(key);
    }

    /* ---------- region edits ---------- */

    public static boolean isPendingRegion(UUID id) {
        return PENDING_REGIONS.containsKey(id);
    }

    public static void setPendingRegion(UUID id, RegionEditPayload payload) {
        PENDING_REGIONS.put(id, new PendingEdit(payload, id.toString()));
    }

    public static void clearPendingRegion(UUID id) {
        PENDING_REGIONS.remove(id);
    }

    public static RegionEditPayload pendingRegion(UUID id) {
        NameSync.PendingEdit pe = PENDING_REGIONS.get(id);
        return pe == null ? null : pe.regionPayload();
    }

    /** A pending edit awaiting server acknowledgement. */
    public static final class PendingEdit {
        public final NameChangePayload namePayload;
        public final RegionEditPayload regionPayload;
        public final String key;
        public long lastSentAt;
        public int attempts;

        PendingEdit(NameChangePayload payload, String key) {
            this.namePayload = payload;
            this.regionPayload = null;
            this.key = key;
            this.lastSentAt = System.currentTimeMillis();
        }

        PendingEdit(RegionEditPayload payload, String key) {
            this.namePayload = null;
            this.regionPayload = payload;
            this.key = key;
            this.lastSentAt = System.currentTimeMillis();
        }

        /** Return the region payload if this is a region edit, else null. */
        public RegionEditPayload regionPayload() {
            return regionPayload;
        }

        /** Return the name payload if this is a name edit, else null. */
        public NameChangePayload namePayload() {
            return namePayload;
        }
    }
}
