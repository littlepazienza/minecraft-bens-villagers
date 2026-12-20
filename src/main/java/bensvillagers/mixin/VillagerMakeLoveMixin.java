package bensvillagers.mixin;

import java.util.Optional;

import bensvillagers.VillagerHooks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.behavior.VillagerMakeLove;
import net.minecraft.world.entity.npc.villager.Villager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Births count beds in the whole village rather than only those nearby. */
@Mixin(value = VillagerMakeLove.class, remap = false)
abstract class VillagerMakeLoveMixin {
    @Inject(method = "takeVacantBed", at = @At("HEAD"), cancellable = true, remap = false)
    private void bensvillagers$countBeds(ServerLevel level, Villager parent, CallbackInfoReturnable<Optional<BlockPos>> result) {
        if (!VillagerHooks.mayBeBorn(level, parent)) result.setReturnValue(Optional.empty());
    }

    @Inject(method = "takeVacantBed", at = @At("TAIL"), cancellable = true, remap = false)
    private void bensvillagers$farBed(ServerLevel level, Villager parent, CallbackInfoReturnable<Optional<BlockPos>> result) {
        if (result.getReturnValue().isEmpty()) result.setReturnValue(VillagerHooks.farBed(level, parent));
    }
}
