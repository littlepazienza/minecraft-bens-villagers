package bensvillagers;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.phys.Vec3;

/** Shows the keepsake that lies on an altar, as each is different. The rest is part of the block's model. */
final class AltarRenderer implements BlockEntityRenderer<AltarBlockEntity, AltarRenderer.State> {
    static final class State extends BlockEntityRenderState {
        final ItemStackRenderState keepsake = new ItemStackRenderState();
    }

    private final ItemModelResolver items;

    AltarRenderer(BlockEntityRendererProvider.Context context) {
        items = context.itemModelResolver();
    }

    @Override
    public State createRenderState() {
        return new State();
    }

    @Override
    public void extractRenderState(AltarBlockEntity altar, State state, float partialTick, Vec3 camera,
            ModelFeatureRenderer.CrumblingOverlay breaking) {
        BlockEntityRenderer.super.extractRenderState(altar, state, partialTick, camera, breaking);
        items.updateForTopItem(state.keepsake, altar.keepsake(), ItemDisplayContext.FIXED, altar.getLevel(), null, 0);
        // It lies on top, where the altar itself lets no light in.
        if (altar.getLevel() != null) state.lightCoords = LightCoordsUtil.getLightCoords(altar.getLevel(), altar.getBlockPos().above());
    }

    @Override
    public void submit(State state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
        if (state.keepsake.isEmpty()) return;
        pose.pushPose();
        pose.translate(5 / 16f, 1 + 1 / 64f, 8 / 16f);
        pose.rotateDegrees(Axis.XP, -90);
        pose.rotateDegrees(Axis.YP, 180);
        pose.scale(0.5f, 0.5f, 0.5f);
        state.keepsake.submit(pose, collector, state.lightCoords, OverlayTexture.NO_OVERLAY, 0);
        pose.popPose();
    }
}
