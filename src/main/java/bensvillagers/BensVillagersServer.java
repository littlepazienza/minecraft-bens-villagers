package bensvillagers;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;

/**
 * Server side of the Bens Villagers mod.
 * Gathers villager + claim data from the overworld and ships it to each
 * connected client over the custom MapPayload packet.
 *
 * <p>Syncs once when a player joins, then re-syncs every 2 seconds (40 ticks)
 * <b>only to players who have the map overlay open</b> — the client sends a
 * {@link MapViewPayload} when the map opens/closes. This avoids re-gathering
 * and re-sending the full snapshot to every player every second while the map
 * is closed, which was tanking server TPS and client FPS.
 *
 * <p>Also owns the per-world {@link VillageStore} (custom village/villager
 * names) which is shipped to clients alongside the map snapshot.
 */
public class BensVillagersServer implements ModInitializer {

    private int ticksSinceSync = 0;
    private VillageStore names;
    /** Players who currently have the map overlay open (UUIDs). */
    private final Set<UUID> openMapPlayers = new HashSet<>();
    /** Biome default name per village id — village centers never move, so compute once. */
    private final Map<Integer, String> biomeNameCache = new HashMap<>();

    @Override
    public void onInitialize() {
        Log.d("[WorldMap] BensVillagersServer.onInitialize() called");

        // Register the payload type on the server too (clients call it in their own
        // initializer). Without this, ServerPlayNetworking.send has no codec for
        // MapPayload and clients never receive the map snapshot.
        MapNetworking.register();

        // Register the town-map block + item eagerly (before datapack/recipe loading),
        // then add it to the Building Blocks creative tab. Wrapped in try/catch so a
        // creative-tab API hiccup can never crash mod initialization.
        ModBlocks.init();
        try {
            CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.BUILDING_BLOCKS).register(output -> {
                output.accept(new ItemStack(ModBlocks.TOWN_MAP));
            });
        } catch (Throwable t) {
            Log.d("[WorldMap] creative tab registration skipped: " + t);
        }

        ServerPlayConnectionEvents.JOIN.register(
                (ServerGamePacketListenerImpl handler, PacketSender sender, MinecraftServer server) -> {
                    ensureNames(server);
                    String name = handler.player.getName().getString();
                    Log.d("[WorldMap] JOIN event fired for " + name);
                    try {
                        ServerLevel world = server.overworld();
                        if (world == null) {
                            Log.d("[WorldMap] JOIN: overworld is null for " + name);
                            return;
                        }
                        MapPayload payload = gatherAndSend(world, handler.player);
                        Log.d("[WorldMap] JOIN: sent " + payload.villagers().size()
                                + " villagers, " + payload.pois().size() + " POIs to " + name);
                    } catch (Throwable t) {
                        Log.d("[WorldMap] JOIN: EXCEPTION gathering data for " + name + ": " + t);
                        Log.t(t);
                    }
                });

        // Track which players have the map open so we only gather + stream the
        // snapshot to clients that actually need it (see MapViewPayload).
        ServerPlayNetworking.registerGlobalReceiver(MapViewPayload.TYPE, (payload, context) -> {
            context.server().execute(() -> {
                UUID id = context.player().getUUID();
                if (payload.open()) {
                    openMapPlayers.add(id);
                    Log.d("[WorldMap] map view OPEN for " + context.player().getName().getString()
                            + " (" + id + ") — will stream map data");
                } else {
                    openMapPlayers.remove(id);
                    Log.d("[WorldMap] map view CLOSED for " + context.player().getName().getString()
                            + " (" + id + ") — stopping map updates");
                }
            });
        });

        // Handle name edits (village / villager / group). Persist to VillageStore so
        // they survive restarts and are visible to every client, then re-broadcast the
        // full MapPayload to every player who has the map open. An ack is sent back to
        // the editing player so the client can confirm the edit actually landed.
        ServerPlayNetworking.registerGlobalReceiver(NameChangePayload.TYPE, (payload, context) -> {
            ServerPlayer editor = context.player();
            context.server().execute(() -> {
                ensureNames(context.server());
                String editorName = editor.getName().getString();
                boolean ok;
                if (payload.kind() == 1) {
                    ok = names.setVillageName(payload.id(), payload.name());
                    Log.d("[WorldMap] NAME village id=" + payload.id() + " name='" + payload.name()
                            + "' edited by " + editorName + " -> " + ok);
                } else if (payload.kind() == 2) {
                    ok = names.setVillagerName(payload.uuid(), payload.name());
                    Log.d("[WorldMap] NAME villager uuid=" + payload.uuid() + " name='" + payload.name()
                            + "' edited by " + editorName + " -> " + ok);
                } else if (payload.kind() == 3) {
                    ok = names.setClusterName(payload.key(), payload.name());
                    Log.d("[WorldMap] NAME group key='" + payload.key() + "' name='" + payload.name()
                            + "' edited by " + editorName + " -> " + ok);
                } else {
                    ok = false;
                }
                // Ack the editing player so the client knows the edit landed (or failed).
                ServerPlayNetworking.send(editor, new NameChangeAckPayload(payload.kind(), payload.id(),
                        payload.uuid(), payload.key(), payload.name(), ok));
                // Only re-broadcast when the edit actually persisted, so clients never
                // receive a stale snapshot that would revert a just-applied edit.
                if (!ok) return;
                PlayerList playerList = context.server().getPlayerList();
                ServerLevel world = context.server().overworld();
                if (world == null) return;
                for (String pname : playerList.getPlayerNamesArray()) {
                    ServerPlayer player = playerList.getPlayerByName(pname);
                    if (player == null) continue;
                    if (!openMapPlayers.contains(player.getUUID())) continue;
                    try {
                        MapPayload p = gatherAndSend(world, player);
                        Log.d("[WorldMap] NAME broadcast: sent " + p.villagers().size()
                                + " villagers to " + pname);
                    } catch (Throwable t) {
                        Log.d("[WorldMap] NAME broadcast EXCEPTION for " + pname + ": " + t);
                    }
                }
            });
        });

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            ensureNames(server);
            ticksSinceSync++;
            if (ticksSinceSync >= 40) {
                ticksSinceSync = 0;
                // No one is looking at a map — skip the gather entirely.
                if (openMapPlayers.isEmpty()) return;
                PlayerList playerList = server.getPlayerList();
                for (String pname : playerList.getPlayerNamesArray()) {
                    ServerPlayer player = playerList.getPlayerByName(pname);
                    if (player == null) continue;
                    if (!openMapPlayers.contains(player.getUUID())) continue;
                    try {
                        ServerLevel world = server.overworld();
                        if (world == null) continue;
                        MapPayload payload = gatherAndSend(world, player);
                        Log.d("[WorldMap] re-sync: sent " + payload.villagers().size()
                                + " villagers to " + pname);
                    } catch (Throwable t) {
                        Log.d("[WorldMap] re-sync: EXCEPTION for " + pname + ": " + t);
                    }
                }
            }
        });
    }

    private void ensureNames(MinecraftServer server) {
        if (names == null) {
            names = new VillageStore(server.getServerDirectory().resolve("worldmap_names.properties"));
            Log.d("[WorldMap] VillageStore at " + names);
        }
    }

    private MapPayload gatherAndSend(ServerLevel world, ServerPlayer player) {
        ServerMapGatherer gatherer = new ServerMapGatherer(world, names, biomeNameCache);
        MapPayload payload = gatherer.buildPayload();
        ServerPlayNetworking.send(player, payload);
        return payload;
    }
}