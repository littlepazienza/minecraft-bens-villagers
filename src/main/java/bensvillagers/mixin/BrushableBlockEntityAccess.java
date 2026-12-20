package bensvillagers.mixin;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BrushableBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Lets remains hold a villager's keepsake, as suspicious sand holds its find. */
@Mixin(BrushableBlockEntity.class)
public interface BrushableBlockEntityAccess {
    @Accessor("item")
    void bensvillagers$setItem(ItemStack item);
}
