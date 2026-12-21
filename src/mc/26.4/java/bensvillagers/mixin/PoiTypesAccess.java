package bensvillagers.mixin;

import java.util.Set;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Lets a new point of interest be found at its block, as the game's own are. */
@Mixin(PoiTypes.class)
public interface PoiTypesAccess {
    @Invoker("registerBlockStates")
    static void bensvillagers$registerBlockStates(Holder<PoiType> type, Set<BlockState> states) {
        throw new AssertionError();
    }
}
