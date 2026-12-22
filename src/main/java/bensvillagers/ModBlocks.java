package bensvillagers;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;

/**
 * Registers the {@link #TOWN_MAP} block — the in-world block you right-click
 * (like a crafting table) to open the town map overlay — and its {@link BlockItem}.
 *
 * <p>MC 26.3 requires the registry key to be set on the block/item Properties
 * (via {@code setId}) before the block/item is constructed.
 */
public final class ModBlocks {
    public static final Identifier TOWN_MAP_ID = Identifier.fromNamespaceAndPath(
            BensVillagersMod.MOD_ID, "town_map");

    /** Right-click this block to open the town map overlay. */
    public static final TownMapBlock TOWN_MAP = register();

    /** Where the remains of a villager lie, when the ground isn't sand or gravel. Brushed like suspicious gravel. */
    public static final Block DISTURBED_EARTH = registerPlain("disturbed_earth", false,
            key -> new net.minecraft.world.level.block.BrushableBlock(net.minecraft.world.level.block.Blocks.DIRT,
                    net.minecraft.sounds.SoundEvents.BRUSH_GRAVEL, net.minecraft.sounds.SoundEvents.BRUSH_GRAVEL_COMPLETED,
                    V.gravelSound(BlockBehaviour.Properties.of()).setId(key).mapColor(net.minecraft.world.level.material.MapColor.DIRT)
                            .strength(0.25f)
                            .pushReaction(net.minecraft.world.level.material.PushReaction.POPPED)));

    /** The witch doctor's workstation. */
    public static final Block ALTAR = registerPlain("altar", true,
            key -> new AltarBlock(V.amethystSound(BlockBehaviour.Properties.of()).setId(key).mapColor(net.minecraft.world.level.material.MapColor.COLOR_PURPLE)
                    .strength(2.0f)
                    .lightLevel(state -> state.getValue(AltarBlock.LIT) ? 12 : 7).requiresCorrectToolForDrops()));

    /** What lies on an altar. */
    public static final net.minecraft.world.level.block.entity.BlockEntityType<AltarBlockEntity> ALTAR_ENTITY = Registry.register(
            BuiltInRegistries.BLOCK_ENTITY_TYPE, Identifier.fromNamespaceAndPath(BensVillagersMod.MOD_ID, "altar"),
            new net.minecraft.world.level.block.entity.BlockEntityType<>(AltarBlockEntity::new, java.util.Set.of(ALTAR)));

    /** The inspector's workstation. */
    public static final Block CELLO = registerPlain("cello", false,
            key -> new CelloBlock(V.woodSound(BlockBehaviour.Properties.of()).setId(key).mapColor(net.minecraft.world.level.material.MapColor.COLOR_BROWN)
                    .strength(2.0f).noOcclusion().ignitedByLava()
                    .pushReaction(net.minecraft.world.level.material.PushReaction.POPPED)));

    static {
        ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath(BensVillagersMod.MOD_ID, "cello"));
        Registry.register(BuiltInRegistries.ITEM, key, new net.minecraft.world.item.DoubleHighBlockItem(CELLO,
                new Item.Properties().setId(key).useBlockDescriptionPrefix()));
    }

    private static Block registerPlain(String name, boolean withItem,
            java.util.function.Function<ResourceKey<Block>, Block> make) {
        Identifier id = Identifier.fromNamespaceAndPath(BensVillagersMod.MOD_ID, name);
        ResourceKey<Block> blockKey = ResourceKey.create(Registries.BLOCK, id);
        Block block = Registry.register(BuiltInRegistries.BLOCK, blockKey, make.apply(blockKey));
        if (withItem) {
            ResourceKey<Item> itemKey = ResourceKey.create(Registries.ITEM, id);
            Registry.register(BuiltInRegistries.ITEM, itemKey,
                    new BlockItem(block, new Item.Properties().setId(itemKey).useBlockDescriptionPrefix()));
        }
        return block;
    }

    private static TownMapBlock register() {
        ResourceKey<Block> blockKey = ResourceKey.create(Registries.BLOCK, TOWN_MAP_ID);
        TownMapBlock block = new TownMapBlock();
        Registry.register(BuiltInRegistries.BLOCK, blockKey, block);

        ResourceKey<Item> itemKey = ResourceKey.create(Registries.ITEM, TOWN_MAP_ID);
        Registry.register(BuiltInRegistries.ITEM, itemKey,
                new BlockItem(block, new Item.Properties().setId(itemKey).useBlockDescriptionPrefix()));
        return block;
    }

    /**
     * Force class initialization (and thus block/item registration). Must be called
     * eagerly from a ModInitializer during mod init — before datapack/recipe loading —
     * otherwise the item is missing when recipes referencing it are validated.
     */
    public static void init() {
        net.minecraft.world.level.block.entity.BlockEntityTypes.BRUSHABLE_BLOCK.addValidBlock(DISTURBED_EARTH);
    }
}