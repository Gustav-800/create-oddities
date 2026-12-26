package dev.createoddities.mixin;

import dev.createoddities.client.TrackRenderSuppression;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockBehaviour.class)
public abstract class TrackRenderShapeMixin {
    @Inject(method = "getRenderShape", at = @At("HEAD"), cancellable = true)
    private void createoddities$hideOriginalTrack(BlockState state, CallbackInfoReturnable<RenderShape> cir) {
        if (TrackRenderSuppression.shouldHide(state)) {
            cir.setReturnValue(RenderShape.INVISIBLE);
        }
    }
}
