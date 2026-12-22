package bensvillagers.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import bensvillagers.VillagerHooks;
import net.minecraft.world.entity.ai.behavior.ShowTradesToPlayer;
import net.minecraft.world.entity.npc.villager.Villager;

/** With a player near, a villager puts away the goods he shows them, but not what he holds for his work. */
@Mixin(ShowTradesToPlayer.class)
abstract class ShowTradesToPlayerMixin {
    @Inject(method = "clearHeldItem", at = @At("HEAD"), cancellable = true)
    private static void bensvillagers$keepWorkInHand(Villager villager, CallbackInfo info) {
        if (VillagerHooks.holdsWork(villager)) info.cancel();
    }
}
