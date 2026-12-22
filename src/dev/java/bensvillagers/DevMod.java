package bensvillagers;

import com.mojang.blaze3d.platform.InputConstants;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;

/** The test tools: the command file, the walking test, and M to open the map anywhere. Never shipped. */
public final class DevMod implements ClientModInitializer {
    private static boolean mWasDown;

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            // Tracks the physical key even while a screen is open, so the press that
            // closes the map cannot immediately reopen it.
            boolean down = InputConstants.isKeyDown(InputConstants.KEY_M);
            if (down && !mWasDown && client.gui.screen() == null && client.player != null) {
                BensVillagersMod.openMapAt(client, client.player.getBlockX(), client.player.getBlockZ());
            }
            mWasDown = down;
            DevControl.tick(client);
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> WalkTest.tick(server.overworld()));
    }
}
