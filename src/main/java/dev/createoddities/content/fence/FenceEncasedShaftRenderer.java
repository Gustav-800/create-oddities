package dev.createoddities.content.fence;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.simibubi.create.content.kinetics.base.KineticBlockEntityRenderer;
import net.createmod.catnip.render.SuperByteBuffer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.data.ModelData;

/**
 * Draws the stored fence/railing state and then the rotating shaft at the same
 * position. The block itself is invisible; the renderer owns both models.
 */
public final class FenceEncasedShaftRenderer
        extends KineticBlockEntityRenderer<FenceEncasedShaftBlockEntity> {

    public FenceEncasedShaftRenderer(BlockEntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    protected void renderSafe(FenceEncasedShaftBlockEntity be, float partialTicks, PoseStack ms,
                              MultiBufferSource buffer, int light, int overlay) {
        BlockState appearance = be.getAppearance();
        Minecraft.getInstance().getBlockRenderer()
                .renderBatched(appearance, be.getBlockPos(), be.getLevel(), ms,
                        buffer.getBuffer(RenderType.cutoutMipped()), false,
                        RandomSource.create(be.getBlockPos().asLong()),
                        ModelData.EMPTY, RenderType.cutoutMipped());

        BakedModel flange = Minecraft.getInstance().getBlockRenderer()
                .getBlockModel(be.getBlockState());
        if (flange != Minecraft.getInstance().getModelManager().getMissingModel()) {
            BlockState state = be.getBlockState();
            ModelBlockRenderer renderer = Minecraft.getInstance().getBlockRenderer().getModelRenderer();
            ms.pushPose();
            if (state.getValue(FenceEncasedShaftBlock.HORIZONTAL_AXIS) == net.minecraft.core.Direction.Axis.Z) {
                ms.translate(0.5, 0, 0.5);
                ms.mulPose(Axis.YP.rotationDegrees(90));
                ms.translate(-0.5, 0, -0.5);
            }
            renderer.tesselateBlock(be.getLevel(), flange, state, be.getBlockPos(), ms,
                    buffer.getBuffer(RenderType.solid()), false, RandomSource.create(42L),
                    state.getSeed(be.getBlockPos()), overlay, ModelData.EMPTY, RenderType.solid());
            ms.popPose();
        }

        BlockState shaft = shaft(getRotationAxisOf(be));
        RenderType type = getRenderType(be, shaft);
        SuperByteBuffer model = getRotatedModel(be, shaft);
        renderRotatingBuffer(be, model, ms, buffer.getBuffer(type), light);
    }
}
