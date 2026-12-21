package bensvillagers;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.network.chat.Component;

/** A widget, drawn the way this Minecraft version draws one. */
abstract class VWidget extends AbstractWidget {
    VWidget(int x, int y, int width, int height, Component message) {
        super(x, y, width, height, message);
    }

    protected abstract void draw(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float partialTick);

    @Override
    protected final void extractWidgetRenderState(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float partialTick) {
        draw(ctx, mouseX, mouseY, partialTick);
    }
}
