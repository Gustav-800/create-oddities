package dev.createoddities.mixin;

import dev.createoddities.client.TrackLightingEvents;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
public abstract class LevelRendererBlockUpdateMixin {
    @Inject(
            method = "setBlockDirty(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/state/BlockState;)V",
            at = @At("HEAD")
    )
    private void createoddities$trackBlockLightChanged(BlockPos pos, BlockState oldState,
                                                        BlockState newState, CallbackInfo ci) {
        TrackLightingEvents.onBlockChanged(pos);
    }
}
