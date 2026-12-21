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
        super.extractBackground(ctx);
    }

    protected void draw(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(ctx);
    }

    @Override
    public final void extractBackground(GuiGraphicsExtractor ctx) {
        background(ctx, ctx.mouseX(), ctx.mouseY(), ctx.partialTicks());
    }

    @Override
    public final void extractRenderState(GuiGraphicsExtractor ctx) {
        draw(ctx, ctx.mouseX(), ctx.mouseY(), ctx.partialTicks());
    }
}
