package bensvillagers;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;

/** A screen with slots, drawn the way this Minecraft version draws one. */
abstract class VContainerScreen<T extends AbstractContainerMenu> extends AbstractContainerScreen<T> {
    VContainerScreen(T menu, Inventory inventory, Component title, int width, int height) {
        super(menu, inventory, title, width, height);
    }

    /** Whether a slot is shown, and can be pointed at. */
    protected abstract boolean shows(Slot slot);

    protected void background(GuiGraphicsExtractor ctx) {
        super.extractBackground(ctx, lastMouseX, lastMouseY, 0f);
    }

    protected abstract void labels(GuiGraphicsExtractor ctx);

    /** Call after moving the window, so the slots move with it. */
    protected void moved() {}

    /** Whether a click there drops what the mouse carries. */
    protected boolean outside(double mouseX, double mouseY) {
        return super.hasClickedOutside(mouseX, mouseY, leftPos, topPos);
    }

    private int lastMouseX, lastMouseY;

    @Override
    public final void extractBackground(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float partialTick) {
        lastMouseX = mouseX;
        lastMouseY = mouseY;
        background(ctx);
    }

    @Override
    protected final void extractLabels(GuiGraphicsExtractor ctx, int mouseX, int mouseY) {
        labels(ctx);
    }

    @Override
    protected final void extractSlots(GuiGraphicsExtractor ctx, int mouseX, int mouseY) {
        for (Slot slot : menu.slots) {
            if (shows(slot) && slot.isActive()) extractSlot(ctx, slot, mouseX, mouseY);
        }
    }

    @Override
    protected final boolean hasClickedOutside(double mouseX, double mouseY, int left, int top) {
        return outside(mouseX, mouseY);
    }
}
