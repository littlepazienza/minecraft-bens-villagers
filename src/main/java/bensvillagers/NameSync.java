package bensvillagers;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Shared registry of name edits the client has committed locally but not yet had
 * acknowledged by the server.
 *
 * <p>While an edit is pending, the client keeps its optimistic local value and
 * prevents incoming server MapPayloads from reverting it. The edit is retried
 * automatically until an {@link NameChangeAckPayload} confirms persistence.
 *
 * <p>This class deliberately references only {@link NameChangePayload} (no client
 * GUI/networking classes) so it stays loadable in unit tests.
 */
public final class NameSync {
    private NameSync() {
    }

    /** Composite key: {@code v:<id>} village, {@code u:<uuid>} villager, {@code c:<key>} cluster/group. */
    public static String keyOf(int kind, int id, UUID uuid, String key) {
        return switch (kind) {
            case 1 -> "v:" + id;
            case 2 -> "u:" + (uuid == null ? "" : uuid);
            case 3 -> "c:" + (key == null ? "" : key);
            default -> "?" + kind;
        };
    }

    public static final Map<String, PendingEdit> PENDING = new ConcurrentHashMap<>();

    public static boolean isPendingKey(String key) {
        return PENDING.containsKey(key);
    }

    public static boolean isPendingVillage(int id) {
        return PENDING.containsKey("v:" + id);
    }

    public static boolean isPendingVillager(UUID uuid) {
        return PENDING.containsKey("u:" + (uuid == null ? "" : uuid));
    }

    public static boolean isPendingCluster(String key) {
        return PENDING.containsKey("c:" + (key == null ? "" : key));
    }

    public static void clearPending(String key) {
        PENDING.remove(key);
    }

    /** A rename awaiting server acknowledgement. */
    public static final class PendingEdit {
        public final NameChangePayload payload;
        public final String key;
        public long lastSentAt;
        public int attempts;

        PendingEdit(NameChangePayload payload, String key) {
            this.payload = payload;
            this.key = key;
            this.lastSentAt = System.currentTimeMillis();
        }
    }
}
