package bensvillagers;

import java.util.UUID;

import net.minecraft.core.Registry;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** The deed book, the villager written in it, and the Town Map block's menu. */
public final class ModItems {
    /** The villager an item belongs to. A deed book without it is blank. */
    public static final DataComponentType<UUID> VILLAGER = Registry.register(
            BuiltInRegistries.DATA_COMPONENT_TYPE, id("villager"),
            new DataComponentType.Builder<UUID>().persistent(UUIDUtil.CODEC)
                    .networkSynchronized(UUIDUtil.STREAM_CODEC).build());

    /** A keepsake of someone who died as a zombie villager. */
    public static final DataComponentType<Boolean> TAINTED = Registry.register(
            BuiltInRegistries.DATA_COMPONENT_TYPE, id("tainted"),
            new DataComponentType.Builder<Boolean>().persistent(com.mojang.serialization.Codec.BOOL)
                    .networkSynchronized(net.minecraft.network.codec.ByteBufCodecs.BOOL).build());

    /** Marks the registrar's map to someone's remains among his trades. */
    public static final DataComponentType<Boolean> REMAINS_MAP = Registry.register(
            BuiltInRegistries.DATA_COMPONENT_TYPE, id("remains_map"),
            new DataComponentType.Builder<Boolean>().persistent(com.mojang.serialization.Codec.BOOL)
                    .networkSynchronized(net.minecraft.network.codec.ByteBufCodecs.BOOL).build());

    /** The Town Map a deed book was written at: it tells of that village only. */
    public static final DataComponentType<net.minecraft.core.BlockPos> TOWN_MAP = Registry.register(
            BuiltInRegistries.DATA_COMPONENT_TYPE, id("town_map"),
            new DataComponentType.Builder<net.minecraft.core.BlockPos>().persistent(net.minecraft.core.BlockPos.CODEC)
                    .networkSynchronized(net.minecraft.core.BlockPos.STREAM_CODEC).build());

    /** What a report says. */
    public static final DataComponentType<Component> REPORT = Registry.register(
            BuiltInRegistries.DATA_COMPONENT_TYPE, id("report"),
            new DataComponentType.Builder<Component>().persistent(net.minecraft.network.chat.ComponentSerialization.CODEC)
                    .networkSynchronized(net.minecraft.network.chat.ComponentSerialization.STREAM_CODEC).build());

    public static final Item DEED_BOOK = register("deed_book", 1);
    /** What is left of a villager with a deed, to bring them back at the witch doctor's. */
    public static final Item KEEPSAKE = register("keepsake", 1);
    /** The inspector's report of one death, read by holding it up like a map. */
    public static final Item CASE_REPORT = register("case_report", 1);
    /**
     * What a registrar hands over, for show. Worlds from the first version may also hold some, and
     * the game warns of missing content when an item it knew is gone, so this one must stay.
     */
    public static final Item DEED = register("deed", 64);

    public static final MenuType<TownMapMenu> TOWN_MAP_MENU = Registry.register(
            BuiltInRegistries.MENU, id("town_map"), new MenuType<>(TownMapMenu::new, FeatureFlags.VANILLA_SET));

    private ModItems() {}

    private static Item register(String name, int stackSize) {
        ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, id(name));
        return Registry.register(BuiltInRegistries.ITEM, key, new Item(new Item.Properties().setId(key).stacksTo(stackSize)));
    }

    /** @param villager whose name is written in it, or null for a blank one */
    static ItemStack deedBook(UUID villager, String name) {
        ItemStack stack = new ItemStack(DEED_BOOK);
        write(stack, villager, name);
        return stack;
    }

    /** A blank deed book written at the Town Map at a place. */
    static ItemStack deedBook(net.minecraft.core.BlockPos townMap) {
        ItemStack stack = deedBook(null, "");
        stack.set(TOWN_MAP, townMap.immutable());
        return stack;
    }

    /** Writes a villager's name in a deed book, or erases the one in it if villager is null. */
    static void write(ItemStack book, UUID villager, String name) {
        if (villager == null) {
            book.remove(VILLAGER);
            book.set(DataComponents.ITEM_NAME, Component.translatable("item.bens-villagers.deed_book"));
        } else {
            book.set(VILLAGER, villager);
            book.set(DataComponents.ITEM_NAME, Component.translatable("item.bens-villagers.deed_book.of", name));
        }
    }

    /**
     * A keepsake: something of the villager's trade, e.g. a farmer's lucky hoe ({@code profession} as
     * "minecraft:farmer"), tied with a ribbon. Which thing, and in what color, is each villager's own.
     */
    static ItemStack keepsake(UUID villager, String name, boolean tainted, String profession) {
        ItemStack stack = new ItemStack(KEEPSAKE);
        String thing = Keepsakes.thing(villager, profession);
        stack.set(VILLAGER, villager);
        stack.set(DataComponents.CUSTOM_MODEL_DATA, new net.minecraft.world.item.component.CustomModelData(java.util.List.of(),
                java.util.List.of(), java.util.List.of(profession, thing), java.util.List.of(Keepsakes.ribbon(villager))));
        if (tainted) stack.set(TAINTED, true);
        stack.set(DataComponents.ITEM_NAME, Component.translatable(
                tainted ? "item.bens-villagers.keepsake.tainted_lucky" : "item.bens-villagers.keepsake.lucky", name,
                Component.translatable("keepsake.bens-villagers." + thing)));
        return stack;
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(BensVillagersMod.MOD_ID, path);
    }

    /** Registers everything above; must run during mod init, like {@link ModBlocks#init()}. */
    public static void init() {}
}
