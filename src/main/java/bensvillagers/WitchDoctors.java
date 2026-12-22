package bensvillagers;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import bensvillagers.mixin.VillagerAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.Containers;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.behavior.BlockPosTracker;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.monster.Witch;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.schedule.Activity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BrushableBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.phys.Vec3;

/**
 * The witch doctors, who are up at night. When everything for a ritual is on the altar its candle
 * burns; after dark the witch doctor comes to it, stays until dawn, and the villager is back. If he
 * is killed or led away, or whoever he is bringing back is gone, it stops and nothing is used up.
 */
final class WitchDoctors {
    /** How far a witch or remains may be from the altar. */
    private static final int NEAR = 6;
    /** How close he stands to it, and how far he may be driven off before the ritual stops. */
    private static final double REACH = 2, LED_AWAY = 16;
    /** From sunset, so that he has begun before players can sleep. */
    private static final int DUSK = 12000, DAY = 24000;
    /** Seconds something must be missing before the ritual stops, in case it is only slow to load. */
    private static final int GRACE = 10;
    private static final float SPEED = 0.5f;

    private enum Rite { KEEPSAKE, REMAINS, WITCH }

    private final Supplier<VillageStore> store;
    private final Deeds deeds;
    private final Map<UUID, Integer> missing = new HashMap<>();
    private Set<UUID> doctors = Set.of();

    WitchDoctors(Supplier<VillageStore> store, Deeds deeds) {
        this.store = store;
        this.deeds = deeds;
    }

    void reset() {
        missing.clear();
        doctors = Set.of();
    }

    void tick(ServerLevel level, boolean second) {
        if (store.get() == null) return;
        if (second) {
            Set<UUID> now = new HashSet<>();
            for (Villager villager : Deeds.villagers(level)) {
                if (!villager.getVillagerData().profession().is(ModVillagers.WITCH_DOCTOR) || villager.isBaby()) continue;
                now.add(villager.getUUID());
                ownTrades(level, villager);
            }
            doctors = now;
            for (Death death : store.get().allDeaths()) if (death.state() == Death.State.RITUAL) watch(level, death);
        }
        for (UUID id : doctors) {
            Villager villager = Deeds.find(level, id);
            if (villager != null) attend(level, villager, second);
        }
    }

    // ---- What lies on the altar ----

    /**
     * Lays something on an altar. A keepsake is refused if its villager can't be brought back, and
     * whoever killed someone can't bring them back.
     */
    boolean offer(ServerLevel level, BlockPos pos, AltarBlockEntity altar, Player player, ItemStack stack) {
        if (store.get() == null || ritualAt(pos) != null) return false;
        boolean refused = false;
        if (stack.is(ModItems.KEEPSAKE)) {
            Death death = store.get().death(stack.get(ModItems.VILLAGER));
            refused = death == null || death.state() == Death.State.BACK || death.state() == Death.State.RITUAL
                    || player.getUUID().equals(death.killer());
        } else if (stack.is(Items.TOTEM_OF_UNDYING) && altar.keepsake().isEmpty()) {
            Death near = remainsNear(level, pos);
            refused = near != null && player.getUUID().equals(near.killer());
        }
        if (refused) {
            level.playSound(null, pos, SoundEvents.VILLAGER_NO, SoundSource.NEUTRAL, 1f, 1f);
            return false;
        }
        if (!altar.put(stack)) return false;
        level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 1f, 1f);
        return true;
    }

    /** Takes back what was laid down last, unless the ritual has begun. */
    void takeBack(ServerLevel level, BlockPos pos, AltarBlockEntity altar, Player player) {
        if (store.get() == null || ritualAt(pos) != null) return;
        ItemStack taken = altar.takeLast();
        if (!player.addItem(taken)) Containers.dropItemStack(level, player.getX(), player.getY(), player.getZ(), taken);
        level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 1f, 0.7f);
    }

    /** The candle burns while everything is there. */
    void altarTick(ServerLevel level, BlockPos pos, AltarBlockEntity altar) {
        if (store.get() != null) altar.light(ritualAt(pos) != null || ready(level, pos, altar) != null);
    }

    /** The altar was broken mid-ritual: the keepsake falls where it stood, a witch stays a witch. */
    void altarRemoved(ServerLevel level, BlockPos pos, AltarBlockEntity altar) {
        if (store.get() == null) return;
        Death death = ritualAt(pos);
        if (death == null) return;
        if (riteOf(death, altar) == Rite.KEEPSAKE) store.get().setDeath(death.with(Death.State.LOOSE, pos.getX(), pos.getY(), pos.getZ()));
        else stop(level, death, altar);
    }

    /** Whom the ritual would bring back, if everything for one is there. */
    private Death ready(ServerLevel level, BlockPos pos, AltarBlockEntity altar) {
        if (!altar.keepsake().isEmpty()) {
            Death owner = store.get().death(altar.keepsake().get(ModItems.VILLAGER));
            boolean tainted = Boolean.TRUE.equals(altar.keepsake().get(ModItems.TAINTED));
            return owner == null || owner.state() == Death.State.BACK || owner.state() == Death.State.RITUAL
                    || altar.totem().isEmpty() || tainted && altar.apple().isEmpty() ? null : owner;
        }
        if (!altar.breath().isEmpty()) {
            for (Death death : store.get().allDeaths()) {
                if (death.state() == Death.State.WITCH && witchOf(level, death, pos) != null) return death;
            }
        }
        if (altar.totem().isEmpty()) return null;
        Death near = remainsNear(level, pos);
        return near == null || near.tainted() && altar.apple().isEmpty() ? null : near;
    }

    /** Whose remains lie nearest to an altar, still in the ground. */
    private Death remainsNear(ServerLevel level, BlockPos altar) {
        Death nearest = null;
        double best = Double.MAX_VALUE;
        for (Death death : store.get().allDeaths()) {
            BlockPos at = new BlockPos(death.x(), death.y(), death.z());
            if (death.state() != Death.State.REMAINS || !isNear(altar, at) || at.distSqr(altar) >= best
                    || !holds(level.getBlockEntity(at), death)) continue;
            nearest = death;
            best = at.distSqr(altar);
        }
        return nearest;
    }

    private static boolean isNear(BlockPos altar, BlockPos at) {
        return Math.abs(at.getX() - altar.getX()) <= NEAR && Math.abs(at.getY() - altar.getY()) <= NEAR
                && Math.abs(at.getZ() - altar.getZ()) <= NEAR;
    }

    /** Whether these are someone's remains, not brushed out yet. */
    static boolean holds(BlockEntity block, Death death) {
        return block instanceof BrushableBlockEntity remains && death.villager().equals(remains.getItem().get(ModItems.VILLAGER));
    }

    /** During the ritual the record says where the altar is, so the remains are looked for. */
    private static BlockPos findRemains(ServerLevel level, BlockPos altar, Death death) {
        for (BlockPos at : BlockPos.betweenClosed(altar.offset(-NEAR, -NEAR, -NEAR), altar.offset(NEAR, NEAR, NEAR))) {
            if (isRemains(level.getBlockState(at)) && holds(level.getBlockEntity(at), death)) return at.immutable();
        }
        return null;
    }

    private static boolean isRemains(BlockState state) {
        return state.is(ModBlocks.DISTURBED_EARTH) || state.is(Blocks.SUSPICIOUS_SAND) || state.is(Blocks.SUSPICIOUS_GRAVEL);
    }

    private static Witch witchOf(ServerLevel level, Death death, BlockPos altar) {
        return death.holder() != null && level.getEntity(death.holder()) instanceof Witch witch && witch.isAlive()
                && isNear(altar, witch.blockPosition()) ? witch : null;
    }

    /** Whether someone's keepsake is on the altar where they are being brought back. */
    boolean isOnAltar(ServerLevel level, Death death) {
        return death.state() == Death.State.RITUAL && riteOf(death, altarAt(level, altarOf(death))) == Rite.KEEPSAKE;
    }

    private static Rite riteOf(Death death, AltarBlockEntity altar) {
        if (altar != null && death.villager().equals(altar.keepsake().get(ModItems.VILLAGER))) return Rite.KEEPSAKE;
        return death.holder() != null ? Rite.WITCH : Rite.REMAINS;
    }

    private static BlockPos altarOf(Death ritual) {
        return new BlockPos(ritual.x(), ritual.y(), ritual.z());
    }

    private static AltarBlockEntity altarAt(ServerLevel level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof AltarBlockEntity altar ? altar : null;
    }

    private Death ritualAt(BlockPos pos) {
        for (Death death : store.get().allDeaths()) {
            if (death.state() == Death.State.RITUAL && altarOf(death).equals(pos)) return death;
        }
        return null;
    }

    // ---- The ritual ----

    private static BlockPos workplace(ServerLevel level, Villager doctor) {
        return doctor.getBrain().getMemory(MemoryModuleType.JOB_SITE)
                .filter(site -> site.dimension() == level.dimension()).map(GlobalPos::pos).orElse(null);
    }

    /** After dark he goes to an altar that is ready and begins, and from then on he stays. */
    private void attend(ServerLevel level, Villager doctor, boolean second) {
        Brain<Villager> brain = doctor.getBrain();
        if (doctor.isSleeping() || doctor.isTrading() || brain.isActive(Activity.PANIC) || brain.isActive(Activity.HIDE)
                || brain.isActive(Activity.RAID) || brain.isActive(Activity.PRE_RAID)) return;
        BlockPos pos = workplace(level, doctor);
        if (pos == null || !level.isLoaded(pos)) return;
        Death going = ritualAt(pos);
        // The candle says it is ready; what is there is only looked at again as he begins.
        if (going == null && (level.getOverworldClockTime() % DAY < DUSK || !level.getBlockState(pos).is(ModBlocks.ALTAR)
                || !level.getBlockState(pos).getValue(AltarBlock.LIT))) return;
        if (deeds.walks.send(level, doctor, pos, REACH, SPEED) != Walks.Going.THERE) return;
        brain.eraseMemory(MemoryModuleType.WALK_TARGET);
        brain.setMemory(MemoryModuleType.LOOK_TARGET, new BlockPosTracker(pos));
        if (going == null && second) begin(level, doctor, pos);
    }

    private void begin(ServerLevel level, Villager doctor, BlockPos pos) {
        AltarBlockEntity altar = altarAt(level, pos);
        Death death = altar == null ? null : ready(level, pos, altar);
        if (death == null) return;
        if (death.state() != Death.State.WITCH) death = death.heldBy(null);
        store.get().setDeath(death.ritualOn(Rounds.day(level), pos.getX(), pos.getY(), pos.getZ()));
        level.playSound(null, pos, SoundEvents.WITCH_CELEBRATE, SoundSource.NEUTRAL, 1f, 0.8f);
        level.sendParticles(ParticleTypes.WITCH, pos.getX() + 0.5, pos.getY() + 1.2, pos.getZ() + 0.5, 30, 0.4, 0.5, 0.4, 0);
        Log.event("WITCH DOCTOR " + deeds.nameOf(doctor) + " begins bringing back " + death.name());
    }

    /** Once a second: whether the ritual can go on, and at dawn its end. */
    private void watch(ServerLevel level, Death death) {
        BlockPos pos = altarOf(death);
        if (!level.isPositionEntityTicking(pos)) return; // waits until someone is near
        AltarBlockEntity altar = altarAt(level, pos);
        Villager doctor = doctorAt(level, pos);
        boolean there = altar != null && doctor != null && switch (riteOf(death, altar)) {
            case KEEPSAKE -> true; // nobody can take it off meanwhile
            case REMAINS -> findRemains(level, pos, death) != null;
            case WITCH -> witchOf(level, death, pos) != null;
        };
        if (!there) {
            if (missing.merge(death.villager(), 1, Integer::sum) < GRACE) return;
            stop(level, death, altar);
            return;
        }
        missing.remove(death.villager());
        if (death.ritual() < Rounds.day(level)) finish(level, death, altar);
        else show(level, doctor, pos);
    }

    private static Villager doctorAt(ServerLevel level, BlockPos altar) {
        return level.getEntitiesOfClass(Villager.class, new net.minecraft.world.phys.AABB(altar).inflate(LED_AWAY),
                v -> v.isAlive() && v.getVillagerData().profession().is(ModVillagers.WITCH_DOCTOR) && altar.equals(workplace(level, v)))
                .stream().findFirst().orElse(null);
    }

    /** Soul flames around the altar, and something passing between him and it. */
    private static void show(ServerLevel level, Villager doctor, BlockPos altar) {
        double turn = level.getRandom().nextDouble() * Math.PI * 2;
        for (int i = 0; i < 4; i++, turn += Math.PI / 2) {
            level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, altar.getX() + 0.5 + Math.cos(turn), altar.getY() + 0.3,
                    altar.getZ() + 0.5 + Math.sin(turn), 1, 0, 0.1, 0, 0.005);
        }
        Vec3 from = doctor.getEyePosition().subtract(0, 0.4, 0), way = Vec3.atCenterOf(altar).add(0, 0.7, 0).subtract(from);
        for (int i = 1; i <= 4; i++) {
            Vec3 at = from.add(way.scale(i / 5.0));
            level.sendParticles(ParticleTypes.WITCH, at.x, at.y, at.z, 1, 0.05, 0.05, 0.05, 0);
        }
    }

    /** Everything is as it was before he began. */
    private void stop(ServerLevel level, Death death, AltarBlockEntity altar) {
        missing.remove(death.villager());
        BlockPos pos = altarOf(death);
        switch (riteOf(death, altar)) {
            case KEEPSAKE -> store.get().setDeath(death.with(Death.State.RECOVERED));
            case WITCH -> store.get().setDeath(death.with(Death.State.WITCH));
            case REMAINS -> {
                BlockPos remains = findRemains(level, pos, death);
                store.get().setDeath(remains == null ? death.with(Death.State.LOOSE)
                        : death.with(Death.State.REMAINS, remains.getX(), remains.getY(), remains.getZ()));
            }
        }
        Log.event("WITCH DOCTOR stops bringing back " + death.name());
    }

    private void finish(ServerLevel level, Death death, AltarBlockEntity altar) {
        BlockPos pos = altarOf(death), at = pos.above();
        Rite rite = riteOf(death, altar);
        Optional<CompoundTag> soul = deeds.deaths.soul(death.villager());
        Villager villager = net.minecraft.world.entity.EntityTypes.VILLAGER.create(level, EntitySpawnReason.MOB_SUMMONED);
        if (soul.isEmpty() || villager == null) {
            store.get().setDeath(death.with(Death.State.GONE));
            return;
        }
        Witch witch = rite == Rite.WITCH ? witchOf(level, death, pos) : null;
        if (witch != null) at = witch.blockPosition();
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
        villager.setDeltaMovement(Vec3.ZERO);
        if (level.getEntity(villager.getUUID()) != null) villager.setUUID(UUID.randomUUID());
        villager.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, villager.getYRot(), 0);
        villager.setHealth(villager.getMaxHealth());
        villager.clearFire();
        if (!level.addFreshEntity(villager)) return;
        if (witch != null) witch.discard();
        if (rite == Rite.REMAINS) layToRest(level, findRemains(level, pos, death));
        altar.consume(rite == Rite.WITCH);
        level.playSound(null, at, SoundEvents.TOTEM_USE, SoundSource.NEUTRAL, 1f, 1f);
        level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, villager.getX(), villager.getY() + 1, villager.getZ(), 60, 0.5, 0.8, 0.5, 0.4);
        store.get().setDeath(death.heldBy(null).with(Death.State.BACK));
        deeds.deaths.welcomeBack(level, villager, death);
        Log.event("WITCH DOCTOR brought back " + death.name());
    }

    /** The ground where they lay is ordinary ground again. */
    private static void layToRest(ServerLevel level, BlockPos remains) {
        if (remains == null) return;
        BlockState state = level.getBlockState(remains);
        Block ground = state.is(Blocks.SUSPICIOUS_SAND) ? Blocks.SAND : state.is(Blocks.SUSPICIOUS_GRAVEL) ? Blocks.GRAVEL : Blocks.DIRT;
        level.setBlock(remains, ground.defaultBlockState(), Block.UPDATE_ALL);
    }

    // ---- What he sells ----

    /** Those from before he had a list of his own sold what clerics do: they get his, up to their level. */
    private static void ownTrades(ServerLevel level, Villager doctor) {
        if (doctor.isTrading() || doctor.getOffers().stream().anyMatch(offer -> offer.getResult().is(Items.NETHER_WART))) return;
        var data = doctor.getVillagerData();
        doctor.setOffers(new MerchantOffers());
        for (int i = 1; i <= data.level(); i++) {
            doctor.setVillagerData(data.withLevel(i));
            ((VillagerAccess) doctor).bensvillagers$updateTrades(level);
        }
    }
}
