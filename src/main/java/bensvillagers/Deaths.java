package bensvillagers;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Witch;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.monster.zombie.ZombieVillager;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.raid.Raider;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.block.entity.BrushableBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.TagValueOutput;

import bensvillagers.mixin.BrushableBlockEntityAccess;

/**
 * Deaths, and coming back (the D stories). A villager on the registrar's roll who dies leaves something
 * behind that depends on how they died; the registrar hears of it
 * from whoever saw it or finds the bed empty, the inspector
 * finds out how it happened ({@link Inspectors}), and the witch doctor brings them back from their keepsake and a totem of undying.
 */
final class Deaths {
    /** How long an item lies on the ground before it despawns, in ticks. */
    private static final int ITEM_LIFETIME = 6000;
    /** How far from where they died remains may settle, sideways. */
    private static final int SPREAD = 3;
    /** How long a keepsake nobody has touched floats before it goes down, in ticks. */
    private static final int FLOAT_TICKS = 600;
    /** How near a villager must be to see how someone dies. */
    private static final double WITNESS_RANGE = 16;

    private final Supplier<VillageStore> store;
    private final Deeds deeds;

    Deaths(Supplier<VillageStore> store, Deeds deeds) {
        this.store = store;
        this.deeds = deeds;
    }

    // ---- Dying ----

    void died(LivingEntity entity, DamageSource source) {
        if (!(entity.level() instanceof ServerLevel level) || store.get() == null) return;
        if (entity instanceof Villager villager) {
            villagerDied(level, villager, source);
            return;
        }
        Death held = store.get().deathHeldBy(entity.getUUID());
        if (held == null) return;
        BlockPos at = entity.blockPosition();
        switch (held.state()) {
            // The keepsake falls out of their hand, as anything a mob picked up does.
            case CARRIED -> store.get().setDeath(held.heldBy(null).with(Death.State.LOOSE, at.getX(), at.getY(), at.getZ()));
            case ZOMBIE_VILLAGER -> {
                Death tainted = held.tainted(at.getX(), at.getY(), at.getZ());
                bury(level, tainted, at, false);
            }
            // Also in the middle of the ritual: it ends there, and what was laid on the altar stays.
            case WITCH, RITUAL -> bury(level, held.heldBy(null), at, false);
            default -> {}
        }
    }

    private void villagerDied(ServerLevel level, Villager villager, DamageSource source) {
        if (!counts(villager)) return;
        // A zombie on Normal or Hard turns them in the same blow; that was written down as they turned.
        Death turned = store.get().death(villager.getUUID());
        if (turned != null && turned.state() == Death.State.ZOMBIE_VILLAGER && turned.day() == Rounds.day(level)) return;
        Entity attacker = source.getEntity();
        Death.Cause cause = source.is(DamageTypes.LAVA) ? Death.Cause.LAVA
                : source.is(DamageTypes.DROWN) ? Death.Cause.DROWNED
                : attacker instanceof Player ? Death.Cause.PLAYER
                : attacker instanceof Zombie ? Death.Cause.ZOMBIE
                : attacker instanceof Raider ? Death.Cause.RAID
                : source.is(DamageTypes.FALL) ? Death.Cause.FELL
                : Death.Cause.OTHER;
        BlockPos at = villager.blockPosition();
        UUID killer = attacker instanceof Player p ? p.getUUID() : null;
        String killerName = attacker instanceof Player p ? p.getGameProfile().name() : null;
        Death death = record(level, villager, cause, Death.State.REMAINS, at, null, killer, killerName);
        keep(level, villager);
        switch (cause) {
            case LAVA -> store.get().setDeath(death.with(Death.State.GONE).markKnown()); // nothing to look into
            case ZOMBIE, RAID -> {
                if (attacker instanceof Mob mob && mob.isAlive()) carry(mob, death);
                else bury(level, death, at, false);
            }
            case DROWNED -> {
                Drift.Rest rest = Drift.settle(level, at, Deaths::canHoldRemains);
                if (rest == null) {
                    bury(level, death, at, true);
                    return;
                }
                lay(level, death, rest.bed());
                BlockPos in = rest.in(), lies = rest.bed();
                store.get().setDeath(death.driftedTo(lies.getX(), lies.getY(), lies.getZ(), in.getX(), in.getY(), in.getZ()));
                Log.event("DEATH " + death.name() + " went in at " + in.toShortString() + " and drifted to " + lies.toShortString());
            }
            default -> bury(level, death, at, false);
        }
    }

    /** Villagers who turn into a zombie villager or, by lightning, a witch; and zombie villagers cured. */
    void converted(Mob before, Mob after) {
        if (!(before.level() instanceof ServerLevel level) || store.get() == null) return;
        if (before instanceof Villager villager && (after instanceof ZombieVillager || after instanceof Witch)) {
            if (!counts(villager)) return;
            boolean witch = after instanceof Witch;
            Death death = record(level, villager, witch ? Death.Cause.LIGHTNING : Death.Cause.TURNED,
                    witch ? Death.State.WITCH : Death.State.ZOMBIE_VILLAGER, villager.blockPosition(), after.getUUID(), null, null);
            keep(level, villager);
            store.get().setDeath(death);
            after.setPersistenceRequired(); // or whoever looks for them would find nobody
        } else if (before instanceof ZombieVillager && after instanceof Villager cured) {
            Death death = store.get().deathHeldBy(before.getUUID());
            if (death == null || death.state() != Death.State.ZOMBIE_VILLAGER) return;
            welcomeBack(level, cured, death);
            store.get().setDeath(death.heldBy(null).with(Death.State.BACK));
            Log.event("DEATH cured: " + death.name());
        }
    }

    /** Whether a registrar would miss them: they are on the roll, or a deed names them. */
    private boolean counts(Villager villager) {
        UUID id = villager.getUUID();
        return store.get().resident(id) != null || store.get().deedOf(id, Deed.Kind.BED) != null
                || store.get().deedOf(id, Deed.Kind.JOB) != null;
    }

    /** Every villager who is awake, near and has them in sight knows what happened. */
    private void witness(ServerLevel level, Villager villager) {
        java.util.Set<UUID> witnesses = new java.util.LinkedHashSet<>();
        for (Villager other : level.getEntitiesOfClass(Villager.class, villager.getBoundingBox().inflate(WITNESS_RANGE), Villager::isAlive)) {
            if (other != villager && !other.isSleeping() && other.distanceTo(villager) <= WITNESS_RANGE
                    && other.hasLineOfSight(villager)) witnesses.add(other.getUUID());
        }
        store.get().setWitnesses(villager.getUUID(), witnesses);
        if (!witnesses.isEmpty()) Log.event("NEWS " + witnesses.size() + " saw what happened to " + deeds.nameOf(villager));
    }

    void chatted(Villager one, Villager other) {
        if (store.get() != null) store.get().shareNews(one.getUUID(), other.getUUID());
    }

    /** A registrar meets someone who knows of a death: it goes in the book, with how it happened. */
    void hear(ServerLevel level, Villager registrar, Villager teller) {
        for (UUID dead : store.get().newsOf(teller.getUUID())) {
            Death death = store.get().death(dead);
            if (death == null) continue;
            if (!death.noted()) deeds.rounds.bury(level, dead);
            store.get().setDeath(store.get().death(dead).markNoted().markKnown());
            Log.event("NEWS " + deeds.nameOf(registrar) + " heard about " + death.name() + ": " + death.cause());
        }
    }

    private Death record(ServerLevel level, Villager villager, Death.Cause cause, Death.State state, BlockPos at,
            UUID holder, UUID killer, String killerName) {
        witness(level, villager);
        store.get().clearSold(villager.getUUID());
        nameCase(level, villager.getUUID(), cause, at, CaseTitle.hourAt(level.getOverworldClockTime()));
        Deed bed = store.get().deedOf(villager.getUUID(), Deed.Kind.BED);
        return new Death(villager.getUUID(), deeds.nameOf(villager), cause, state, at.getX(), at.getY(), at.getZ(),
                bed == null ? 0 : bed.x(), bed == null ? Death.NO_BED : bed.y(), bed == null ? 0 : bed.z(),
                Rounds.day(level), false, false, false, holder, killer, killerName, -1,
                false, true, at.getX(), at.getY(), at.getZ());
    }

    private CaseTitle nameCase(ServerLevel level, UUID dead, Death.Cause cause, BlockPos at, String hour) {
        String biome = level.getBiome(at).unwrapKey().map(key -> key.identifier().getPath()).orElse("");
        CaseTitle title = CaseTitle.choose(cause, CaseTitle.placeIn(biome, at.getY() < level.getSeaLevel() - 12), hour,
                store.get().caseTitlesBut(dead), java.util.random.RandomGenerator.getDefault());
        store.get().setCaseTitle(dead, title);
        return title;
    }

    /** What the inspector calls the case. */
    Component caseTitle(ServerLevel level, Death death) {
        CaseTitle title = store.get().caseTitle(death.villager());
        // They died before cases had titles.
        if (title == null) title = nameCase(level, death.villager(), death.cause(), new BlockPos(death.sceneX(), death.sceneY(), death.sceneZ()), "-");
        return title.text(trade(death).orElse(net.minecraft.world.entity.EntityTypes.VILLAGER.getDescription()));
    }

    /** The registrar has noticed: from now on the death is in the book. */
    void noticed(UUID villager) {
        Death death = store.get().death(villager);
        if (death != null && !death.noted()) store.get().setDeath(death.markNoted());
    }

    // ---- What is left ----

    private void carry(Mob holder, Death death) {
        ItemStack old = holder.getItemBySlot(EquipmentSlot.OFFHAND);
        if (!old.isEmpty() && holder.level() instanceof ServerLevel level) {
            holder.spawnAtLocation(level, old);
            // They have killed before: that one's keepsake falls out of their hand for this one's.
            Death before = old.is(ModItems.KEEPSAKE) ? store.get().death(old.get(ModItems.VILLAGER)) : null;
            if (before != null && before.state() == Death.State.CARRIED) {
                store.get().setDeath(before.heldBy(null).with(Death.State.LOOSE, holder.getBlockX(), holder.getBlockY(), holder.getBlockZ()));
            }
        }
        holder.setItemSlot(EquipmentSlot.OFFHAND, keepsakeOf(death));
        holder.setGuaranteedDrop(EquipmentSlot.OFFHAND);
        holder.setPersistenceRequired();
        store.get().setDeath(death.heldBy(holder.getUUID()).with(Death.State.CARRIED));
    }

    ItemStack keepsakeOf(Death death) {
        String profession = soul(death.villager())
                .map(tag -> tag.getCompoundOrEmpty("VillagerData").getStringOr("profession", "")).orElse("");
        return ModItems.keepsake(death.villager(), death.name(), death.tainted(), profession);
    }

    /**
     * Their remains settle into the ground: suspicious sand or gravel on sand or gravel, else
     * disturbed earth. With no such ground near, the keepsake stays on the ground for good.
     */
    private void bury(ServerLevel level, Death death, BlockPos at, boolean sink) {
        BlockPos spot = sink ? bottomNear(level, at) : null;
        if (spot == null) spot = groundNear(level, at, sink);
        if (spot == null) {
            ItemEntity item = new ItemEntity(level, at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.5, keepsakeOf(death));
            item.setUnlimitedLifetime();
            level.addFreshEntity(item);
            store.get().setDeath(death.with(Death.State.LOOSE, at.getX(), at.getY(), at.getZ()));
            return;
        }
        lay(level, death, spot);
        store.get().setDeath(death.with(Death.State.REMAINS, spot.getX(), spot.getY(), spot.getZ()));
    }

    private void lay(ServerLevel level, Death death, BlockPos spot) {
        BlockState ground = level.getBlockState(spot);
        Block remains = ground.is(Blocks.SAND) ? Blocks.SUSPICIOUS_SAND
                : ground.is(Blocks.GRAVEL) || isRiverbedStone(ground) ? Blocks.SUSPICIOUS_GRAVEL : ModBlocks.DISTURBED_EARTH;
        level.setBlock(spot, remains.defaultBlockState(), Block.UPDATE_ALL);
        if (level.getBlockEntity(spot) instanceof BrushableBlockEntity brushable) {
            ((BrushableBlockEntityAccess) brushable).bensvillagers$setItem(keepsakeOf(death));
            brushable.setChanged();
        }
    }

    /** Once a second. */
    void tick(ServerLevel level) {
        if (store.get() == null) return;
        for (Death death : store.get().allDeaths()) {
            BlockPos at = new BlockPos(death.x(), death.y(), death.z());
            if (death.state() == Death.State.REMAINS && level.isLoaded(at) && !holdsKeepsake(level.getBlockEntity(at), death)) lose(death);
        }
        sink(level);
    }

    private static boolean holdsKeepsake(net.minecraft.world.level.block.entity.BlockEntity block, Death death) {
        return block instanceof BrushableBlockEntity remains && remains.getItem().is(ModItems.KEEPSAKE)
                && death.villager().equals(remains.getItem().get(ModItems.VILLAGER));
    }

    /** Dug up, blown up or fallen: as with suspicious sand, only a brush gets out what is inside. */
    private void lose(Death death) {
        store.get().setDeath(death.with(Death.State.GONE));
        Log.event("DEATH the remains of " + death.name() + " were destroyed");
    }

    /** A keepsake that fell in water, and that nobody has picked up, sinks and is buried. */
    private void sink(ServerLevel level) {
        if (store.get().allDeaths().stream().noneMatch(d -> d.state() == Death.State.LOOSE)) return;
        List<ItemEntity> afloat = new ArrayList<>();
        level.getEntities(EntityTypeTest.forClass(ItemEntity.class), item -> item.isAlive() && item.tickCount >= FLOAT_TICKS
                && item.isInWater() && item.getItem().is(ModItems.KEEPSAKE), afloat);
        for (ItemEntity item : afloat) {
            Death death = store.get().death(item.getItem().get(ModItems.VILLAGER));
            if (death == null || death.state() != Death.State.LOOSE || bottomNear(level, item.blockPosition()) == null) continue;
            BlockPos at = item.blockPosition();
            item.discard();
            bury(level, death.heldBy(null), at, true);
            Log.event("DEATH the keepsake of " + death.name() + " sank at " + at.toShortString());
        }
    }

    /**
     * Where something comes to rest under water: in soft ground if there is any close by, else in
     * stone or clay, which turns to gravel. Never in anything built, and not down a flooded cave
     * under a river if the riverbed is close by.
     */
    private static BlockPos bottomNear(ServerLevel level, BlockPos at) {
        BlockPos best = null;
        int bestRank = 4;
        for (int r = 0; r <= SPREAD; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    BlockPos ground = surface(level, at.offset(dx, 0, dz), 64);
                    if (ground == null || !level.getFluidState(ground.above()).is(net.minecraft.tags.FluidTags.WATER)) continue;
                    boolean soft = canHoldRemains(level, ground);
                    if (!soft && (!isRiverbedStone(level.getBlockState(ground)) || level.getBlockState(ground.below()).canBeReplaced())) continue;
                    int rank = (at.getY() - ground.getY() > Drift.RIVER_DEPTH ? 2 : 0) + (soft ? 0 : 1);
                    if (rank < bestRank) {
                        best = ground;
                        bestRank = rank;
                    }
                }
            }
        }
        return best;
    }

    private static boolean isRiverbedStone(BlockState state) {
        return state.is(BlockTags.BASE_STONE_OVERWORLD) || state.is(Blocks.CLAY);
    }

    /** The nearest ground block that can hold remains: the one under them first, then around. */
    private static BlockPos groundNear(ServerLevel level, BlockPos at, boolean sink) {
        int depth = sink ? 32 : 6;
        for (int r = 0; r <= SPREAD; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    BlockPos ground = surface(level, at.offset(dx, 2, dz), depth + 2);
                    if (ground != null && canHoldRemains(level, ground)) return ground;
                }
            }
        }
        return null;
    }

    /** The first block going down that isn't air, water or a plant. */
    private static BlockPos surface(ServerLevel level, BlockPos from, int depth) {
        BlockPos.MutableBlockPos pos = from.mutable();
        for (int i = 0; i < depth; i++, pos.move(0, -1, 0)) {
            BlockState state = level.getBlockState(pos);
            if (state.isAir() || state.canBeReplaced() || !state.getFluidState().isEmpty() && state.is(Blocks.WATER)) continue;
            return pos.immutable();
        }
        return null;
    }

    private static boolean canHoldRemains(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        boolean earth = state.is(Blocks.SAND) || state.is(Blocks.GRAVEL) || state.is(BlockTags.DIRT)
                || state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.PODZOL) || state.is(Blocks.MYCELIUM)
                || state.is(Blocks.COARSE_DIRT) || state.is(Blocks.ROOTED_DIRT) || state.is(Blocks.MUD)
                || state.is(Blocks.DIRT_PATH) || state.is(Blocks.FARMLAND);
        // Remains fall like sand, and would break, with nothing under them.
        return earth && !level.getBlockState(pos.below()).canBeReplaced();
    }

    /** Keepsakes on the ground, by item entity: one just picked up is empty by the time it is gone. */
    private final java.util.Map<UUID, UUID> lying = new java.util.HashMap<>();

    void itemLoaded(Entity entity) {
        if (entity instanceof ItemEntity item && item.getItem().is(ModItems.KEEPSAKE) && item.getItem().get(ModItems.VILLAGER) != null) {
            UUID dead = item.getItem().get(ModItems.VILLAGER);
            lying.put(item.getUUID(), dead);
            Death death = store.get() == null ? null : store.get().death(dead);
            // Just brushed out of the ground.
            if (death != null && (death.state() == Death.State.REMAINS || death.state() == Death.State.GONE)) {
                store.get().setDeath(death.with(Death.State.LOOSE, item.getBlockX(), item.getBlockY(), item.getBlockZ()));
            }
        }
    }

    /** With no room left a player in creative makes what they touch disappear. A keepsake stays where it is. */
    static boolean mayPickUp(ItemStack stack, Player player) {
        return !stack.is(ModItems.KEEPSAKE) || !player.hasInfiniteMaterials() || player.getInventory().getFreeSlot() >= 0;
    }

    /** A keepsake on the ground despawned, burned or was picked up. */
    void itemRemoved(Entity entity) {
        if (!(entity instanceof ItemEntity item) || !(item.level() instanceof ServerLevel level) || store.get() == null) return;
        UUID dead = lying.remove(item.getUUID());
        if (dead == null || entity.getRemovalReason() == null) return;
        Death death = store.get().death(dead);
        if (death == null || death.state() == Death.State.BACK || deeds.doctors.isOnAltar(level, death)) return;
        switch (entity.getRemovalReason()) {
            case KILLED -> store.get().setDeath(death.with(Death.State.GONE)); // lava, fire, cactus
            case DISCARDED -> {
                if (item.getAge() >= ITEM_LIFETIME - 1) bury(level, death.heldBy(null), item.blockPosition(), false);
                else store.get().setDeath(death.heldBy(null).with(Death.State.RECOVERED));
            }
            default -> {}
        }
    }

    /** Digging up remains destroys the keepsake; from a broken altar it drops. */
    void blockBroken(ServerLevel level, BlockPos pos, net.minecraft.world.level.block.entity.BlockEntity blockEntity) {
        if (store.get() == null) return;
        for (Death death : store.get().allDeaths()) {
            if (death.state() == Death.State.REMAINS && death.x() == pos.getX() && death.y() == pos.getY() && death.z() == pos.getZ()) {
                lose(death);
            } else if (death.state() == Death.State.RITUAL && WitchDoctors.holds(blockEntity, death)) {
                ItemEntity item = new ItemEntity(level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, keepsakeOf(death));
                item.setUnlimitedLifetime();
                level.addFreshEntity(item);
                store.get().setDeath(death.with(Death.State.LOOSE, pos.getX(), pos.getY(), pos.getZ()));
            }
        }
    }

    // ---- Keeping the villager to bring back ----

    private void keep(ServerLevel level, Villager villager) {
        Path folder = store.get().soulsFolder();
        if (folder == null) return;
        try {
            TagValueOutput out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
            villager.saveWithoutId(out);
            Files.createDirectories(folder);
            NbtIo.writeCompressed(out.buildResult(), folder.resolve(villager.getUUID() + ".dat"));
        } catch (IOException e) {
            Log.eventError("DEATH could not keep " + villager.getUUID(), e);
        }
    }

    Optional<CompoundTag> soul(UUID villager) {
        Path folder = store.get().soulsFolder();
        if (folder == null) return Optional.empty();
        try {
            return Optional.of(NbtIo.readCompressed(folder.resolve(villager + ".dat"), NbtAccounter.unlimitedHeap()));
        } catch (IOException e) {
            Log.eventError("DEATH could not read " + villager, e);
            return Optional.empty();
        }
    }

    // ---- Villagers and players ----

    InteractionResult useOnVillager(Player player, ServerLevel level, InteractionHand hand, Villager villager) {
        if (hand != InteractionHand.MAIN_HAND || store.get() == null) return InteractionResult.PASS;
        if (villager.getVillagerData().profession().is(ModVillagers.REGISTRAR)) {
            // Maps to remains are the inspector's now; one he offered before is withdrawn.
            villager.getOffers().removeIf(offer -> offer.getResult().has(ModItems.REMAINS_MAP));
            return InteractionResult.PASS;
        }
        return deeds.inspectors.hand(level, player, villager);
    }

    /**
     * They are on the roll again, under their old name. A cured villager keeps their deed; one
     * brought back gets it again from the registrar if their bed is still free.
     */
    void welcomeBack(ServerLevel level, Villager villager, Death death) {
        Resident dead = store.get().resident(death.villager());
        if (dead != null) deeds.census.remove(dead); // or the registrar would come to let their deeds go
        boolean renewed = !villager.getUUID().equals(death.villager());
        if (renewed) {
            String name = store.get().villagerName(death.villager());
            if (name != null) store.get().setVillagerName(villager.getUUID(), name);
            for (Deed deed : store.get().allDeeds()) {
                if (death.villager().equals(deed.owner())) deeds.remove(level, deed);
            }
        }
        BlockPos bed = death.hasBed() ? new BlockPos(death.bedX(), death.bedY(), death.bedZ()) : null;
        // One nobody can walk to is no use to them: the registrar finds them another.
        if (bed != null && !(renewed && BedAccess.isShutOff(level, villager, bed))) {
            deeds.grant(level, villager, bed,
                    death.state() == Death.State.ZOMBIE_VILLAGER);
        }
    }

    // ---- What the book says ----

    /** They are kept in the order they happened, so of the same day the last comes first too. */
    static List<Death> latestFirst(List<Death> deaths) {
        List<Death> out = new ArrayList<>(deaths);
        java.util.Collections.reverse(out);
        out.sort(Comparator.comparingLong(Death::day).reversed());
        return out;
    }

    /** Who of a village's people died and when: how and where is for the inspector to tell. */
    List<List<Component>> pages(Settlement village) {
        List<List<Component>> blocks = new ArrayList<>();
        List<Death> noted = latestFirst(store.get().allDeaths()).stream().filter(Death::noted)
                .filter(d -> d.hasBed() ? village.includes(d.bedX(), d.bedZ()) : village.includes(d.sceneX(), d.sceneZ())).toList();
        if (noted.isEmpty()) return blocks;
        List<Component> title = new ArrayList<>();
        title.add(Component.translatable("death.bens-villagers.title").withStyle(ChatFormatting.BOLD));
        blocks.add(title);
        for (Death death : noted) {
            List<Component> block = new ArrayList<>();
            block.add(Component.literal(death.name()).withStyle(ChatFormatting.UNDERLINE));
            block.add(Component.translatable("death.bens-villagers.day", death.day()));
            if (death.state() == Death.State.BACK) block.add(whereabouts(death).withStyle(ChatFormatting.GRAY));
            blocks.add(block);
        }
        return blocks;
    }

    static Component cause(Death death) {
        return death.killerName() != null ? Component.translatable("death.bens-villagers.cause.player", death.killerName())
                : Component.translatable("death.bens-villagers.cause." + death.cause().name().toLowerCase());
    }

    /** What they worked as, if they had a job. */
    Optional<Component> trade(Death death) {
        return soul(death.villager()).map(tag -> tag.getCompoundOrEmpty("VillagerData").getStringOr("profession", ""))
                .map(net.minecraft.resources.Identifier::tryParse)
                .filter(id -> !id.equals(net.minecraft.world.entity.npc.villager.VillagerProfession.NONE.identifier()))
                .flatMap(net.minecraft.core.registries.BuiltInRegistries.VILLAGER_PROFESSION::getOptional)
                .map(net.minecraft.world.entity.npc.villager.VillagerProfession::name);
    }

    /** Where they are now, for the inspector's report. */
    static net.minecraft.network.chat.MutableComponent whereabouts(Death death) {
        if (death.lost()) {
            return Component.translatable("death.bens-villagers.went_in", death.sceneX(), death.sceneY(), death.sceneZ());
        }
        if (death.state() == Death.State.TAKEN || death.state() == Death.State.OUTPOST) {
            return Component.translatable("death.bens-villagers.state.outpost", death.x(), death.z());
        }
        return Component.translatable("death.bens-villagers.state." + death.state().name().toLowerCase(),
                death.x(), death.y(), death.z());
    }
}
