package bensvillagers;

/**
 * Logging for the Bens Villagers mod.
 *
 * <p>Two channels:
 * <ul>
 *   <li>{@link #event(String)} — always on by default. Low-frequency, high-value
 *       events (name loads/saves, persistence failures, acks, join/resync). This
 *       is the server-side audit trail for troubleshooting name persistence.
 *       Disable with {@code -Dbensvillagers.log=false}.</li>
 *   <li>{@link #d(String)} — verbose per-frame diagnostics (layout, perf, terrain,
 *       mouse). OFF by default; enable with {@code -Dbensvillagers.debug=true}.</li>
 * </ul>
 *
 * <p>Every line is prefixed {@code [BensVillagers]} so it's easy to grep from the
 * server's {@code logs/latest.log}.
 */
public final class Log {
    private static final String PREFIX = "[BensVillagers] ";

    /** Always-on event/audit logging (default true; set bensvillagers.log=false to mute). */
    /** On in development, off in released games unless asked for with -Dbensvillagers.log=true. */
    private static final boolean EVENT_LOG = Boolean.parseBoolean(System.getProperty("bensvillagers.log",
            String.valueOf(isDevelopment())));

    private static boolean isDevelopment() {
        try {
            return net.fabricmc.loader.api.FabricLoader.getInstance().isDevelopmentEnvironment();
        } catch (Throwable notInAGame) { // unit tests
            return false;
        }
    }

    /** Verbose per-frame diagnostics (default false; set bensvillagers.debug=true to enable). */
    private static final boolean DEBUG =
            Boolean.parseBoolean(System.getProperty("bensvillagers.debug", "false"));

    /** Current wall-clock timestamp HH:mm:ss, so server + client logs line up. */
    private static String ts() {
        return java.time.LocalTime.now().toString().substring(0, 8);
    }

    private Log() {
    }

    /** Important, low-frequency event — printed in development, or with {@code -Dbensvillagers.log=true}. */
    public static void event(String msg) {
        if (EVENT_LOG) {
            System.out.println(PREFIX + ts() + " " + msg);
        }
    }

    /** Event that carries an exception — prints the message and stack trace. */
    public static void eventError(String msg, Throwable t) {
        if (EVENT_LOG) {
            System.out.println(PREFIX + ts() + " " + msg + (t == null ? "" : (": " + t)));
            if (t != null) {
                t.printStackTrace(System.out);
            }
        }
    }

    /** Verbose per-frame diagnostic — only when {@code bensvillagers.debug=true}. */
    public static void d(String msg) {
        if (DEBUG) {
            System.out.println(PREFIX + ts() + " " + msg);
        }
    }

    /** Print a stack trace only when verbose debug is enabled. */
    public static void t(Throwable t) {
        if (DEBUG) {
            t.printStackTrace();
        }
    }
}
