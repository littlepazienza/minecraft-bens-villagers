package bensvillagers.mixin;

import net.minecraft.core.Holder;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessorList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** How a house weathers, so the office weathers alike. */
@Mixin(value = SinglePoolElement.class, remap = false)
public interface SinglePoolElementAccess {
    @Accessor(value = "processors", remap = false)
    Holder<StructureProcessorList> bensvillagers$processors();
}
