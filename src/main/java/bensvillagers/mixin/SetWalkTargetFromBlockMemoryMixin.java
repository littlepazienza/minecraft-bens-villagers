package bensvillagers.mixin;

import java.util.Set;

import bensvillagers.VillagerHooks;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.behavior.OneShot;
import net.minecraft.world.entity.ai.behavior.SetWalkTargetFromBlockMemory;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.villager.Villager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The walk home also makes villagers give up a place that is too far away. A registrar on
 * their round keeps it, and a long walk is planned all the way. */
@Mixin(value = SetWalkTargetFromBlockMemory.class, remap = false)
abstract class SetWalkTargetFromBlockMemoryMixin {
    @Inject(method = "create", at = @At("RETURN"), cancellable = true, remap = false)
    private static void bensvillagers$notWhileUnderWay(MemoryModuleType<GlobalPos> memory, float speed, int closeEnough,
            int tooFar, int patience, CallbackInfoReturnable<OneShot<Villager>> result) {
        OneShot<Villager> walk = result.getReturnValue();
        result.setReturnValue(new OneShot<>() {
            @Override
            public boolean trigger(ServerLevel level, Villager villager, long time) {
                return !VillagerHooks.isUnderWay(villager)
                        && !VillagerHooks.walks(level, villager, memory, speed, tooFar) && walk.trigger(level, villager, time);
            }

            @Override
            public Set<MemoryModuleType<?>> getRequiredMemories() {
                return walk.getRequiredMemories();
            }
        });
    }
}
