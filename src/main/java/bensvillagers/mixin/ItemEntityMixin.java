package bensvillagers.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import bensvillagers.VillagerHooks;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;

/** A keepsake is all there is to bring someone back with, so walking over it never destroys it. */
@Mixin(ItemEntity.class)
abstract class ItemEntityMixin {
    @Inject(method = "playerTouch", at = @At("HEAD"), cancellable = true)
    private void bensvillagers$keepsakesAreNeverLost(Player player, CallbackInfo info) {
        if (!VillagerHooks.mayPickUp(((ItemEntity) (Object) this).getItem(), player)) info.cancel();
    }
}
