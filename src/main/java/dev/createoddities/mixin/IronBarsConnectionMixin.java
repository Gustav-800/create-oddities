package dev.createoddities.mixin;

import dev.createoddities.content.fence.FenceEncasedShaftBlock;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(IronBarsBlock.class)
public abstract class IronBarsConnectionMixin {
    @Inject(method = "updateShape", at = @At("RETURN"), cancellable = true)
    private void createoddities$hideShaftSide(
            BlockState state, Direction direction, BlockState neighbour, LevelAccessor level,
            net.minecraft.core.BlockPos pos, net.minecraft.core.BlockPos neighbourPos,
            CallbackInfoReturnable<BlockState> cir) {
        BlockState result = cir.getReturnValue();
        if (result != null) {
            cir.setReturnValue(FenceEncasedShaftBlock.hideShaftSides(result, level, pos));
        }
    }

    @Inject(method = "getStateForPlacement", at = @At("RETURN"), cancellable = true)
    private void createoddities$hideShaftSideOnPlacement(
            BlockPlaceContext context, CallbackInfoReturnable<BlockState> cir) {
        BlockState result = cir.getReturnValue();
        if (result != null) {
            cir.setReturnValue(FenceEncasedShaftBlock.hideShaftSides(
                    result, context.getLevel(), context.getClickedPos()));
        }
    }
}
