package bensvillagers.mixin;

import bensvillagers.VillagerHooks;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.item.trading.MerchantOffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tells the mod when a trade is made, so a registrar's map is only sold once. */
@Mixin(AbstractVillager.class)
public class AbstractVillagerMixin {
    @Inject(method = "notifyTrade", at = @At("HEAD"))
    private void bensvillagers$traded(MerchantOffer offer, CallbackInfo info) {
        VillagerHooks.traded(offer);
    }
}
