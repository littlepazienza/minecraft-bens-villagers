package bensvillagers;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.BookViewScreen;
import net.minecraft.client.gui.screens.MenuScreens;

/**
 * Client side of the Bens Villagers mod.
 *
 * <p>The map is opened by right-clicking the Town Map block (the server sends
 * {@link OpenMapPayload}); it is a full-screen pausing {@link MapScreen} overlay
 * (cursor visible, scroll to zoom, drag to pan, click to select a POI). The server
 * streams map data to the client over the custom MapPayload packet.
 *
 * <p>The M key is a dev/test hotkey that opens the map at the player position; the Town Map block
 * is the player-facing way to open it (town-building vision: map-for-sale via
 * villager profession). See the class javadoc.
 *
 * <p>Name edits are committed through {@link #sendPendingRename}, which keeps the
 * edit pending until the server acks persistence via {@link NameChangeAckPayload}.
 * Edits are retried automatically if the ack doesn't arrive, so a rename never
 * requires multiple edits and never silently disappears.
 */
public class BensVillagersMod implements ClientModInitializer {
    public static final String MOD_ID = "bens-villagers";

    public static final ClientMapData CLIENT_DATA = new ClientMapData();
    public static boolean mapOpen = false;

    /** Latest client-facing result of the most recent rename ack (null if none pending display). */
    public static volatile String ackMsg = null;
    /** Absolute time the {@link #ackMsg} should remain visible. */
    public static volatile long ackUntil = 0;

    public void onInitializeClient() {
        // Client display settings (hints/labels/tooltips/contrast/text size).
        // Loaded before any screen exists; failures fall back to defaults.
        try {
            ModSettings.get().load();
            bensvillagers.ui.UiTheme.highContrastMode = ModSettings.get().highContrast();
        } catch (Throwable t) {
            Log.eventError("[settings] load failed; defaults apply", t);
        }
        // Register custom payload type so the client knows how to decode the server's map data
        MapNetworking.register();
        MenuScreens.<net.minecraft.world.inventory.AbstractContainerMenu, TownMapScreen>register(ModItems.TOWN_MAP_MENU,
                (menu, inventory, title) -> new TownMapScreen(inventory.player, menu, null));

        ClientPlayNetworking.registerGlobalReceiver(OpenDeedBookPayload.TYPE, (payload, context) ->
                context.client().execute(() -> context.client().setScreenAndShow(
                        new BookViewScreen(new BookViewScreen.BookAccess(payload.pages())))));

        // Compat handshake: announce our wire format on every join so a new
        // server knows it may send us current-format payloads (and an old
        // server simply ignores the unknown channel instead of us dying on
        // its legacy payloads — our decoder is tolerant either way).
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            CLIENT_DATA.reset();
            NameSync.PENDING_NAMES.clear();
            NameSync.PENDING_REGIONS.clear();
            mapOpen = false;
            try {
                sender.sendPacket(new ModHelloPayload(MapPayload.FORMAT_VERSION));
                Log.event("[compat] sent hello formatVersion=" + MapPayload.FORMAT_VERSION);
            } catch (Throwable t) {
                Log.eventError("[compat] hello send failed (old server?) — continuing", t);
            }
        });

        // NOTE: the M keybinding is intentionally NOT registered — the Town Map block
        // is the only way to open the map (town-building vision: map-for-sale via
        // villager profession). See the class javadoc.

        // Listen for map data packets from the server
        ClientPlayNetworking.registerGlobalReceiver(MapPayload.TYPE, (payload, context) -> {
            // The payload arrives on the network thread; schedule application on the client thread
            context.client().submit(() -> {
                Log.d("[WorldMap] CLIENT received payload: "
                        + payload.villagers().size() + " villagers, "
                        + payload.pois().size() + " POIs");
                CLIENT_DATA.set(payload);
            });
        });

        // Open the map overlay when the server tells us the town-map block was right-clicked.
        ClientPlayNetworking.registerGlobalReceiver(OpenMapPayload.TYPE, (payload, context) -> {
            context.client().submit(() -> {
                Log.event("[mapflow] client: OpenMapPayload received -> opening MapScreen at block "
                        + payload.blockX() + "," + payload.blockY() + "," + payload.blockZ());
                openMapAt(context.client(), payload.blockX(), payload.blockZ());
            });
        });

        // Acknowledge a name edit the client committed: ok=true means the server
        // persisted it (edit confirmed, stop retrying); ok=false means the server
        // could not store it (show a clear failure instead of pretending success).
        ClientPlayNetworking.registerGlobalReceiver(NameChangeAckPayload.TYPE, (payload, context) -> {
            context.client().submit(() -> {
                String key = NameSync.nameKeyOf(payload.kind(), payload.id(), payload.uuid(), payload.key());
                NameSync.clearPendingName(key);
                if (payload.ok()) {
                    ackMsg = "Saved '" + payload.name() + "'";
                    // Apply the confirmed name authoritatively so the local view matches the server.
                    ClientMapData d = CLIENT_DATA;
                    if (payload.kind() == 1) {
                        d.villageNames.put(String.valueOf(payload.id()), payload.name());
                    } else if (payload.kind() == 2) {
                        d.villagerNames.put(payload.uuid(), payload.name());
                    } else {
                        d.regionNames.put(payload.uuid(), payload.name());
                    }
                } else {
                    ackMsg = "Save FAILED — server could not store '" + payload.name() + "'";
                }
                ackUntil = System.currentTimeMillis() + (payload.ok() ? 1800 : 4000);
                Log.event("[name] ack kind=" + payload.kind() + " key=" + key + " ok=" + payload.ok()
                        + " name='" + payload.name() + "'");
            });
        });

        // Acknowledge a region edit the client committed: ok=true means the server
        // persisted it (region rename/recenter/resize confirmed); ok=false means the
        // server could not store it.
        ClientPlayNetworking.registerGlobalReceiver(RegionEditAckPayload.TYPE, (payload, context) -> {
            context.client().submit(() -> {
                NameSync.clearPendingRegion(payload.id());
                if (payload.ok()) {
                    ackMsg = "Region saved";
                } else {
                    ackMsg = "Region save FAILED";
                }
                ackUntil = System.currentTimeMillis() + (payload.ok() ? 1800 : 4000);
                Log.event("[region] ack id=" + payload.id() + " ok=" + payload.ok());
            });
        });

        // Dev/test hotkey: M opens the map anchored at the player's position, so the UI
        // can be inspected without walking to a Town Map block. Polled on client tick
        // (edge-triggered) only while no screen is open, so it never fires mid-typing.
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(client -> {
            // Tracks the physical key even while a screen is open, so the press that
            // closes the map cannot immediately reopen it.
            boolean down = com.mojang.blaze3d.platform.InputConstants.isKeyDown(
                    com.mojang.blaze3d.platform.InputConstants.KEY_M);
            if (down && !mKeyWasDown && client.gui.screen() == null && client.player != null) {
                Log.event("[mapflow] client: M hotkey -> opening MapScreen at player position");
                openMapAt(client, client.player.getBlockX(), client.player.getBlockZ());
            }
            mKeyWasDown = down;
            stopStreamingWhenClosed(client);
            DevControl.tick(client);
        });
    }

    private static boolean mKeyWasDown = false;

    /** Once neither Town Map screen is open, tell the server to stop sending map data. */
    private static void stopStreamingWhenClosed(Minecraft client) {
        if (!mapOpen || client.gui.screen() instanceof TownMapScreen
                || client.gui.screen() instanceof MapScreen) return;
        mapOpen = false;
        // Leaving from the map skips the window's own closing, which returns the paper.
        if (client.player != null && client.player.containerMenu instanceof TownMapMenu) client.player.closeContainer();
        if (client.player == null || !ClientPlayNetworking.canSend(MapViewPayload.TYPE)) return;
        ClientPlayNetworking.send(new MapViewPayload(false));
        Log.event("[mapflow] client: MapViewPayload(false) sent to server, map closed");
    }

    /**
     * Opens the map anchored at a block position. Used by the Town Map block
     * ({@link OpenMapPayload}) and the M dev hotkey.
     */
    static void openMapAt(Minecraft client, int blockX, int blockZ) {
        // Anchor this map session to the given block: the current village is
        // pinned to the village containing/nearest it and never changes with
        // scrolling, panning, or payload rebuilds (requirement).
        // Efficiency: re-opening at the SAME block keeps the latched,
        // already-settled identity — instant reopen, no forced Loading.
        boolean sameBlock = CLIENT_DATA.hasOpenAnchor
                && CLIENT_DATA.openAnchorX == blockX
                && CLIENT_DATA.openAnchorZ == blockZ;
        CLIENT_DATA.openAnchorX = blockX;
        CLIENT_DATA.openAnchorZ = blockZ;
        CLIENT_DATA.hasOpenAnchor = true;
        if (!sameBlock) {
            CLIENT_DATA.pinnedVillageUuid = null;
            CLIENT_DATA.pinnedRegionUuid = null;
            CLIENT_DATA.anchorLatched = false;
        }
        CLIENT_DATA.resetVillageIdentitySettle();
        // From the block, the server has already opened the window with its slots.
        if (!(client.gui.screen() instanceof TownMapScreen)) client.setScreenAndShow(new TownMapScreen(client.player));
        mapOpen = true;
        // Tell the server this player wants map data streamed to them.
        ClientPlayNetworking.send(new MapViewPayload(true));
        Log.event("[mapflow] client: MapViewPayload(true) sent to server — map data requested");
    }

    /**
     * Commit a client-side name edit and wait for server confirmation.
     * <p>Stores the edit locally (optimistic) and marks it pending; the server's
     * {@link NameChangeAckPayload} confirms persistence. While pending, the edit is
     * retried automatically every 1.5s (up to 8 times) if no ack arrives, so packet
     * loss never forces the user to redo the edit.
     *
     * @return true if the send was queued (not whether the server persisted it yet)
     */
    public static boolean sendPendingRename(int kind, int id, java.util.UUID uuid, String key, String name) {
        NameChangePayload p = new NameChangePayload(kind, id, uuid, key == null ? "" : key, name == null ? "" : name);
        String k = NameSync.nameKeyOf(kind, id, uuid, p.key());
        NameSync.PendingEdit pe = new NameSync.PendingEdit(p, k);
        pe.lastSentAt = System.currentTimeMillis();
        pe.attempts = 1;
        NameSync.PENDING_NAMES.put(k, pe);
        try {
            ClientPlayNetworking.send(p);
            Log.event("[name] sent kind=" + kind + " key=" + k + " name='" + name + "'");
            return true;
        } catch (Throwable t) {
            Log.eventError("[name] send FAILED kind=" + kind + " key=" + k, t);
            return false;
        }
    }

    /** Commit a client-side region edit and wait for server confirmation. */
    public static boolean sendPendingRegionEdit(RegionEditPayload p) {
        java.util.UUID id = p.id();
        NameSync.setPendingRegion(id, p);
        try {
            ClientPlayNetworking.send(p);
            Log.event("[region] sent id=" + id + " name='" + p.name() + "' center="
                    + Math.round(p.centerX()) + "," + Math.round(p.centerZ())
                    + " radius=" + p.radius());
            return true;
        } catch (Throwable t) {
            Log.eventError("[region] send FAILED id=" + id, t);
            return false;
        }
    }

    /** Resend any pending edit whose last send was more than 1.5s ago and which
     * hasn't exhausted its retry budget. Called each frame while the map is open. */
    public static void tickPendingRenames() {
        long now = System.currentTimeMillis();
        for (NameSync.PendingEdit pe : NameSync.PENDING_NAMES.values()) {
            if (pe.attempts >= 8) continue;
            if (now - pe.lastSentAt < 1500) continue;
            pe.attempts++;
            pe.lastSentAt = now;
            try {
                ClientPlayNetworking.send(pe.namePayload());
                Log.event("[name] retry #" + pe.attempts + " key=" + pe.key);
            } catch (Throwable t) {
                Log.eventError("[name] retry FAILED key=" + pe.key, t);
            }
        }
        for (NameSync.PendingEdit pe : NameSync.PENDING_REGIONS.values()) {
            if (pe.attempts >= 8) continue;
            if (now - pe.lastSentAt < 1500) continue;
            pe.attempts++;
            pe.lastSentAt = now;
            try {
                ClientPlayNetworking.send(pe.regionPayload());
                Log.event("[region] retry #" + pe.attempts + " id=" + pe.key);
            } catch (Throwable t) {
                Log.eventError("[region] retry FAILED id=" + pe.key, t);
            }
        }
    }

    public static Minecraft getClient() {
        return Minecraft.getInstance();
    }
}
