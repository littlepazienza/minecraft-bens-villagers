package bensvillagers;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Containers;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/** What lies on an altar: at most one keepsake, one totem of undying and one golden apple. */
public class AltarBlockEntity extends BlockEntity {
    private ItemStack keepsake = ItemStack.EMPTY, totem = ItemStack.EMPTY, apple = ItemStack.EMPTY;

    public AltarBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlocks.ALTAR_ENTITY, pos, state);
    }

    static boolean belongsOnAltar(ItemStack stack) {
        return stack.is(ModItems.KEEPSAKE) || stack.is(Items.TOTEM_OF_UNDYING) || stack.is(Items.GOLDEN_APPLE);
    }

    /** A golden apple is only wanted for a tainted keepsake. */
    boolean wants(ItemStack stack) {
        return !stack.is(Items.GOLDEN_APPLE) || Boolean.TRUE.equals(keepsake.get(ModItems.TAINTED));
    }

    ItemStack keepsake() { return keepsake; }
    ItemStack totem() { return totem; }
    ItemStack apple() { return apple; }

    boolean isEmpty() {
        return keepsake.isEmpty() && totem.isEmpty() && apple.isEmpty();
    }

    /** Lays one of the stack on the altar if its place is free. */
    boolean put(ItemStack stack) {
        if (stack.is(ModItems.KEEPSAKE) && keepsake.isEmpty()) keepsake = stack.split(1);
        else if (stack.is(Items.TOTEM_OF_UNDYING) && totem.isEmpty()) totem = stack.split(1);
        else if (stack.is(Items.GOLDEN_APPLE) && apple.isEmpty()) apple = stack.split(1);
        else return false;
        changed();
        return true;
    }

    /** The last thing laid down comes off first: the apple, then the totem, then the keepsake. */
    ItemStack takeLast() {
        ItemStack taken;
        if (!apple.isEmpty()) { taken = apple; apple = ItemStack.EMPTY; }
        else if (!totem.isEmpty()) { taken = totem; totem = ItemStack.EMPTY; }
        else { taken = keepsake; keepsake = ItemStack.EMPTY; }
        changed();
        return taken;
    }

    /** The ritual is done: the offerings are spent. */
    void consume(boolean keepsakeToo) {
        if (keepsakeToo) keepsake = ItemStack.EMPTY;
        totem = ItemStack.EMPTY;
        apple = ItemStack.EMPTY;
        changed();
    }

    private void changed() {
        setChanged();
        if (level != null) {
            level.setBlock(worldPosition, getBlockState()
                    .setValue(AltarBlock.KEEPSAKE, !keepsake.isEmpty())
                    .setValue(AltarBlock.TOTEM, !totem.isEmpty())
                    .setValue(AltarBlock.APPLE, !apple.isEmpty()), 3);
        }
    }

    @Override
    public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        if (level instanceof ServerLevel server) {
            VillagerHooks.altarRemoved(server, pos, this);
            for (ItemStack stack : List.of(keepsake, totem, apple)) {
                if (!stack.isEmpty()) Containers.dropItemStack(server, pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5, stack);
            }
        }
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        List<ItemStack> items = new ArrayList<>();
        for (ItemStack stack : List.of(keepsake, totem, apple)) if (!stack.isEmpty()) items.add(stack);
        output.store("offerings", ItemStack.CODEC.listOf(), items);
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        keepsake = totem = apple = ItemStack.EMPTY;
        for (ItemStack stack : input.read("offerings", ItemStack.CODEC.listOf()).orElse(List.of())) {
            if (stack.is(ModItems.KEEPSAKE)) keepsake = stack;
            else if (stack.is(Items.TOTEM_OF_UNDYING)) totem = stack;
            else if (stack.is(Items.GOLDEN_APPLE)) apple = stack;
        }
    }
}
