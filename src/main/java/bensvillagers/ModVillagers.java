package bensvillagers;

import com.google.common.collect.ImmutableSet;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.function.Predicate;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.item.trading.TradeSet;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

/** The registrar: the villager who works at a Town Map and keeps the village's deeds. */
public final class ModVillagers {
    private static final Identifier ID = Identifier.fromNamespaceAndPath(BensVillagersMod.MOD_ID, "registrar");
    static final ResourceKey<PoiType> WORKPLACE = ResourceKey.create(Registries.POINT_OF_INTEREST_TYPE, ID);
    static final ResourceKey<VillagerProfession> REGISTRAR = ResourceKey.create(Registries.VILLAGER_PROFESSION, ID);
    private static final Identifier WITCH_DOCTOR_ID = Identifier.fromNamespaceAndPath(BensVillagersMod.MOD_ID, "witch_doctor");
    static final ResourceKey<PoiType> ALTAR = ResourceKey.create(Registries.POINT_OF_INTEREST_TYPE, WITCH_DOCTOR_ID);
    /** Brings back the dead, at their altar. */
    static final ResourceKey<VillagerProfession> WITCH_DOCTOR = ResourceKey.create(Registries.VILLAGER_PROFESSION, WITCH_DOCTOR_ID);

    private static final Identifier INSPECTOR_ID = Identifier.fromNamespaceAndPath(BensVillagersMod.MOD_ID, "inspector");
    static final ResourceKey<PoiType> CELLO = ResourceKey.create(Registries.POINT_OF_INTEREST_TYPE, INSPECTOR_ID);
    /** Finds out how people died, and where they are now. */
    static final ResourceKey<VillagerProfession> INSPECTOR = ResourceKey.create(Registries.VILLAGER_PROFESSION, INSPECTOR_ID);

    /** When the witch doctor sleeps, works and goes to the bell: see data/bens-villagers/timeline. */
    static final net.minecraft.world.attribute.EnvironmentAttribute<net.minecraft.world.entity.schedule.Activity> WITCH_DOCTOR_HOURS =
            net.minecraft.world.attribute.EnvironmentAttribute.builder(net.minecraft.world.attribute.AttributeTypes.ACTIVITY)
                    .defaultValue(net.minecraft.world.entity.schedule.Activity.IDLE).build();

    private ModVillagers() {}

    /** Must run during mod init, after {@link ModBlocks#init()}. */
    static void init() {
        V.workplace(ID, ModBlocks.TOWN_MAP);
        profession(ID, REGISTRAR, WORKPLACE, SoundEvents.VILLAGER_WORK_CARTOGRAPHER);
        V.workplace(WITCH_DOCTOR_ID, ModBlocks.ALTAR);
        Registry.register(BuiltInRegistries.ENVIRONMENT_ATTRIBUTE,
                Identifier.fromNamespaceAndPath(BensVillagersMod.MOD_ID, "gameplay/witch_doctor_activity"), WITCH_DOCTOR_HOURS);
        profession(WITCH_DOCTOR_ID, WITCH_DOCTOR, ALTAR, SoundEvents.VILLAGER_WORK_CLERIC);
        // One place, not one for each half.
        V.workplace(INSPECTOR_ID, ModBlocks.CELLO.getStateDefinition().getPossibleStates().stream()
                .filter(state -> state.getValue(CelloBlock.HALF) == DoubleBlockHalf.LOWER).collect(java.util.stream.Collectors.toSet()));
        // He has nothing to sell.
        profession(INSPECTOR_ID, INSPECTOR, CELLO, SoundEvents.VILLAGER_WORK_CARTOGRAPHER, new Int2ObjectOpenHashMap<>());
    }

    private static void profession(Identifier id, ResourceKey<VillagerProfession> key, ResourceKey<PoiType> poi,
            net.minecraft.sounds.SoundEvent sound) {
        Int2ObjectMap<ResourceKey<TradeSet>> trades = new Int2ObjectOpenHashMap<>();
        for (int level = 1; level <= 5; level++) {
            trades.put(level, ResourceKey.create(Registries.TRADE_SET, id.withSuffix("/level_" + level)));
        }
        profession(id, key, poi, sound, trades);
    }

    private static void profession(Identifier id, ResourceKey<VillagerProfession> key, ResourceKey<PoiType> poi,
            net.minecraft.sounds.SoundEvent sound, Int2ObjectMap<ResourceKey<TradeSet>> trades) {
        Predicate<Holder<PoiType>> workplace = type -> type.is(poi);
        Registry.register(BuiltInRegistries.VILLAGER_PROFESSION, key, new VillagerProfession(
                Component.translatable("entity.bens-villagers.villager." + id.getPath()), workplace, workplace,
                ImmutableSet.of(), ImmutableSet.of(), sound, trades));
    }

    /**
     * Lets villagers find Town Maps placed before this version. The game only looks for workplaces
     * in parts of the world where it hasn't noted any yet, and near a village it usually has.
     */
    static void noteTownMaps(ServerLevel level, LevelChunk chunk, boolean generated) {
        if (generated) return;
        PoiManager places = level.getPoiManager();
        LevelChunkSection[] sections = chunk.getSections();
        int minX = chunk.getPos().getMinBlockX(), minZ = chunk.getPos().getMinBlockZ();
        for (int i = 0; i < sections.length; i++) {
            if (!sections[i].maybeHas(state -> state.is(ModBlocks.TOWN_MAP))) continue;
            int minY = chunk.getSectionYFromSectionIndex(i) * 16;
            for (BlockPos pos : BlockPos.betweenClosed(minX, minY, minZ, minX + 15, minY + 15, minZ + 15)) {
                if (!chunk.getBlockState(pos).is(ModBlocks.TOWN_MAP) || places.getType(pos).isPresent()) continue;
                places.add(pos.immutable(), BuiltInRegistries.POINT_OF_INTEREST_TYPE.getOrThrow(WORKPLACE));
            }
        }
    }
}
