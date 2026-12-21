package bensvillagers;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** A screen, drawn the way this Minecraft version draws one. */
abstract class VScreen extends Screen {
    VScreen(Component title) {
        super(title);
    }

    protected void background(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float partialTick) {
        super.extractBackground(ctx, mouseX, mouseY, partialTick);
    }

    protected void draw(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(ctx, mouseX, mouseY, partialTick);
    }

    @Override
    public final void extractBackground(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float partialTick) {
        background(ctx, mouseX, mouseY, partialTick);
    }

    @Override
    public final void extractRenderState(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float partialTick) {
        draw(ctx, mouseX, mouseY, partialTick);
    }
}
