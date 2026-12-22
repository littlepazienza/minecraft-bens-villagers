package bensvillagers;

import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.Items;

/**
 * It rains around an inspector on a case. Only this player's game shows it: the village stays dry,
 * crops and fires don't notice, and zombies still burn. He holds his spyglass while on a case and
 * at no other time, which every game nearby can see, so nothing needs to be sent.
 */
public final class CaseRain {
    /** Full rain this near him, none any more this far away. */
    private static final double NEAR = 24, FAR = 64;
    /** How much it comes on or lets up each tick. */
    private static final float STEP = 0.015f;

    private static float before, now;

    private CaseRain() {}

    static void tick(Minecraft client) {
        if (client.level == null || client.player == null) {
            before = now = 0;
            return;
        }
        if (client.isPaused()) return;
        double nearest = FAR * FAR;
        for (Entity entity : client.level.entitiesForRendering()) {
            if (entity instanceof Villager villager && villager.getMainHandItem().is(Items.SPYGLASS)
                    && villager.getVillagerData().profession().is(ModVillagers.INSPECTOR)) {
                nearest = Math.min(nearest, villager.distanceToSqr(client.player));
            }
        }
        before = now;
        now = Mth.approach(now, strength(Math.sqrt(nearest)), STEP);
    }

    /** How hard it rains this far from him, 0 to 1. */
    static float strength(double distance) {
        return (float) Math.min(1, Math.max(0, (FAR - distance) / (FAR - NEAR)));
    }

    /** How hard it rains here, given how hard it rains everywhere. */
    public static float over(float everywhere, float partialTick) {
        return Math.max(everywhere, before + (now - before) * partialTick);
    }
}
