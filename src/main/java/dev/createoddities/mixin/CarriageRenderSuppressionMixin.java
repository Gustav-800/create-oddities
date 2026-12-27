package dev.createoddities.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntityRenderer;
import dev.createoddities.client.FarTrainRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = CarriageContraptionEntityRenderer.class, remap = false)
public abstract class CarriageRenderSuppressionMixin {
    @Inject(method = "render(Lcom/simibubi/create/content/trains/entity/CarriageContraptionEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At("HEAD"), cancellable = true, remap = false)
    private void createoddities$hideWhenFarModelActive(CarriageContraptionEntity entity,
                                                       float yaw, float partialTicks,
                                                       PoseStack poseStack, MultiBufferSource buffer,
                                                       int packedLight, CallbackInfo ci) {
        if (FarTrainRenderer.shouldCancelNativeRenderer(entity)) {
            ci.cancel();
        }
    }
}
