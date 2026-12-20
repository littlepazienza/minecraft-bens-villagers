package bensvillagers.mixin;

import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.pools.StructurePoolElement;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Lets a planned house be swapped for another of the same size before it is built. */
@Mixin(value = PoolElementStructurePiece.class, remap = false)
public interface PoolElementStructurePieceAccess {
    @Mutable
    @Accessor(value = "element", remap = false)
    void bensvillagers$setElement(StructurePoolElement element);
}
