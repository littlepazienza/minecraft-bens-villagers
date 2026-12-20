package bensvillagers;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;

import com.mojang.blaze3d.platform.InputConstants;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

/**
 * Development-only remote control: lets a script open the map, click, press keys and
 * take screenshots without window focus. Inert outside a Loom dev client.
 *
 * <p>Commands are read from {@code dev-commands.txt} in the game folder, one per line:
 * {@code open}, {@code inventory}, {@code close}, {@code click x y}, {@code key code [keycode]},
 * {@code type text}, {@code drag x y x y} (or {@code press x y},
 * {@code move x y x y}, {@code release x y}), {@code scroll x y amount},
 * {@code world folder}, {@code newworld folder}, {@code scale n}, {@code window w h}, {@code shot name}.
 * Coordinates are GUI-scaled. One command runs every few ticks so each renders first.
 */
final class DevControl {
    private static final int TICKS_BETWEEN = 6;
    private static final Deque<String> QUEUE = new ArrayDeque<>();
    private static int cooldown = 0;

    private DevControl() {}

    static void tick(Minecraft client) {
        if (!FabricLoader.getInstance().isDevelopmentEnvironment() || client.player == null) return;
        if (cooldown > 0) { cooldown--; return; }
        try {
            Path file = client.gameDirectory.toPath().resolve("dev-commands.txt");
            if (QUEUE.isEmpty() && Files.exists(file)) {
                QUEUE.addAll(Files.readAllLines(file));
                Files.delete(file);
            }
            String line = QUEUE.poll();
            if (line == null || line.isBlank()) return;
            cooldown = TICKS_BETWEEN;
            run(client, line.trim().split("\\s+"));
            // A line starting with "+" runs on the very next tick, to catch animations.
            if (QUEUE.peek() != null && QUEUE.peek().startsWith("+")) {
                QUEUE.addFirst(QUEUE.poll().substring(1));
                cooldown = 0;
            }
            Log.event("[dev] done: " + line.trim());
        } catch (Exception e) {
            Log.eventError("[dev] command failed", e);
        }
    }

    private static void run(Minecraft client, String[] a) {
        Screen screen = client.gui.screen();
        switch (a[0]) {
            case "open" -> BensVillagersMod.openMapAt(client,
                    client.player.getBlockX(), client.player.getBlockZ());
            case "inventory" -> client.setScreenAndShow(new InventoryScreen(client.player));
            case "scale" -> {
                client.options.guiScale().set(Integer.parseInt(a[1]));
                client.resizeGui();
            }
            case "window" -> client.getWindow().setWindowed(Integer.parseInt(a[1]), Integer.parseInt(a[2]));
            case "world" -> {
                client.disconnectWithSavingScreen();
                client.createWorldOpenFlows().openWorld(a[1], () -> {});
            }
            case "newworld" -> {
                client.disconnectWithSavingScreen();
                client.createWorldOpenFlows().createFreshLevel(a[1], MinecraftServer.DEMO_SETTINGS,
                        WorldOptions.defaultWithRandomSeed(), WorldPresets::createNormalWorldDimensions, new TitleScreen());
            }
            case "close" -> client.setScreenAndShow(null);
            case "click" -> {
                if (screen == null) throw new IllegalStateException("no screen open");
                MouseButtonEvent event = new MouseButtonEvent(Double.parseDouble(a[1]),
                        Double.parseDouble(a[2]), new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
                screen.mouseClicked(event, false);
                screen.mouseReleased(event);
            }
            case "press", "move", "release", "drag" -> {
                if (screen == null) throw new IllegalStateException("no screen open");
                double x = Double.parseDouble(a[1]), y = Double.parseDouble(a[2]);
                double toX = a.length > 3 ? Double.parseDouble(a[3]) : x;
                double toY = a.length > 3 ? Double.parseDouble(a[4]) : y;
                MouseButtonInfo left = new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0);
                boolean all = a[0].equals("drag");
                if (all || a[0].equals("press")) screen.mouseClicked(new MouseButtonEvent(x, y, left), false);
                if (all || a[0].equals("move")) {
                    screen.mouseDragged(new MouseButtonEvent(toX, toY, left), toX - x, toY - y);
                }
                if (all || a[0].equals("release")) screen.mouseReleased(new MouseButtonEvent(toX, toY, left));
            }
            case "scroll" -> {
                if (screen == null) throw new IllegalStateException("no screen open");
                screen.mouseScrolled(Double.parseDouble(a[1]), Double.parseDouble(a[2]), 0,
                        Double.parseDouble(a[3]));
            }
            case "key" -> {
                if (screen == null) throw new IllegalStateException("no screen open");
                screen.keyPressed(new KeyEvent(Integer.parseInt(a[1]),
                        a.length > 2 ? Integer.parseInt(a[2]) : 0, 0));
            }
            case "type" -> {
                if (screen == null) throw new IllegalStateException("no screen open");
                String.join(" ", Arrays.copyOfRange(a, 1, a.length)).codePoints()
                        .forEach(c -> screen.charTyped(new CharacterEvent(c)));
            }
            case "shot" -> Screenshot.grab(client.gameDirectory, a[1] + ".png",
                    client.gameRenderer.mainRenderTarget(), 1, message -> Log.event("[dev] " + message.getString()));
            default -> throw new IllegalArgumentException("unknown command " + a[0]);
        }
    }
}
