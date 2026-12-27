package dev.createoddities.mixin;

import com.simibubi.create.content.contraptions.render.ContraptionEntityRenderer;
import dev.createoddities.client.FarTrainRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ContraptionEntityRenderer.class, remap = false)
public abstract class ContraptionActorStaticOverrideMixin {
    private static final String RENDER_ACTORS = "renderActors(Lnet/minecraft/world/level/Level;Lcom/simibubi/create/foundation/virtualWorld/VirtualRenderWorld;Lcom/simibubi/create/content/contraptions/Contraption;Lcom/simibubi/create/content/contraptions/render/ContraptionMatrices;Lnet/minecraft/client/renderer/MultiBufferSource;)V";

    @Inject(method = RENDER_ACTORS, at = @At("HEAD"))
    private static void createoddities$enterActorRendering(CallbackInfo ci) {
        FarTrainRenderer.enterActorRendering();
    }

    @Inject(method = RENDER_ACTORS, at = @At("RETURN"))
    private static void createoddities$exitActorRendering(CallbackInfo ci) {
        FarTrainRenderer.exitActorRendering();
    }
}
