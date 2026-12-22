package bensvillagers.mixin.client;

import bensvillagers.CaseRain;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Shows rain, its sound and its grey sky around an inspector on a case. */
@Mixin(Level.class)
abstract class LevelRainMixin {
    @Shadow protected float rainLevel;
    @Shadow public abstract boolean isClientSide();
    @Shadow public abstract boolean canHaveWeather();

    @Inject(method = "getRainLevel", at = @At("RETURN"), cancellable = true)
    private void bensvillagers$caseRain(float partialTick, CallbackInfoReturnable<Float> info) {
        if (isClientSide() && canHaveWeather()) info.setReturnValue(CaseRain.over(info.getReturnValue(), partialTick));
    }

    /** Whether anything gets wet goes by the real weather. */
    @Inject(method = "isRaining", at = @At("HEAD"), cancellable = true)
    private void bensvillagers$realRain(CallbackInfoReturnable<Boolean> info) {
        if (isClientSide()) info.setReturnValue(canHaveWeather() && rainLevel > 0.2f);
    }
}
