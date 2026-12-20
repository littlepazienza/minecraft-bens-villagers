package bensvillagers.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import bensvillagers.VillagerHooks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.NodeEvaluator;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.PathfindingContext;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;

/**
 * The game counts any trapdoor as a way through, even one standing open like a wall panel, so
 * a registrar on her rounds walks into it and stays there. For her, an open trapdoor is a wall.
 */
@Mixin(WalkNodeEvaluator.class)
public abstract class WalkNodeEvaluatorMixin extends NodeEvaluator {
    @Inject(method = "getPathType(Lnet/minecraft/world/level/pathfinder/PathfindingContext;III)Lnet/minecraft/world/level/pathfinder/PathType;",
            at = @At("RETURN"), cancellable = true)
    private void bensvillagers$openTrapdoorIsAWall(PathfindingContext context, int x, int y, int z,
            CallbackInfoReturnable<PathType> result) {
        if (result.getReturnValue() != PathType.TRAPDOOR || !VillagerHooks.isRegistrar(mob)) return;
        BlockState state = context.getBlockState(new BlockPos(x, y, z));
        if (state.getBlock() instanceof TrapDoorBlock && state.getValue(TrapDoorBlock.OPEN)) result.setReturnValue(PathType.BLOCKED);
    }
}
