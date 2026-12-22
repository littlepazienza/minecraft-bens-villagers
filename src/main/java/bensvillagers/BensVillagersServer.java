package bensvillagers;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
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
import net.minecraft.world.level.storage.LevelResource;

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
    private final Deeds deeds = new Deeds(() -> names);
    /** Players who currently have the map overlay open (UUIDs). */
    private final Set<UUID> openMapPlayers = new HashSet<>();
    /** Biome default name per village id — village centers never move, so compute once. */
    private final Map<Integer, String> biomeNameCache = new HashMap<>();
    /**
     * Players whose client completed the format handshake (new builds only).
     * MapPayloads/OpenMap are NEVER sent to anyone else: a pre-versioning
     * client would disconnect decoding them. Old clients degrade to vanilla
     * (block right-click does nothing) instead of losing the connection.
     */
    private static final Set<UUID> HELLOED_CLIENTS = java.util.Collections.synchronizedSet(new HashSet<>());

    /** True if this client speaks the current wire format (completed handshake). */
    public static boolean clientCompatible(java.util.UUID playerId) {
        return HELLOED_CLIENTS.contains(playerId);
    }

    @Override
    public void onInitialize() {
        Log.event("BensVillagersServer.onInitialize() called (mod id " + BensVillagersMod.MOD_ID + ")");

        // Register the payload type on the server too (clients call it in their own
        // initializer). Without this, ServerPlayNetworking.send has no codec for
        // MapPayload and clients never receive the map snapshot.
        MapNetworking.register();

        // Register the town-map block + item eagerly (before datapack/recipe loading),
        // then add it to the Building Blocks creative tab. Wrapped in try/catch so a
        // creative-tab API hiccup can never crash mod initialization.
        ModBlocks.init();
        ModItems.init();
        ModVillagers.init();
        VillagerHooks.init(deeds);
        UseItemCallback.EVENT.register(deeds::read);
        // The death is written down before the deeds are let go, while the bed is still theirs.
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            deeds.deaths.died(entity, source);
            deeds.lost(entity);
        });
        ServerLivingEntityEvents.MOB_CONVERSION.register((before, after, context) -> {
            deeds.deaths.converted(before, after);
            deeds.lost(before);
        });
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents.ENTITY_LOAD.register(
                (entity, level) -> {
                    deeds.outposts.loaded(entity);
                    deeds.deaths.itemLoaded(entity);
                });
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents.ENTITY_UNLOAD.register(
                (entity, level) -> deeds.deaths.itemRemoved(entity));
        net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents.AFTER.register(
                (level, player, pos, state, blockEntity) -> {
                    if (level instanceof net.minecraft.server.level.ServerLevel server) deeds.deaths.blockBroken(server, pos, blockEntity);
                });
        net.fabricmc.fabric.api.event.player.UseEntityCallback.EVENT.register((player, level, hand, entity, hit) ->
                level instanceof net.minecraft.server.level.ServerLevel server
                        && entity instanceof net.minecraft.world.entity.npc.villager.Villager villager && !player.isSpectator()
                        ? deeds.deaths.useOnVillager(player, server, hand, villager)
                        : net.minecraft.world.InteractionResult.PASS);
        ServerChunkEvents.CHUNK_LOAD.register(ModVillagers::noteTownMaps);
        try {
            CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.BUILDING_BLOCKS).register(output -> {
                output.accept(new ItemStack(ModBlocks.TOWN_MAP));
                output.accept(new ItemStack(ModBlocks.ALTAR));
                output.accept(new ItemStack(ModBlocks.CELLO));
            });
        } catch (Throwable t) {
            Log.d("[WorldMap] creative tab registration skipped: " + t);
        }

        // In singleplayer this object outlives the world, so nothing may carry over to the next one.
        // Before the world loads, so the first villages planned can have an office.
        ServerLifecycleEvents.SERVER_STARTING.register(RegistrarOffices::addTo);
        ServerLifecycleEvents.SERVER_STARTED.register(this::ensureNames);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> deeds.stop(server.overworld()));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            names = null;
            biomeNameCache.clear();
            openMapPlayers.clear();
        });

        ServerPlayConnectionEvents.JOIN.register(
                (ServerGamePacketListenerImpl handler, PacketSender sender, MinecraftServer server) -> {
                    ensureNames(server);
                    String name = handler.player.getName().getString();
                    Log.event("JOIN: " + name);
                    try {
                        ServerLevel world = server.overworld();
                        if (world == null) {
                            Log.event("JOIN: overworld is null for " + name);
                            return;
                        }
                        MapPayload payload = gatherAndSend(world, handler.player);
                        Log.event("JOIN: sent " + payload.villagers().size()
                                + " villagers, " + payload.pois().size() + " POIs to " + name);
                    } catch (Throwable t) {
                        Log.eventError("JOIN: EXCEPTION gathering data for " + name, t);
                    }
                });

        // Format handshake (compat): new clients announce their MapPayload wire
        // version on join. Until a player helloes, they are assumed to run a
        // pre-versioning build and receive NO mod payloads (see gatherAndSend).
        ServerPlayNetworking.registerGlobalReceiver(ModHelloPayload.TYPE, (payload, context) -> {
            UUID id = context.player().getUUID();
            HELLOED_CLIENTS.add(id);
            Log.event("[compat] hello from " + context.player().getName().getString()
                    + " formatVersion=" + payload.formatVersion());
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            HELLOED_CLIENTS.remove(handler.player.getUUID());
            openMapPlayers.remove(handler.player.getUUID());
        });

        // Track which players have the map open so we only gather + stream the
        // snapshot to clients that actually need it (see MapViewPayload).
        ServerPlayNetworking.registerGlobalReceiver(MapViewPayload.TYPE, (payload, context) -> {
            context.server().execute(() -> {
                UUID id = context.player().getUUID();
                String who = context.player().getName().getString();
                if (payload.open()) {
                    openMapPlayers.add(id);
                    Log.event("[mapflow] server: map view OPEN for " + who
                            + " (" + id + ") — will stream map data");
                    // Send a full snapshot IMMEDIATELY instead of waiting for the next
                    // 2s re-sync tick, so the first terrain view is fully populated the
                    // moment the map opens (no need to click the block again).
                    try {
                        ServerLevel world = context.server().overworld();
                        if (world != null) {
                            MapPayload snapshot = gatherAndSend(world, context.player());
                            Log.event("[mapflow] server: initial snapshot sent to " + who + " ("
                                    + snapshot.villagers().size() + " villagers, "
                                    + snapshot.pois().size() + " POIs)");
                        }
                    } catch (Throwable t) {
                        Log.eventError("[mapflow] server: initial snapshot FAILED for " + who, t);
                    }
                } else {
                    openMapPlayers.remove(id);
                    Log.event("[mapflow] server: map view CLOSED for " + who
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
                    // Updates the int-keyed custom name AND the matched durable
                    // VillageRecord in one save so the two stores cannot diverge.
                    ok = names.renameVillage(payload.id(), payload.name());
                    Log.event("NAME village id=" + payload.id() + " name='" + payload.name()
                            + "' edited by " + editorName + " -> " + ok);
                } else if (payload.kind() == 2) {
                    ok = names.setVillagerName(payload.uuid(), payload.name());
                    Log.event("NAME villager uuid=" + payload.uuid() + " name='" + payload.name()
                            + "' edited by " + editorName + " -> " + ok);
                } else {
                    // kind 3 (region edits) now use RegionEditPayload, not NameChangePayload.
                    ok = false;
                    Log.event("NAME kind=3 is deprecated; region edits use RegionEditPayload");
                }
                // Ack the editing player so the client knows the edit landed (or failed).
                ServerPlayNetworking.send(editor, new NameChangeAckPayload(payload.kind(), payload.id(),
                        payload.uuid(), payload.key(), payload.name(), ok));
                Log.event("NAME ack -> editor=" + editorName + " kind=" + payload.kind() + " ok=" + ok);
                // Only re-broadcast when the edit actually persisted, so clients never
                // receive a stale snapshot that would revert a just-applied edit.
                if (!ok) return;
                PlayerList playerList = context.server().getPlayerList();
                ServerLevel world = context.server().overworld();
                if (world == null) return;
                int broadcastTo = 0;
                for (String pname : playerList.getPlayerNamesArray()) {
                    ServerPlayer player = playerList.getPlayerByName(pname);
                    if (player == null) continue;
                    if (!openMapPlayers.contains(player.getUUID())) continue;
                    try {
                        MapPayload p = gatherAndSend(world, player);
                        broadcastTo++;
                    } catch (Throwable t) {
                        Log.eventError("NAME broadcast EXCEPTION for " + pname, t);
                    }
                }
                Log.event("NAME broadcast: snapshot sent to " + broadcastTo + " open-map player(s)");
            });
        });

        // Region edits (rename / recenter / resize). Persist to VillageStore, ack the
        // editor, and re-broadcast to every open-map player so all clients converge.
        ServerPlayNetworking.registerGlobalReceiver(RegionEditPayload.TYPE, (payload, context) -> {
            ServerPlayer editor = context.player();
            context.server().execute(() -> {
                ensureNames(context.server());
                String editorName = editor.getName().getString();
                RegionRecord existing = names.region(payload.id());
                boolean ok;
                switch (payload.kind()) {
                    case 5 -> ok = names.removeRegion(payload.id()); // delete a group/area
                    default -> { // 1-4 rename/recenter/resize/full-edit, 6 add/create
                        if (existing == null && payload.kind() != 6) {
                            ok = false; // someone else deleted it meanwhile; don't bring it back
                            break;
                        }
                        RegionRecord updated = new RegionRecord(
                                payload.id(),
                                payload.name() == null || payload.name().isEmpty()
                                        ? (existing != null ? existing.name() : "Area") : payload.name(),
                                payload.centerX(), payload.centerZ(), payload.radius());
                        ok = names.setRegion(updated);
                    }
                }
                Log.event("REGION edit id=" + payload.id() + " kind=" + payload.kind()
                        + " name='" + (payload.name() == null ? "" : payload.name()) + "' center="
                        + Math.round(payload.centerX()) + "," + Math.round(payload.centerZ())
                        + " radius=" + payload.radius() + " by " + editorName + " -> " + ok);
                ServerPlayNetworking.send(editor, new RegionEditAckPayload(payload.id(), ok));
                if (!ok) return;
                PlayerList playerList = context.server().getPlayerList();
                ServerLevel world = context.server().overworld();
                if (world == null) return;
                int broadcastTo = 0;
                for (String pname : playerList.getPlayerNamesArray()) {
                    ServerPlayer player = playerList.getPlayerByName(pname);
                    if (player == null) continue;
                    if (!openMapPlayers.contains(player.getUUID())) continue;
                    try { gatherAndSend(world, player); broadcastTo++; }
                    catch (Throwable t) { Log.eventError("REGION broadcast EXCEPTION for " + pname, t); }
                }
                Log.event("REGION broadcast: snapshot sent to " + broadcastTo + " open-map player(s)");
            });
        });

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            ensureNames(server);
            if (server.overworld() != null) deeds.tick(server.overworld());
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
            names = VillageStore.forWorld(server.getWorldPath(LevelResource.ROOT).normalize(),
                    server.getServerDirectory(), server.overworld().getGameTime() == 0);
        }
    }

    private MapPayload gatherAndSend(ServerLevel world, ServerPlayer player) {
        ServerMapGatherer gatherer = new ServerMapGatherer(world, names, biomeNameCache);
        MapPayload payload = gatherer.buildPayload();
        if (!clientCompatible(player.getUUID())) {
            // Pre-handshake (old) client: sending would disconnect them on
            // decode. Withhold silently — they simply get no map data.
            return payload;
        }
        ServerPlayNetworking.send(player, payload);
        return payload;
    }
}