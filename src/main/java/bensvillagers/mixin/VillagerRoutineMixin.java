package bensvillagers.mixin;

import bensvillagers.VillagerHooks;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.npc.villager.Villager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The witch doctor keeps his own hours. */
@Mixin(value = Villager.class, remap = false)
abstract class VillagerRoutineMixin {
    @Inject(method = "registerBrainGoals", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/ai/Brain;updateActivityFromSchedule(Lnet/minecraft/world/attribute/EnvironmentAttributeSystem;JLnet/minecraft/world/phys/Vec3;)V"), remap = false)
    private void bensvillagers$ownHours(Brain<Villager> brain, CallbackInfo info) {
        VillagerHooks.setRoutine((Villager) (Object) this, brain);
    }
}
