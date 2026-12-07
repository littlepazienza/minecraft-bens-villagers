package minecraftworldmap;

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
            MinecraftWorldMapMod.MOD_ID, "town_map");

    /** Right-click this block to open the town map overlay. */
    public static final TownMapBlock TOWN_MAP = register();

    private static TownMapBlock register() {
        ResourceKey<Block> blockKey = ResourceKey.create(Registries.BLOCK, TOWN_MAP_ID);
        TownMapBlock block = new TownMapBlock();
        Registry.register(BuiltInRegistries.BLOCK, blockKey, block);

        ResourceKey<Item> itemKey = ResourceKey.create(Registries.ITEM, TOWN_MAP_ID);
        Registry.register(BuiltInRegistries.ITEM, itemKey,
                new BlockItem(block, new Item.Properties().setId(itemKey)));
        return block;
    }

    /**
     * Force class initialization (and thus block/item registration). Must be called
     * eagerly from a ModInitializer during mod init — before datapack/recipe loading —
     * otherwise the item is missing when recipes referencing it are validated.
     */
    public static void init() {}
}