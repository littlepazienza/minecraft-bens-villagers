package minecraftworldmap;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;

/**
 * Client side of the World Map mod.
 *
 * The map is opened by right-clicking the Town Map block (the server sends
 * {@link OpenMapPayload}); it is a full-screen pausing {@link MapScreen} overlay
 * (cursor visible, scroll to zoom, drag to pan, click to select a POI). The server
 * streams map data to the client over the custom MapPayload packet.
 *
 * The M keybinding is intentionally NOT registered — the block is the only way to
 * open the map (town-building vision: map-for-sale via villager profession).
 */
public class MinecraftWorldMapMod implements ClientModInitializer {
    public static final String MOD_ID = "minecraft_world_map";

    public static final ClientMapData CLIENT_DATA = new ClientMapData();
    public static boolean mapOpen = false;

    public void onInitializeClient() {
        // Register custom payload type so the client knows how to decode the server's map data
        MapNetworking.register();

        // NOTE: the M keybinding is intentionally NOT registered — the Town Map block
        // is the only way to open the map (town-building vision: map-for-sale via
        // villager profession). See the class javadoc.

        // Listen for map data packets from the server
        ClientPlayNetworking.registerGlobalReceiver(MapPayload.TYPE, (payload, context) -> {
            // The payload arrives on the network thread; schedule application on the client thread
            context.client().submit(() -> {
                System.out.println("[WorldMap] CLIENT received payload: "
                        + payload.villagers().size() + " villagers, "
                        + payload.pois().size() + " POIs");
                CLIENT_DATA.set(payload);
            });
        });

        // Open the map overlay when the server tells us the town-map block was right-clicked.
        ClientPlayNetworking.registerGlobalReceiver(OpenMapPayload.TYPE, (payload, context) -> {
            context.client().submit(() -> {
                System.out.println("[WorldMap] CLIENT received OpenMapPayload");
                context.client().setScreenAndShow(new MapScreen());
                mapOpen = true;
                // Tell the server this player wants map data streamed to them.
                ClientPlayNetworking.send(new MapViewPayload(true));
                System.out.println("[WorldMap] CLIENT map view OPEN — requesting map data from server");
            });
        });
    }

    public static Minecraft getClient() {
        return Minecraft.getInstance();
    }
}