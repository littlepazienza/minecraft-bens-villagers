package bensvillagers;


import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.WritableBookContent;

/**
 * The Town Map block's slots: a book and quill in, a deed book out. A deed book put in comes out
 * blank, without the name an older version wrote in it.
 */
public class TownMapMenu extends AbstractContainerMenu {
    static final int BOOK_SLOT = 0;
    private static final int FIRST_PLAYER_SLOT = 2;
    private static final int PLAYER_SLOTS_END = 38;
    private static final Identifier BOOK_ICON =
            Identifier.fromNamespaceAndPath(BensVillagersMod.MOD_ID, "container/slot/book");

    private final ContainerLevelAccess access;
    private final Container input = new SimpleContainer(1) {
        @Override
        public void setChanged() {
            super.setChanged();
            TownMapMenu.this.slotsChanged(this);
        }
    };
    private final ResultContainer result = new ResultContainer();

    /** The client's copy. */
    public TownMapMenu(int id, Inventory inventory) {
        this(id, inventory, ContainerLevelAccess.NULL);
    }

    public TownMapMenu(int id, Inventory inventory, ContainerLevelAccess access) {
        super(ModItems.TOWN_MAP_MENU, id);
        this.access = access;
        addSlot(new VSlot(input, 0, TownMapPane.INPUT_X, TownMapPane.SLOTS_Y) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return isBook(stack);
            }

            @Override
            public Identifier getNoItemIcon() {
                return BOOK_ICON;
            }
        });
        addSlot(new VSlot(result, 0, TownMapPane.RESULT_X, TownMapPane.SLOTS_Y) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return false;
            }

            @Override
            public void onTake(Player player, ItemStack stack) {
                input.removeItem(0, 1);
                access.execute((level, pos) -> level.playSound(null, pos,
                        SoundEvents.UI_CARTOGRAPHY_TABLE_TAKE_RESULT, SoundSource.BLOCKS, 1f, 1f));
                super.onTake(player, stack);
            }
        });
        addStandardInventorySlots(inventory, TownMapPane.TITLE_X, TownMapPane.INVENTORY_Y);
    }

    /** A book and quill that has been written in is somebody's text, so it isn't taken. */
    private static boolean isBook(ItemStack stack) {
        if (stack.is(ModItems.DEED_BOOK)) return true;
        return stack.is(Items.WRITABLE_BOOK)
                && stack.getOrDefault(DataComponents.WRITABLE_BOOK_CONTENT, WritableBookContent.EMPTY).pages().isEmpty();
    }

    boolean hasBook() {
        return slots.get(BOOK_SLOT).hasItem();
    }

    @Override
    public void slotsChanged(Container changed) {
        access.execute((level, pos) -> {
            result.setItem(0, input.getItem(0).isEmpty() ? ItemStack.EMPTY : ModItems.deedBook(null, ""));
            broadcastChanges();
        });
    }

    @Override
    public boolean canTakeItemForPickAll(ItemStack carried, Slot slot) {
        return slot.container != result && super.canTakeItemForPickAll(carried, slot);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        ItemStack before = stack.copy();
        boolean moved;
        if (index < FIRST_PLAYER_SLOT) {
            moved = moveItemStackTo(stack, FIRST_PLAYER_SLOT, PLAYER_SLOTS_END, true);
        } else if (isBook(stack)) {
            moved = moveItemStackTo(stack, BOOK_SLOT, BOOK_SLOT + 1, false);
        } else {
            int hotbar = PLAYER_SLOTS_END - 9;
            moved = index < hotbar ? moveItemStackTo(stack, hotbar, PLAYER_SLOTS_END, false)
                    : moveItemStackTo(stack, FIRST_PLAYER_SLOT, hotbar, false);
        }
        if (!moved) return ItemStack.EMPTY;
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        if (stack.getCount() == before.getCount()) return ItemStack.EMPTY;
        slot.onTake(player, stack);
        return before;
    }

    @Override
    public boolean stillValid(Player player) {
        return stillValid(access, player, ModBlocks.TOWN_MAP);
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        access.execute((level, pos) -> clearContainer(player, input));
    }
}
