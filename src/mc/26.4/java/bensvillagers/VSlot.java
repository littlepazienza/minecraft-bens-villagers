package bensvillagers;

import net.minecraft.world.Container;
import net.minecraft.world.inventory.Slot;

/** A plain slot, made the way this Minecraft version makes one. */
class VSlot extends Slot {
    VSlot(Container container, int index, int x, int y) {
        super(container, index, x, y, Slot.Section.CONTAINER);
    }
}
