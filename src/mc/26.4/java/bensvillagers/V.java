package bensvillagers;

import java.util.Set;
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;

/** What differs between the Minecraft versions this mod is built for: this is the 26.4 side. */
final class V {
    private V() {}

    static final GuiPipeline TEXTURED = GuiPipeline.TEXTURED;

    static void setVisible(AbstractWidget widget, boolean visible) {
        widget.setVisible(visible);
    }

    static boolean highlighted(AbstractWidget widget) {
        return widget.isHighlighted();
    }

    static KeyEvent key(int key, int scancode, int modifiers) {
        return new KeyEvent(key, scancode, modifiers, false);
    }

    static BlockBehaviour.Properties woodSound(BlockBehaviour.Properties p) { return p.sound(BlockSoundSets.WOOD); }
    static BlockBehaviour.Properties gravelSound(BlockBehaviour.Properties p) { return p.sound(BlockSoundSets.GRAVEL); }
    static BlockBehaviour.Properties amethystSound(BlockBehaviour.Properties p) { return p.sound(BlockSoundSets.AMETHYST_BLOCK); }

    /** A workplace: its point of interest, found at every state of the block. */
    static void workplace(Identifier id, Block block) {
        Set<BlockState> states = Set.copyOf(block.getStateDefinition().getPossibleStates());
        Holder<PoiType> type = Registry.registerForHolder(BuiltInRegistries.POINT_OF_INTEREST_TYPE, id, new PoiType(states, 1, 1));
        bensvillagers.mixin.PoiTypesAccess.bensvillagers$registerBlockStates(type, states);
    }

    static void townMapScreen() {
        MenuScreens.ScreenConstructor<net.minecraft.world.inventory.AbstractContainerMenu, TownMapScreen> screen =
                (menu, inventory, title) -> new TownMapScreen(inventory.player, menu, null);
        Registry.register(BuiltInClientRegistries.MENU_SCREEN,
                ResourceKey.create(ClientRegistries.MENU_SCREEN, BuiltInRegistries.MENU.getKey(ModItems.TOWN_MAP_MENU)), screen);
    }

    /** For testing: the world generation of another seed. */
    static RandomState randomState(ServerLevel level, NoiseBasedChunkGenerator noise, long seed) {
        return RandomState.createForGenerator(level.registryAccess().lookupOrThrow(Registries.NOISE), seed, noise, level);
    }

    /** For testing: plans a structure as the world would, or returns null if it can't go there. */
    static net.minecraft.world.level.levelgen.structure.StructureStart plan(ServerLevel level, Holder<net.minecraft.world.level.levelgen.structure.Structure> structure,
            net.minecraft.world.level.chunk.ChunkGenerator generator, RandomState random, long seed, net.minecraft.world.level.ChunkPos chunk) {
        var start = structure.value().generate(structure, level.dimension(), level.registryAccess(), generator,
                generator.getBiomeSource(), random.createClimateSampler(net.minecraft.world.level.levelgen.densityfunction.SamplerContext.EMPTY_UNCACHED), random,
                level.getServer().getStructureTemplateManager(), seed, chunk, level, structure.value().biomes()::contains);
        return start == null || start.getPieces().isEmpty() ? null : start;
    }
}
