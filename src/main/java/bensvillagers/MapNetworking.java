package bensvillagers;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;

public class MapNetworking {
    private static boolean registered = false;

    public static void register() {
        // On a client, BOTH the main (integrated server) and client entrypoints run, so this
        // can be invoked twice in the same JVM. The payload registry throws if a type is
        // registered twice, so guard it.
        if (registered) return;
        registered = true;

        PayloadTypeRegistry.serverboundPlay().register(MapPayload.TYPE, MapPayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(MapPayload.TYPE, MapPayload.CODEC);

        // Server -> client: tells the client to open the map overlay (block right-click).
        PayloadTypeRegistry.clientboundPlay().register(OpenMapPayload.TYPE, OpenMapPayload.CODEC);

        // Client -> server: tells the server whether this player's map overlay is open,
        // so the server only gathers + streams map data to players who need it.
        PayloadTypeRegistry.serverboundPlay().register(MapViewPayload.TYPE, MapViewPayload.CODEC);

        // Client -> server: rename a village / villager / group. Server persists via
        // VillageStore and re-broadcasts MapPayload to all open-map players.
        PayloadTypeRegistry.serverboundPlay().register(NameChangePayload.TYPE, NameChangePayload.CODEC);

        // Server -> client: acknowledges whether a name edit was persisted (ok=true)
        // or could not be stored (ok=false). Drives the client's save/retry logic.
        PayloadTypeRegistry.clientboundPlay().register(NameChangeAckPayload.TYPE, NameChangeAckPayload.CODEC);

        // Client -> server: edit a region (rename / recenter / resize). Server persists
        // via VillageStore and re-broadcasts MapPayload to all open-map players.
        PayloadTypeRegistry.serverboundPlay().register(RegionEditPayload.TYPE, RegionEditPayload.CODEC);

        // Server -> client: acknowledges whether a region edit was persisted (ok=true)
        // or could not be stored (ok=false). Drives the client's save/retry logic.
        PayloadTypeRegistry.clientboundPlay().register(RegionEditAckPayload.TYPE, RegionEditAckPayload.CODEC);

        // Server -> client: the player opened a deed book.
        PayloadTypeRegistry.clientboundPlay().register(OpenDeedBookPayload.TYPE, OpenDeedBookPayload.CODEC);

        // Client -> server: format-version handshake on join. Servers use it to
        // withhold MapPayloads from pre-versioning clients instead of letting
        // them disconnect on decode (2026-12-12 compat requirement).
        PayloadTypeRegistry.serverboundPlay().register(ModHelloPayload.TYPE, ModHelloPayload.CODEC);
    }
}