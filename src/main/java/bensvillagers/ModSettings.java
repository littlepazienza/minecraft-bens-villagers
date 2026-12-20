package bensvillagers;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Client-side mod settings (1.0.0 UX foundation): the player's own display
 * preferences, persisted in {@code config/bens-villagers/settings.properties}
 * next to the client-local names file. Server/audience-wide policy (e.g.
 * whether the map is enabled at all) is a separate, future server-settings
 * file — this class is deliberately client-only concerns: hints, labels,
 * tooltips, contrast, text size.
 *
 * <p>Load/save follow the same rules as VillageStore: tolerant per-key parse,
 * unknown keys ignored, write failures logged and swallowed (settings must
 * never crash the game — worst case defaults apply).
 */
public final class ModSettings {

    private static final Path FILE = Path.of("config", "bens-villagers", "settings.properties");

    private boolean hints = false; // user 2026-12-15: hints default OFF
    private boolean groupLabels = true;
    private boolean hoverTooltips = true;
    private boolean highContrast = false;
    private boolean largeText = false;
    private boolean legend = true;
    private boolean sidebarOpen = true;
    private boolean panelOpen = false;

    private static final ModSettings INSTANCE = new ModSettings();

    /** The live client settings singleton. */
    public static ModSettings get() { return INSTANCE; }

    public boolean hints() { return hints; }
    public boolean groupLabels() { return groupLabels; }
    public boolean hoverTooltips() { return hoverTooltips; }
    public boolean highContrast() { return highContrast; }
    public boolean largeText() { return largeText; }
    public boolean legend() { return legend; }
    public boolean sidebarOpen() { return sidebarOpen; }
    /** Whether the Town Map window's side panel was left open. */
    public boolean panelOpen() { return panelOpen; }

    /** Text-scale multiplier for sidebar/popup text (large-text accessibility). */
    public float textScaleFactor() { return largeText ? 1.3f : 1.0f; }

    public void setHints(boolean v) { hints = v; }
    public void setGroupLabels(boolean v) { groupLabels = v; }
    public void setHoverTooltips(boolean v) { hoverTooltips = v; }
    public void setHighContrast(boolean v) { highContrast = v; }
    public void setLargeText(boolean v) { largeText = v; }
    public void setLegend(boolean v) { legend = v; }
    public void setSidebarOpen(boolean v) { sidebarOpen = v; }

    /** Toggle by stable key ("hints", "groupLabels", ...). Returns the new value. */
    public boolean toggle(String key) {
        boolean v;
        switch (key) {
            case "hints": hints = !hints; v = hints; break;
            case "groupLabels": groupLabels = !groupLabels; v = groupLabels; break;
            case "hoverTooltips": hoverTooltips = !hoverTooltips; v = hoverTooltips; break;
            case "highContrast": highContrast = !highContrast; v = highContrast; break;
            case "largeText": largeText = !largeText; v = largeText; break;
            case "legend": legend = !legend; v = legend; break;
            case "sidebarOpen": sidebarOpen = !sidebarOpen; v = sidebarOpen; break;
            case "panelOpen": panelOpen = !panelOpen; v = panelOpen; break;
            default: return false;
        }
        save();
        return v;
    }

    public boolean valueOf(String key) {
        return switch (key) {
            case "hints" -> hints;
            case "groupLabels" -> groupLabels;
            case "hoverTooltips" -> hoverTooltips;
            case "highContrast" -> highContrast;
            case "largeText" -> largeText;
            case "legend" -> legend;
            case "sidebarOpen" -> sidebarOpen;
            case "panelOpen" -> panelOpen;
            default -> false;
        };
    }

    /** Load from disk if present; tolerant of missing file/keys/bad values. */
    public synchronized boolean load() {
        if (!Files.exists(FILE)) return false;
        Properties props = new Properties();
        try (InputStream in = Files.newInputStream(FILE)) {
            props.load(in);
        } catch (IOException | IllegalArgumentException e) {
            Log.eventError("ModSettings load failed, using defaults: " + FILE, e);
            return false;
        }
        hints = parseBool(props.getProperty("hints"), hints);
        groupLabels = parseBool(props.getProperty("groupLabels"), groupLabels);
        hoverTooltips = parseBool(props.getProperty("hoverTooltips"), hoverTooltips);
        highContrast = parseBool(props.getProperty("highContrast"), highContrast);
        largeText = parseBool(props.getProperty("largeText"), largeText);
        legend = parseBool(props.getProperty("legend"), legend);
        sidebarOpen = parseBool(props.getProperty("sidebarOpen"), sidebarOpen);
        panelOpen = parseBool(props.getProperty("panelOpen"), panelOpen);
        return true;
    }

    /** Persist current values. Failures are logged, never thrown. */
    public synchronized boolean save() {
        try {
            Files.createDirectories(FILE.getParent());
            Properties props = new Properties();
            props.setProperty("hints", Boolean.toString(hints));
            props.setProperty("groupLabels", Boolean.toString(groupLabels));
            props.setProperty("hoverTooltips", Boolean.toString(hoverTooltips));
            props.setProperty("highContrast", Boolean.toString(highContrast));
            props.setProperty("largeText", Boolean.toString(largeText));
            props.setProperty("legend", Boolean.toString(legend));
            props.setProperty("sidebarOpen", Boolean.toString(sidebarOpen));
            props.setProperty("panelOpen", Boolean.toString(panelOpen));
            try (OutputStream out = Files.newOutputStream(FILE)) {
                props.store(out, "bens-villagers client settings (hand-editable)");
            }
            return true;
        } catch (IOException e) {
            Log.eventError("ModSettings save failed: " + FILE, e);
            return false;
        }
    }

    static boolean parseBool(String raw, boolean fallback) {
        if (raw == null) return fallback;
        String v = raw.trim().toLowerCase(java.util.Locale.ROOT);
        if (v.equals("true") || v.equals("1") || v.equals("yes") || v.equals("on")) return true;
        if (v.equals("false") || v.equals("0") || v.equals("no") || v.equals("off")) return false;
        return fallback;
    }
}
