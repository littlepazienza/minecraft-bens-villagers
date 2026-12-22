package bensvillagers;

import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;

/** What differs between the Minecraft versions, for screens only (never loaded on a server): this is the 26.4 side. */
final class VClient {
    private VClient() {}

    static final GuiPipeline TEXTURED = GuiPipeline.TEXTURED;

    static void setVisible(AbstractWidget widget, boolean visible) {
        widget.setVisible(visible);
    }

    static boolean highlighted(AbstractWidget widget) {
        return widget.isHighlighted();
    }

    static KeyEvent key(int key, int scancode, int modifiers) {
        return new KeyEvent(key, scancode, modifiers, false);
    }

    static void altarRenderer() {
        net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider<AltarBlockEntity, AltarRenderer.State> renderer = AltarRenderer::new;
        Registry.register(BuiltInClientRegistries.BLOCK_ENTITY_RENDERER, ResourceKey.create(ClientRegistries.BLOCK_ENTITY_RENDERER,
                BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(ModBlocks.ALTAR_ENTITY)), renderer);
    }

    static void townMapScreen() {
        MenuScreens.ScreenConstructor<net.minecraft.world.inventory.AbstractContainerMenu, TownMapScreen> screen =
                (menu, inventory, title) -> new TownMapScreen(inventory.player, menu, null);
        Registry.register(BuiltInClientRegistries.MENU_SCREEN,
                ResourceKey.create(ClientRegistries.MENU_SCREEN, BuiltInRegistries.MENU.getKey(ModItems.TOWN_MAP_MENU)), screen);
    }
}
