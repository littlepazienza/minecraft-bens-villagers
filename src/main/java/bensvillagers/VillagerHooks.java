package bensvillagers;

import java.util.Optional;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.npc.villager.Villager;

/** What the mixins ask the mod. In a village without a registrar each answer is the game's own. */
public final class VillagerHooks {
    static Deeds deeds;

    private VillagerHooks() {}

    static void init(Deeds rules) {
        deeds = rules;
    }

    static boolean offerOnAltar(ServerLevel level, BlockPos pos, AltarBlockEntity altar,
            net.minecraft.world.entity.player.Player player, net.minecraft.world.item.ItemStack stack) {
        return deeds != null && deeds.doctors.offer(level, pos, altar, player, stack);
    }

    static void takeFromAltar(ServerLevel level, BlockPos pos, AltarBlockEntity altar, net.minecraft.world.entity.player.Player player) {
        if (deeds != null) deeds.doctors.takeBack(level, pos, altar, player);
    }

    static void altarTick(ServerLevel level, BlockPos pos, AltarBlockEntity altar) {
        if (deeds != null) deeds.doctors.altarTick(level, pos, altar);
    }

    static void altarRemoved(ServerLevel level, BlockPos pos, AltarBlockEntity altar) {
        if (deeds != null) deeds.doctors.altarRemoved(level, pos, altar);
    }

    /** A child is only born when a bed is left over in the whole village. */
    public static boolean mayBeBorn(ServerLevel level, Villager parent) {
        if (deeds == null) return true;
        Settlement village = deeds.census.at(level, parent.getX(), parent.getZ());
        if (village == null) return true;
        deeds.census.update(level, Deeds.villagers(level), deeds);
        return deeds.census.spareBeds(level, village) > 0;
    }

    /** When the only free bed is out of the parents' reach. The registrar leads the child there. */
    public static Optional<BlockPos> farBed(ServerLevel level, Villager parent) {
        return deeds == null ? Optional.empty() : deeds.census.claimFarBed(level, parent);
    }

    /** On the way home, to work or to the bell: whether a planned walk takes them there. */
    public static boolean walks(ServerLevel level, Villager villager,
            net.minecraft.world.entity.ai.memory.MemoryModuleType<net.minecraft.core.GlobalPos> memory, float speed, int tooFar) {
        return deeds != null && deeds.walks.go(level, villager, memory, speed, tooFar);
    }

    /** Witch doctors sleep by day; everyone else keeps the hours the game gave them. */
    public static void setRoutine(Villager villager, net.minecraft.world.entity.ai.Brain<Villager> brain) {
        if (!villager.isBaby() && villager.getVillagerData().profession().is(ModVillagers.WITCH_DOCTOR)) brain.setSchedule(ModVillagers.WITCH_DOCTOR_HOURS);
    }

    /** Two villagers chat, as the game has them do now and then. */
    public static void chatted(Villager one, Villager other) {
        if (deeds != null) deeds.deaths.chatted(one, other);
    }

    public static boolean mayPickUp(net.minecraft.world.item.ItemStack stack, net.minecraft.world.entity.player.Player player) {
        return Deaths.mayPickUp(stack, player);
    }

    /** The registrar's deed, and the inspector's spyglass or the gold he was given. */
    public static boolean holdsWork(Villager villager) {
        net.minecraft.world.item.ItemStack held = villager.getMainHandItem();
        return held.is(ModItems.DEED) || villager.getVillagerData().profession().is(ModVillagers.INSPECTOR)
                && (held.is(net.minecraft.world.item.Items.SPYGLASS) || held.is(net.minecraft.world.item.Items.GOLD_INGOT));
    }

    /** Whether someone is away from home on business, and so shouldn't give it up. */
    public static boolean isUnderWay(LivingEntity entity) {
        return deeds != null && entity instanceof Villager villager 
                && (deeds.rounds.isUnderWay(villager) || deeds.inspectors.isUnderWay(villager));
    }
}
