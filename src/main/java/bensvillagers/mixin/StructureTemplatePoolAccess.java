package bensvillagers.mixin;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.world.level.levelgen.structure.pools.StructurePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The weighted list a pool draws its pieces from: each piece as many times as it weighs. */
@Mixin(value = StructureTemplatePool.class, remap = false)
public interface StructureTemplatePoolAccess {
    @Accessor(value = "templates", remap = false)
    ObjectArrayList<StructurePoolElement> bensvillagers$templates();
}
