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
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Witch;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.monster.zombie.ZombieVillager;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.raid.Raider;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BrushableBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.maps.MapDecorationTypes;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;

import bensvillagers.mixin.BrushableBlockEntityAccess;

/**
 * Deaths, and coming back (the D stories). A villager with a deed who dies leaves something
 * behind that depends on how they died; the registrar writes it down and sells maps to it; the
 * witch doctor brings them back from their keepsake and a totem of undying.
 */
final class Deaths {
    /** How long an item lies on the ground before it despawns, in ticks. */
    private static final int ITEM_LIFETIME = 6000;
    /** How far from where they died remains may settle, sideways. */
    private static final int SPREAD = 3;
    /** How far a witch may be from the altar to be turned back. */
    private static final double ALTAR_RANGE = 6;
    static final int MAP_LEVEL = 3;
    private static final int MAP_PRICE = 8;

    private final Supplier<VillageStore> store;
    private final Deeds deeds;
    private int ticks;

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
        Deed bed = store.get().deedOf(villager.getUUID(), Deed.Kind.BED);
        if (bed == null && store.get().deedOf(villager.getUUID(), Deed.Kind.JOB) == null) return;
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
            case LAVA -> store.get().setDeath(death.with(Death.State.GONE));
            case ZOMBIE, RAID -> {
                if (attacker instanceof Mob mob && mob.isAlive()) carry(mob, death);
                else bury(level, death, at, false);
            }
            default -> bury(level, death, at, cause == Death.Cause.DROWNED);
        }
    }

    /** Villagers who turn into a zombie villager or, by lightning, a witch; and zombie villagers cured. */
    void converted(Mob before, Mob after) {
        if (!(before.level() instanceof ServerLevel level) || store.get() == null) return;
        if (before instanceof Villager villager && (after instanceof ZombieVillager || after instanceof Witch)) {
            if (store.get().deedOf(villager.getUUID(), Deed.Kind.BED) == null
                    && store.get().deedOf(villager.getUUID(), Deed.Kind.JOB) == null) return;
            boolean witch = after instanceof Witch;
            Death death = record(level, villager, witch ? Death.Cause.LIGHTNING : Death.Cause.TURNED,
                    witch ? Death.State.WITCH : Death.State.ZOMBIE_VILLAGER, villager.blockPosition(), after.getUUID(), null, null);
            keep(level, villager);
            store.get().setDeath(death);
            if (witch) after.setPersistenceRequired();
        } else if (before instanceof ZombieVillager && after instanceof Villager cured) {
            Death death = store.get().deathHeldBy(before.getUUID());
            if (death == null || death.state() != Death.State.ZOMBIE_VILLAGER) return;
            welcomeBack(level, cured, death);
            store.get().setDeath(death.heldBy(null).with(Death.State.BACK));
            Log.event("DEATH cured: " + death.name());
        }
    }

    private Death record(ServerLevel level, Villager villager, Death.Cause cause, Death.State state, BlockPos at,
            UUID holder, UUID killer, String killerName) {
        Deed bed = store.get().deedOf(villager.getUUID(), Deed.Kind.BED);
        return new Death(villager.getUUID(), deeds.nameOf(villager), cause, state, at.getX(), at.getY(), at.getZ(),
                bed == null ? 0 : bed.x(), bed == null ? Death.NO_BED : bed.y(), bed == null ? 0 : bed.z(),
                Rounds.day(level), false, false, false, holder, killer, killerName, -1);
    }

    /** The registrar has noticed: from now on the death is in the book and on his maps. */
    void noticed(UUID villager) {
        Death death = store.get().death(villager);
        if (death != null && !death.noted()) store.get().setDeath(death.markNoted());
    }

    // ---- What is left ----

    private void carry(Mob holder, Death death) {
        ItemStack old = holder.getItemBySlot(EquipmentSlot.OFFHAND);
        if (!old.isEmpty() && holder.level() instanceof ServerLevel level) holder.spawnAtLocation(level, old);
        holder.setItemSlot(EquipmentSlot.OFFHAND, keepsakeOf(death));
        holder.setGuaranteedDrop(EquipmentSlot.OFFHAND);
        holder.setPersistenceRequired();
        store.get().setDeath(death.heldBy(holder.getUUID()).with(Death.State.CARRIED));
    }

    private ItemStack keepsakeOf(Death death) {
        String profession = soul(death.villager())
                .map(tag -> tag.getCompoundOrEmpty("VillagerData").getStringOr("profession", "")).orElse("");
        return ModItems.keepsake(death.villager(), death.name(), death.tainted(), profession);
    }

    /**
     * Their remains settle into the ground: suspicious sand or gravel on sand or gravel, else
     * disturbed earth. With no such ground near, the keepsake stays on the ground for good.
     */
    private void bury(ServerLevel level, Death death, BlockPos at, boolean sink) {
        BlockPos spot = groundNear(level, at, sink);
        if (spot == null) {
            ItemEntity item = new ItemEntity(level, at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.5, keepsakeOf(death));
            item.setUnlimitedLifetime();
            level.addFreshEntity(item);
            store.get().setDeath(death.with(Death.State.LOOSE, at.getX(), at.getY(), at.getZ()));
            return;
        }
        BlockState ground = level.getBlockState(spot);
        Block remains = ground.is(Blocks.SAND) ? Blocks.SUSPICIOUS_SAND
                : ground.is(Blocks.GRAVEL) ? Blocks.SUSPICIOUS_GRAVEL : ModBlocks.DISTURBED_EARTH;
        level.setBlock(spot, remains.defaultBlockState(), Block.UPDATE_ALL);
        if (level.getBlockEntity(spot) instanceof BrushableBlockEntity brushable) {
            ((BrushableBlockEntityAccess) brushable).bensvillagers$setItem(keepsakeOf(death));
            brushable.setChanged();
        }
        store.get().setDeath(death.with(Death.State.REMAINS, spot.getX(), spot.getY(), spot.getZ()));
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

    /** A keepsake on the ground despawned, burned or was picked up. */
    void itemRemoved(Entity entity) {
        if (!(entity instanceof ItemEntity item) || !(item.level() instanceof ServerLevel level) || store.get() == null) return;
        ItemStack stack = item.getItem();
        if (!stack.is(ModItems.KEEPSAKE) || entity.getRemovalReason() == null) return;
        Death death = store.get().death(stack.get(ModItems.VILLAGER));
        if (death == null || death.state() == Death.State.BACK || death.state() == Death.State.RITUAL) return;
        switch (entity.getRemovalReason()) {
            case KILLED -> store.get().setDeath(death.with(Death.State.GONE)); // lava, fire, cactus
            case DISCARDED -> {
                if (item.getAge() >= ITEM_LIFETIME - 1) bury(level, death.heldBy(null), item.blockPosition(), false);
                else store.get().setDeath(death.heldBy(null).with(Death.State.RECOVERED));
            }
            default -> {}
        }
    }

    /** Remains mined instead of brushed are lost, as with suspicious sand. */
    /** Digging up remains instead of brushing them still turns up the keepsake. */
    void blockBroken(ServerLevel level, BlockPos pos, net.minecraft.world.level.block.entity.BlockEntity blockEntity) {
        if (store.get() == null) return;
        for (Death death : store.get().allDeaths()) {
            if (death.state() == Death.State.REMAINS && death.x() == pos.getX() && death.y() == pos.getY() && death.z() == pos.getZ()) {
                ItemStack keepsake = blockEntity instanceof net.minecraft.world.level.block.entity.BrushableBlockEntity remains
                        ? remains.getItem() : ItemStack.EMPTY;
                if (!keepsake.is(ModItems.KEEPSAKE)) keepsake = keepsakeOf(death);
                ItemEntity item = new ItemEntity(level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, keepsake.copy());
                item.setUnlimitedLifetime();
                level.addFreshEntity(item);
                store.get().setDeath(death.with(Death.State.LOOSE));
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

    private Optional<CompoundTag> soul(UUID villager) {
        Path folder = store.get().soulsFolder();
        if (folder == null) return Optional.empty();
        try {
            return Optional.of(NbtIo.readCompressed(folder.resolve(villager + ".dat"), NbtAccounter.unlimitedHeap()));
        } catch (IOException e) {
            Log.eventError("DEATH could not read " + villager, e);
            return Optional.empty();
        }
    }

    // ---- The witch doctor ----

    InteractionResult useOnVillager(Player player, ServerLevel level, InteractionHand hand, Villager villager) {
        if (hand != InteractionHand.MAIN_HAND || store.get() == null) return InteractionResult.PASS;
        if (villager.getVillagerData().profession().is(ModVillagers.REGISTRAR)) {
            offerMap(level, villager);
            return InteractionResult.PASS;
        }
        return InteractionResult.PASS;
    }

    /**
     * Lays something on an altar. A keepsake is refused if its villager can't be brought back,
     * or if the one laying it down killed them.
     */
    boolean offer(ServerLevel level, BlockPos pos, AltarBlockEntity altar, Player player, ItemStack stack) {
        if (store.get() == null || ritualAt(pos) != null) return false;
        if (stack.is(ModItems.KEEPSAKE)) {
            Death death = store.get().death(stack.get(ModItems.VILLAGER));
            if (death == null || death.state() == Death.State.BACK || death.state() == Death.State.RITUAL
                    || player.getUUID().equals(death.killer())) {
                level.playSound(null, pos, SoundEvents.VILLAGER_NO, SoundSource.NEUTRAL, 1f, 1f);
                return false;
            }
        }
        if (!altar.put(stack)) return false;
        level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 1f, 1f);
        return true;
    }

    /** Takes back what was laid down last, unless the ritual has begun. */
    void takeBack(ServerLevel level, BlockPos pos, AltarBlockEntity altar, Player player) {
        if (store.get() == null || ritualAt(pos) != null) return;
        ItemStack taken = altar.takeLast();
        if (!player.addItem(taken)) net.minecraft.world.Containers.dropItemStack(level, player.getX(), player.getY(), player.getZ(), taken);
        level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 1f, 0.7f);
    }

    /** With everything laid down and a witch doctor working the altar, the ritual begins. */
    void altarTick(ServerLevel level, BlockPos pos, AltarBlockEntity altar) {
        if (store.get() == null || altar.totem().isEmpty() || ritualAt(pos) != null) return;
        Death death = null;
        if (!altar.keepsake().isEmpty()) {
            Death owner = store.get().death(altar.keepsake().get(ModItems.VILLAGER));
            boolean tainted = Boolean.TRUE.equals(altar.keepsake().get(ModItems.TAINTED));
            if (owner == null || owner.state() == Death.State.BACK || owner.state() == Death.State.RITUAL || tainted && altar.apple().isEmpty()) return;
            death = owner.heldBy(null);
        } else {
            for (Death d : store.get().allDeaths()) {
                if (d.state() == Death.State.WITCH && level.getEntity(d.holder()) instanceof Witch witch
                        && witch.blockPosition().closerThan(pos, ALTAR_RANGE)) {
                    death = d;
                    break;
                }
            }
        }
        if (death == null) return;
        Villager doctor = doctorAt(level, pos);
        if (doctor == null) return;
        store.get().setDeath(death.ritualOn(Rounds.day(level), pos.getX(), pos.getY(), pos.getZ()));
        begin(level, doctor, pos);
        Log.event("WITCH DOCTOR begins bringing back " + death.name());
    }

    /** The altar was broken mid-ritual: the keepsake falls where it stood, a witch stays a witch. */
    void altarRemoved(ServerLevel level, BlockPos pos, AltarBlockEntity altar) {
        if (store.get() == null) return;
        Death death = ritualAt(pos);
        if (death == null) return;
        boolean witch = death.cause() == Death.Cause.LIGHTNING && death.holder() != null && altar.keepsake().isEmpty();
        store.get().setDeath(witch ? death.with(Death.State.WITCH) : death.with(Death.State.LOOSE, pos.getX(), pos.getY(), pos.getZ()));
    }

    private Death ritualAt(BlockPos pos) {
        for (Death d : store.get().allDeaths()) {
            if (d.state() == Death.State.RITUAL && d.x() == pos.getX() && d.y() == pos.getY() && d.z() == pos.getZ()) return d;
        }
        return null;
    }

    /** A witch doctor who works at this altar, if one is about. */
    private static Villager doctorAt(ServerLevel level, BlockPos altar) {
        return level.getEntitiesOfClass(Villager.class, new net.minecraft.world.phys.AABB(altar).inflate(64),
                v -> v.getVillagerData().profession().is(ModVillagers.WITCH_DOCTOR)
                        && v.getBrain().getMemory(MemoryModuleType.JOB_SITE).map(GlobalPos::pos).filter(altar::equals).isPresent())
                .stream().findFirst().orElse(null);
    }

    private static void begin(ServerLevel level, Villager doctor, BlockPos altar) {
        level.playSound(null, altar, SoundEvents.WITCH_CELEBRATE, SoundSource.NEUTRAL, 1f, 0.8f);
        level.sendParticles(ParticleTypes.WITCH, altar.getX() + 0.5, altar.getY() + 1.2, altar.getZ() + 0.5, 30, 0.4, 0.5, 0.4, 0);
    }

    /** At dawn after a ritual began, the villager walks out. */
    void tick(ServerLevel level) {
        if (++ticks < 20 || store.get() == null) return;
        ticks = 0;
        long today = Rounds.day(level);
        for (Death death : store.get().allDeaths()) {
            if (death.state() == Death.State.RITUAL && death.ritual() < today) finish(level, death);
            if (death.state() == Death.State.RITUAL) {
                BlockPos altar = new BlockPos(death.x(), death.y(), death.z());
                if (level.isLoaded(altar) && level.getRandom().nextInt(4) == 0) {
                    level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, altar.getX() + 0.5, altar.getY() + 1.1, altar.getZ() + 0.5,
                            2, 0.25, 0.1, 0.25, 0.01);
                }
            }
        }
    }

    private void finish(ServerLevel level, Death death) {
        BlockPos altar = new BlockPos(death.x(), death.y(), death.z());
        if (!level.isLoaded(altar)) return; // waits until someone is near
        BlockPos at = altar.above();
        AltarBlockEntity offerings = level.getBlockEntity(altar) instanceof AltarBlockEntity a ? a : null;
        if (death.cause() == Death.Cause.LIGHTNING && death.holder() != null && (offerings == null || offerings.keepsake().isEmpty())) {
            if (!(level.getEntity(death.holder()) instanceof Witch witch) || !witch.blockPosition().closerThan(altar, ALTAR_RANGE)) {
                store.get().setDeath(death.with(Death.State.WITCH)); // she got away; the totem is spent
                if (offerings != null) offerings.consume(false);
                return;
            }
            at = witch.blockPosition();
            witch.discard();
        }
        Optional<CompoundTag> soul = soul(death.villager());
        Villager villager = net.minecraft.world.entity.EntityTypes.VILLAGER.create(level, EntitySpawnReason.MOB_SUMMONED);
        if (soul.isEmpty() || villager == null) {
            store.get().setDeath(death.with(Death.State.GONE));
            return;
        }
        CompoundTag tag = soul.get();
        tag.remove("Brain"); // old memories of beds and work that may be someone else's now
        tag.putFloat("Health", 20f);
        tag.putShort("DeathTime", (short) 0);
        tag.putShort("Fire", (short) 0);
        tag.putShort("Air", (short) 300);
        // Whoever died falling would otherwise land again the moment they are back.
        tag.putDouble("fall_distance", 0);
        tag.remove("Motion");
        tag.remove("active_effects");
        villager.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), tag));
        villager.resetFallDistance();
        villager.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        if (level.getEntity(villager.getUUID()) != null) villager.setUUID(UUID.randomUUID());
        villager.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, villager.getYRot(), 0);
        villager.setHealth(villager.getMaxHealth());
        villager.clearFire();
        if (!level.addFreshEntity(villager)) return;
        if (offerings != null) offerings.consume(true);
        level.playSound(null, at, SoundEvents.TOTEM_USE, SoundSource.NEUTRAL, 1f, 1f);
        level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, villager.getX(), villager.getY() + 1, villager.getZ(), 60, 0.5, 0.8, 0.5, 0.4);
        store.get().setDeath(death.heldBy(null).with(Death.State.BACK));
        welcomeBack(level, villager, death);
        Log.event("WITCH DOCTOR brought back " + death.name());
    }

    /**
     * They are on the roll again, under their old name. A cured villager keeps their deed; one
     * brought back gets it again from the registrar if their bed is still free.
     */
    private void welcomeBack(ServerLevel level, Villager villager, Death death) {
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
        if (death.hasBed()) {
            deeds.grant(level, villager, new BlockPos(death.bedX(), death.bedY(), death.bedZ()),
                    death.state() == Death.State.ZOMBIE_VILLAGER);
        }
    }

    // ---- The registrar's map ----

    /** A registrar from journeyman on sells a map to the oldest death not found yet, if there is one. */
    private void offerMap(ServerLevel level, Villager registrar) {
        if (registrar.getVillagerData().level() < MAP_LEVEL) return;
        Registrar keeper = store.get().allRegistrars().stream()
                .filter(r -> r.villager().equals(registrar.getUUID())).findFirst().orElse(null);
        Death target = keeper == null ? null : store.get().allDeaths().stream()
                .filter(d -> d.noted() && d.open() && !d.mapped() && keeper.keeps(d.x(), d.z()))
                .min(Comparator.comparingLong(Death::day)).orElse(null);
        MerchantOffers offers = registrar.getOffers();
        int index = -1;
        for (int i = 0; i < offers.size(); i++) if (offers.get(i).getResult().has(ModItems.REMAINS_MAP)) index = i;
        if (index >= 0) {
            MerchantOffer old = offers.get(index);
            UUID before = old.getResult().get(ModItems.VILLAGER);
            if (target != null && target.villager().equals(before) && !old.isOutOfStock()) return;
            if (target == null && old.isOutOfStock() && before == null) return;
        }
        ItemStack result;
        if (target == null) {
            result = new ItemStack(Items.MAP);
            result.set(DataComponents.ITEM_NAME, Component.translatable("item.bens-villagers.remains_map.none"));
        } else {
            BlockPos pos = new BlockPos(target.x(), target.y(), target.z());
            result = MapItem.create(level, pos.getX(), pos.getZ(), (byte) 2, true, true);
            MapItem.renderBiomePreviewMap(level, result);
            MapItemSavedData.addTargetDecoration(result, pos, "+", MapDecorationTypes.RED_X);
            result.set(DataComponents.ITEM_NAME, Component.translatable("item.bens-villagers.remains_map", target.name()));
            result.set(ModItems.VILLAGER, target.villager());
        }
        result.set(ModItems.REMAINS_MAP, true);
        MerchantOffer offer = new MerchantOffer(new ItemCost(Items.EMERALD, MAP_PRICE), Optional.of(new ItemCost(Items.MAP)),
                result, 0, 1, 10, 0.05f);
        if (target == null) offer.setToOutOfStock();
        if (index >= 0) offers.set(index, offer);
        else offers.add(offer);
    }

    /** Called when any trade is made; a map sold is one death the registrar has pointed to. */
    void traded(MerchantOffer offer) {
        if (store.get() == null || !offer.getResult().has(ModItems.REMAINS_MAP)) return;
        Death death = store.get().death(offer.getResult().get(ModItems.VILLAGER));
        if (death != null) store.get().setDeath(death.markMapped());
    }

    // ---- What the book says ----

    /** The deaths of a village's people: those whose bed was there, or who died there. */
    List<List<Component>> pages(Settlement village) {
        List<List<Component>> blocks = new ArrayList<>();
        List<Death> noted = store.get().allDeaths().stream().filter(Death::noted)
                .filter(d -> d.hasBed() ? village.includes(d.bedX(), d.bedZ()) : village.includes(d.x(), d.z()))
                .sorted(Comparator.comparingLong(Death::day).reversed()).toList();
        if (noted.isEmpty()) return blocks;
        List<Component> title = new ArrayList<>();
        title.add(Component.translatable("death.bens-villagers.title").withStyle(ChatFormatting.BOLD));
        blocks.add(title);
        for (Death death : noted) {
            List<Component> block = new ArrayList<>();
            block.add(Component.literal(death.name()).withStyle(ChatFormatting.UNDERLINE));
            block.add(death.killerName() != null
                    ? Component.translatable("death.bens-villagers.cause.player", death.killerName())
                    : Component.translatable("death.bens-villagers.cause." + death.cause().name().toLowerCase()));
            block.add(Component.translatable("death.bens-villagers.day", death.day()));
            block.add(Component.translatable("death.bens-villagers.state." + death.state().name().toLowerCase(),
                    death.x(), death.y(), death.z()).withStyle(death.open() ? ChatFormatting.DARK_RED : ChatFormatting.GRAY));
            blocks.add(block);
        }
        return blocks;
    }
}
