package bensvillagers;

/**
 * Controlled debug logging for the Bens Villagers mod.
 *
 * Logging is OFF by default (release builds ship quiet). Pass
 * {@code -Dbensvillagers.debug=true} on the JVM command line to enable the
 * {@code [WorldMap]...} diagnostics during development.
 */
public final class Log {
    private static final boolean DEBUG =
            Boolean.parseBoolean(System.getProperty("bensvillagers.debug", "false"));

    private Log() {
    }

    /** Emit a diagnostic line only when {@code bensvillagers.debug} is true. */
    public static void d(String msg) {
        if (DEBUG) {
            System.out.println(msg);
        }
    }

    /** Print a stack trace only when {@code bensvillagers.debug} is true. */
    public static void t(Throwable t) {
        if (DEBUG) {
            t.printStackTrace();
        }
    }
}
