package bensvillagers;

import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.renderer.RenderPipelines;

/** What differs between the Minecraft versions, for screens only (never loaded on a server): this is the 26.3 side. */
final class VClient {
    private VClient() {}

    static final com.mojang.renderpearl.api.pipeline.RenderPipeline TEXTURED = RenderPipelines.GUI_TEXTURED;

    static void setVisible(AbstractWidget widget, boolean visible) {
        widget.visible = visible;
    }

    static boolean highlighted(AbstractWidget widget) {
        return widget.isHoveredOrFocused();
    }

    static KeyEvent key(int key, int scancode, int modifiers) {
        return new KeyEvent(key, scancode, modifiers);
    }

    static void altarRenderer() {
        net.fabricmc.fabric.api.client.rendering.v1.BlockEntityRendererRegistry.register(ModBlocks.ALTAR_ENTITY, AltarRenderer::new);
    }

    static void townMapScreen() {
        MenuScreens.<net.minecraft.world.inventory.AbstractContainerMenu, TownMapScreen>register(ModItems.TOWN_MAP_MENU,
                (menu, inventory, title) -> new TownMapScreen(inventory.player, menu, null));
    }
}
