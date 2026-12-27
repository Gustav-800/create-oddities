package dev.createoddities.mixin;

import com.simibubi.create.content.contraptions.behaviour.CampfireMovementBehaviour;
import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import dev.createoddities.client.FarTrainRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Create's moving campfire emits always-visible smoke particles every tick.
 * While the far VBO replaces the live carriage on the client those particles
 * draw over the far model because they bypass normal distance culling and live
 * in the main pass. Skip them on the client until the native near model returns.
 */
@Mixin(value = CampfireMovementBehaviour.class, remap = false)
public abstract class CampfireFarSuppressionMixin {
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void createoddities$skipFarSmoke(MovementContext context, CallbackInfo ci) {
        if (context.world != null && context.world.isClientSide
                && context.contraption != null
                && context.contraption.entity instanceof CarriageContraptionEntity carriage
                && FarTrainRenderer.isLiveEntitySuppressed(carriage)) {
            ci.cancel();
        }
    }
}
