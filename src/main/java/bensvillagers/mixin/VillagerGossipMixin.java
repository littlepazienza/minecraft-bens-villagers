package bensvillagers.mixin;

import bensvillagers.VillagerHooks;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.villager.Villager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** News of a death goes round when villagers gossip, as often as the game's own gossip does. */
@Mixin(value = Villager.class, remap = false)
abstract class VillagerGossipMixin {
    @Inject(method = "gossip", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/ai/gossip/GossipContainer;transferFrom(Lnet/minecraft/world/entity/ai/gossip/GossipContainer;Lnet/minecraft/util/RandomSource;I)I"), remap = false)
    private void bensvillagers$shareNews(ServerLevel level, Villager other, long time, CallbackInfo info) {
        VillagerHooks.chatted((Villager) (Object) this, other);
    }
}
