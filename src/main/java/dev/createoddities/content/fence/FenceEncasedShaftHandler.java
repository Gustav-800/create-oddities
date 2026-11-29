package dev.createoddities.content.fence;

import dev.createoddities.config.OdditiesServerConfig;
import com.simibubi.create.AllBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Converts a fence/railing into the technical encased-shaft block when the
 * player right-clicks it with a Create shaft.
 */
public final class FenceEncasedShaftHandler {
    private static final Logger LOGGER = LoggerFactory.getLogger("Create Oddities");

    private FenceEncasedShaftHandler() {
    }

    public static void onRightClick(PlayerInteractEvent.RightClickBlock event) {
        Player player = event.getEntity();
        ItemStack stack = event.getItemStack();
        if (event.getHand() != InteractionHand.MAIN_HAND
                || player == null
                || player.isSpectator()
                || !stack.is(AllBlocks.SHAFT.asItem())) {
            return;
        }
        Level level = event.getLevel();
        if (!level.isClientSide && !OdditiesServerConfig.isFenceEncasedShaftEnabled()) {
            return;
        }
        BlockPos pos = event.getPos();
        BlockState state = level.getBlockState(pos);
        if (!FenceEncasedShaftBlock.isSupportedRail(state)) {
            return;
        }
        LOGGER.info("Fence encased shaft conversion attempt: side={}, pos={}, state={}",
                level.isClientSide ? "client" : "server", pos, state);

        Direction.Axis axis = event.getFace() != null && event.getFace().getAxis().isHorizontal()
                ? event.getFace().getAxis()
                : player.getDirection().getAxis();
        BlockState replacement = OdditiesBlocks.FENCE_ENCASED_SHAFT.get().defaultBlockState()
                .setValue(FenceEncasedShaftBlock.HORIZONTAL_AXIS, axis)
                .setValue(FenceEncasedShaftBlock.WATERLOGGED,
                        state.hasProperty(BlockStateProperties.WATERLOGGED)
                                && state.getValue(BlockStateProperties.WATERLOGGED));

        if (level.isClientSide) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
            return;
        }

        level.setBlock(pos, replacement, Block.UPDATE_ALL);
        BlockEntity blockEntity = level.getBlockEntity(pos);
        if (!(blockEntity instanceof FenceEncasedShaftBlockEntity encased)) {
            level.setBlock(pos, state, Block.UPDATE_ALL);
            return;
        }
        encased.setAppearance(state);
        level.sendBlockUpdated(pos, replacement, replacement, Block.UPDATE_ALL);
        if (!player.isCreative()) {
            stack.shrink(1);
        }
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }
}
