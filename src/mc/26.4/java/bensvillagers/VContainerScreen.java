package bensvillagers;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.inventory.SlotWidget;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;

/** A screen with slots, drawn the way this Minecraft version draws one. */
abstract class VContainerScreen<T extends AbstractContainerMenu> extends AbstractContainerScreen<T> {
    private final List<SlotWidget> slotWidgets = new ArrayList<>();

    VContainerScreen(T menu, Inventory inventory, Component title, int width, int height) {
        super(menu, inventory, title, width, height);
    }

    /** Whether a slot is shown, and can be pointed at. */
    protected abstract boolean shows(Slot slot);

    protected void background(GuiGraphicsExtractor ctx) {
        super.extractBackground(ctx);
    }

    protected abstract void labels(GuiGraphicsExtractor ctx);

    /** Call after moving the window, so the slots move with it. */
    protected void moved() {
        updateScreenPositions();
    }

    /** Whether a click there drops what the mouse carries. */
    protected boolean outside(double mouseX, double mouseY) {
        return super.hasClickedOutside(mouseX, mouseY);
    }

    @Override
    public final void extractBackground(GuiGraphicsExtractor ctx) {
        background(ctx);
    }

    @Override
    protected final void extractLabels(GuiGraphicsExtractor ctx) {
        labels(ctx);
    }

    /** The game's own slot widgets, kept so hidden slots can be hidden. */
    @Override
    protected void updateSlotWidgets() {
        slotWidgets.clear();
        for (Slot slot : menu.slots) {
            slotWidgets.add(new SlotWidget(slot, minecraft, imageWidth, leftPos, topPos, SlotWidget.defaultTooltip(minecraft)));
        }
        setSlotWidgets(new ArrayList<>(slotWidgets));
    }

    @Override
    protected final void extractSlots(GuiGraphicsExtractor ctx) {
        for (SlotWidget widget : slotWidgets) widget.setVisible(shows(widget.slot()));
        super.extractSlots(ctx);
    }

    @Override
    protected final boolean hasClickedOutside(double mouseX, double mouseY) {
        return outside(mouseX, mouseY);
    }
}
