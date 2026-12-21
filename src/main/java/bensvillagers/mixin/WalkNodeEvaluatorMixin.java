package bensvillagers.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.pathfinder.NodeEvaluator;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.PathfindingContext;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;

/**
 * The game counts any trapdoor as a way through. One on its own is: a villager steps over it or
 * squeezes past. But trapdoors stacked into a wall, open or closed, are a wall, and a villager who
 * takes them for a way through walks into the wall and stays there. For villagers, a trapdoor
 * with another right above or below it is a wall.
 */
@Mixin(WalkNodeEvaluator.class)
public abstract class WalkNodeEvaluatorMixin extends NodeEvaluator {
    @Inject(method = "getPathType(Lnet/minecraft/world/level/pathfinder/PathfindingContext;III)Lnet/minecraft/world/level/pathfinder/PathType;",
            at = @At("RETURN"), cancellable = true)
    private void bensvillagers$stackedTrapdoorsAreAWall(PathfindingContext context, int x, int y, int z,
            CallbackInfoReturnable<PathType> result) {
        if (!(mob instanceof net.minecraft.world.entity.npc.villager.Villager)
                || !(context.getBlockState(new BlockPos(x, y, z)).getBlock() instanceof TrapDoorBlock)) return;
        if (context.getBlockState(new BlockPos(x, y + 1, z)).getBlock() instanceof TrapDoorBlock
                || context.getBlockState(new BlockPos(x, y - 1, z)).getBlock() instanceof TrapDoorBlock) {
            result.setReturnValue(PathType.BLOCKED);
        }
    }
}
