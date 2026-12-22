package bensvillagers.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;

import bensvillagers.HeldReport;
import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.world.item.ItemStack;

/** A report is held up with both hands like a map, or in one with something in the other. */
@Mixin(FirstPersonHandsAndItemsRenderer.class)
abstract class HeldReportMixin {
    @WrapOperation(method = "submitArmWithItem", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;has(Lnet/minecraft/core/component/DataComponentType;)Z"))
    private boolean bensvillagers$heldLikeAMap(ItemStack stack, DataComponentType<?> map, Operation<Boolean> original) {
        return original.call(stack, map) || HeldReport.isReport(stack);
    }

    @Inject(method = "renderMap", at = @At("HEAD"), cancellable = true)
    private void bensvillagers$report(PoseStack pose, SubmitNodeCollector collector, int light, ItemStack stack, boolean mainHand,
            FirstPersonHandsAndItemsRenderState state, CallbackInfo info) {
        ItemStack held = mainHand ? state.mainHandItem : state.offHandItem;
        if (!HeldReport.isReport(held)) return;
        HeldReport.submit(pose, collector, light, held);
        info.cancel();
    }
}
