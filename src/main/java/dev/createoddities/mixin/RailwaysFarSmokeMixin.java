package dev.createoddities.mixin;

import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import dev.createoddities.client.FarTrainRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * While FarTrainRenderer owns a live carriage, our dummy smoke stack emits the
 * smoke at the delayed far pose. Skip the real carriage's client-side tick so
 * it does not also emit a second stream at its stale live position. Optional:
 * harmless if Railways is not installed.
 */
@Pseudo
@Mixin(targets = "com.railwayteam.railways.content.smokestack.SmokeStackMovementBehaviour", remap = false)
public abstract class RailwaysFarSmokeMixin {
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void createoddities$skipSuppressedRealCarriageSmoke(MovementContext context, CallbackInfo ci) {
        if (context.world != null && context.world.isClientSide
                && context.contraption != null
                && context.contraption.entity instanceof CarriageContraptionEntity carriage
                && FarTrainRenderer.isLiveEntitySuppressed(carriage)) {
            FarTrainRenderer.onRealRailwaysSmokeCancelled(carriage);
            ci.cancel();
        }
    }
}
