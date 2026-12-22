package bensvillagers;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Containers;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/** What lies on an altar: at most one keepsake, one totem of undying, one golden apple and one dragon's breath. Players' games know too, to show the keepsake. */
public class AltarBlockEntity extends VBlockEntity {
    private ItemStack keepsake = ItemStack.EMPTY, totem = ItemStack.EMPTY, apple = ItemStack.EMPTY, breath = ItemStack.EMPTY;

    public AltarBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlocks.ALTAR_ENTITY, pos, state);
    }

    static boolean belongsOnAltar(ItemStack stack) {
        return stack.is(ModItems.KEEPSAKE) || stack.is(Items.TOTEM_OF_UNDYING) || stack.is(Items.GOLDEN_APPLE)
                || stack.is(Items.DRAGON_BREATH);
    }

    /** A golden apple is only wanted for someone tainted: by their keepsake, or perhaps the remains close by. */
    boolean wants(ItemStack stack) {
        return !stack.is(Items.GOLDEN_APPLE) || keepsake.isEmpty() || Boolean.TRUE.equals(keepsake.get(ModItems.TAINTED));
    }

    ItemStack keepsake() { return keepsake; }
    ItemStack totem() { return totem; }
    ItemStack apple() { return apple; }
    ItemStack breath() { return breath; }

    boolean isEmpty() {
        return keepsake.isEmpty() && totem.isEmpty() && apple.isEmpty() && breath.isEmpty();
    }

    /** Lays one of the stack on the altar if its place is free. */
    boolean put(ItemStack stack) {
        if (stack.is(ModItems.KEEPSAKE) && keepsake.isEmpty()) keepsake = stack.split(1);
        else if (stack.is(Items.TOTEM_OF_UNDYING) && totem.isEmpty()) totem = stack.split(1);
        else if (stack.is(Items.GOLDEN_APPLE) && apple.isEmpty()) apple = stack.split(1);
        else if (stack.is(Items.DRAGON_BREATH) && breath.isEmpty()) breath = stack.split(1);
        else return false;
        changed();
        return true;
    }

    /** The last thing laid down comes off first: the apple, then the breath, then the totem, then the keepsake. */
    ItemStack takeLast() {
        ItemStack taken;
        if (!apple.isEmpty()) { taken = apple; apple = ItemStack.EMPTY; }
        else if (!breath.isEmpty()) { taken = breath; breath = ItemStack.EMPTY; }
        else if (!totem.isEmpty()) { taken = totem; totem = ItemStack.EMPTY; }
        else { taken = keepsake; keepsake = ItemStack.EMPTY; }
        changed();
        return taken;
    }

    /** The ritual is done: what it took is spent. For a witch that is dragon's breath, or a totem if it began before that was so. */
    void consume(boolean witch) {
        if (witch && !breath.isEmpty()) {
            breath = ItemStack.EMPTY;
        } else {
            keepsake = ItemStack.EMPTY;
            totem = ItemStack.EMPTY;
            apple = ItemStack.EMPTY;
        }
        changed();
    }

    void light(boolean lit) {
        if (level != null && getBlockState().getValue(AltarBlock.LIT) != lit) {
            level.setBlock(worldPosition, getBlockState().setValue(AltarBlock.LIT, lit), 3);
        }
    }

    private void changed() {
        setChanged();
        if (level != null) {
            level.setBlock(worldPosition, getBlockState()
                    .setValue(AltarBlock.KEEPSAKE, !keepsake.isEmpty())
                    .setValue(AltarBlock.TOTEM, !totem.isEmpty())
                    .setValue(AltarBlock.APPLE, !apple.isEmpty())
                    .setValue(AltarBlock.BREATH, !breath.isEmpty()), 3);
        }
    }

    @Override
    public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        if (level instanceof ServerLevel server) {
            VillagerHooks.altarRemoved(server, pos, this);
            for (ItemStack stack : List.of(keepsake, totem, apple, breath)) {
                if (!stack.isEmpty()) Containers.dropItemStack(server, pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5, stack);
            }
        }
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        List<ItemStack> items = new ArrayList<>();
        for (ItemStack stack : List.of(keepsake, totem, apple, breath)) if (!stack.isEmpty()) items.add(stack);
        output.store("offerings", ItemStack.CODEC.listOf(), items);
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        keepsake = totem = apple = breath = ItemStack.EMPTY;
        for (ItemStack stack : input.read("offerings", ItemStack.CODEC.listOf()).orElse(List.of())) {
            if (stack.is(ModItems.KEEPSAKE)) keepsake = stack;
            else if (stack.is(Items.TOTEM_OF_UNDYING)) totem = stack;
            else if (stack.is(Items.GOLDEN_APPLE)) apple = stack;
            else if (stack.is(Items.DRAGON_BREATH)) breath = stack;
        }
    }
}
