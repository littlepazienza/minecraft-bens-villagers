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
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Development-only remote control: lets a script open the map, click, press keys and
 * take screenshots without window focus. Inert outside a Loom dev client.
 *
 * <p>Commands are read from {@code dev-commands.txt} in the game folder, one per line:
 * {@code open}, {@code inventory}, {@code close}, {@code click x y}, {@code key code [keycode]},
 * {@code type text}, {@code drag x y x y} (or {@code press x y},
 * {@code move x y x y}, {@code release x y}), {@code scroll x y amount},
 * {@code cmd server-command}, {@code slot n}, {@code sneak on|off}, {@code use x y z} (right-click a block),
 * {@code shiftclick x y}, {@code world folder}, {@code newworld folder}, {@code scale n}, {@code window w h}, {@code shot name}.
 * Coordinates are GUI-scaled. One command runs every few ticks so each renders first.
 */
final class DevControl {
    private static final int TICKS_BETWEEN = 6;
    private static final Deque<String> QUEUE = new ArrayDeque<>();
    private static int cooldown = 0;

    private DevControl() {}

    static void tick(Minecraft client) {
        if (!FabricLoader.getInstance().isDevelopmentEnvironment() || client.player == null && client.gui.screen() == null) return;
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
                        a.length > 2 ? new WorldOptions(Long.parseLong(a[2]), true, false) : WorldOptions.defaultWithRandomSeed(), WorldPresets::createNormalWorldDimensions, new TitleScreen());
            }
            case "cmd" -> {
                MinecraftServer server = client.getSingleplayerServer();
                String command = String.join(" ", Arrays.copyOfRange(a, 1, a.length));
                server.execute(() -> server.getCommands().performPrefixedCommand(
                        server.createCommandSourceStack(), command));
            }
            case "survey" -> {
                MinecraftServer server = client.getSingleplayerServer();
                int chunkX = client.player.chunkPosition().x(), chunkZ = client.player.chunkPosition().z();
                server.execute(() -> Log.event("[dev] SURVEY " + RegistrarOffices.survey(server.overworld(), chunkX, chunkZ, Integer.parseInt(a[1]))));
            }
            case "seeds" -> {
                MinecraftServer server = client.getSingleplayerServer();
                server.execute(() -> Log.event("[dev] SEEDS " + RegistrarOffices.seeds(server.overworld(),
                        Integer.parseInt(a[1]), Integer.parseInt(a[2]))));
            }
            case "slot" -> client.player.getInventory().setSelectedSlot(Integer.parseInt(a[1]));
            case "sneak" -> client.options.keyShift.setDown(a[1].equals("on"));
            case "use" -> {
                BlockPos pos = new BlockPos(Integer.parseInt(a[1]), Integer.parseInt(a[2]), Integer.parseInt(a[3]));
                client.gameMode.useItemOn(client.player, InteractionHand.MAIN_HAND,
                        new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
            }
            // The real use key, at whatever the crosshair is on.
            case "rightclick" -> net.minecraft.client.KeyMapping.click(client.options.keyUse.getDefaultKey());
            case "shiftclick" -> {
                MouseButtonEvent event = new MouseButtonEvent(Double.parseDouble(a[1]), Double.parseDouble(a[2]),
                        new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 1));
                screen.mouseClicked(event, false);
                screen.mouseReleased(event);
            }
            case "close" -> client.setScreenAndShow(null);
            case "hud" -> { if (client.gui.hud.isHidden() == a[1].equals("on")) client.gui.hud.toggle(); }
            case "fov" -> client.options.fov().set(Integer.parseInt(a[1]));
            case "reload" -> client.reloadResourcePacks();
            case "watercost" -> {
                RoutePlanner.waterCost = Float.parseFloat(a[1]);
                Log.event("ROUTE water now costs " + RoutePlanner.waterCost + " a block");
            }
            case "walktest" -> {
                MinecraftServer server = client.getSingleplayerServer();
                server.execute(() -> Log.event("WALKTEST " + VillagerHooks.startWalkTest(server.overworld(), Integer.parseInt(a[1]))));
            }
            case "blocks" -> {
                // Logs the blocks around a place, one layer at a time: . air, ~ water, # solid, other letters by name.
                int x = Integer.parseInt(a[1]), y = Integer.parseInt(a[2]), z = Integer.parseInt(a[3]), r = Integer.parseInt(a[4]);
                StringBuilder out = new StringBuilder("BLOCKS around " + x + "," + y + "," + z);
                java.util.Map<String, Character> names = new java.util.LinkedHashMap<>();
                for (int dy = 3; dy >= -2; dy--) {
                    out.append("\n y=").append(y + dy);
                    for (int dz = -r; dz <= r; dz++) {
                        out.append("\n  ");
                        for (int dx = -r; dx <= r; dx++) {
                            net.minecraft.core.BlockPos pos = new net.minecraft.core.BlockPos(x + dx, y + dy, z + dz);
                            net.minecraft.world.level.block.state.BlockState state = client.level.getBlockState(pos);
                            char c;
                            if (state.isAir()) c = '.';
                            else if (state.getBlock() == net.minecraft.world.level.block.Blocks.WATER) c = '~';
                            else if (state.isCollisionShapeFullBlock(client.level, pos)) c = '#';
                            else {
                                String name = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath()
                                        + (state.getFluidState().isEmpty() ? "" : "+water");
                                Character known = names.get(name);
                                if (known == null) { known = (char) ('a' + names.size()); names.put(name, known); }
                                c = known;
                            }
                            out.append(dx == 0 && dz == 0 ? Character.toUpperCase(c) == c ? '@' : Character.toUpperCase(c) : c);
                        }
                    }
                }
                out.append("\n ").append(names);
                Log.event(out.toString());
            }
            case "break" -> client.gameMode.startDestroyBlock(new net.minecraft.core.BlockPos(Integer.parseInt(a[1]), Integer.parseInt(a[2]), Integer.parseInt(a[3])), net.minecraft.core.Direction.UP);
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
                screen.keyPressed(V.key(Integer.parseInt(a[1]),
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
