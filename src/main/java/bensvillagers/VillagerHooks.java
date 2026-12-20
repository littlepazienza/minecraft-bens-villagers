package bensvillagers;

import java.util.Optional;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.npc.villager.Villager;

/** What the mixins ask the mod. In a village without a registrar each answer is the game's own. */
public final class VillagerHooks {
    private static Deeds deeds;

    private VillagerHooks() {}

    static void init(Deeds rules) {
        deeds = rules;
    }

    /** A child is only born when a bed is left over in the whole village. */
    public static void traded(net.minecraft.world.item.trading.MerchantOffer offer) {
        if (deeds != null) deeds.deaths.traded(offer);
    }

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

    /** Whether someone is away from home on business, and so shouldn't give it up. */
    public static boolean isUnderWay(LivingEntity entity) {
        return deeds != null && entity instanceof Villager villager && deeds.rounds.isUnderWay(villager);
    }
}
