package dev.createoddities.mixin;

import dev.createoddities.client.FarTrainRenderer;
import dev.engine_room.flywheel.api.visualization.VisualizationManager;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = VisualizationManager.class, remap = false)
public interface FlywheelVisualizationOverrideMixin {
    @Inject(method = "supportsVisualization", at = @At("HEAD"), cancellable = true)
    private static void createoddities$forceStaticActors(LevelAccessor level, CallbackInfoReturnable<Boolean> cir) {
        if (FarTrainRenderer.shouldForceStaticActors()) {
            cir.setReturnValue(false);
        }
    }
}
