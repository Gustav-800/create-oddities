package dev.createoddities.content.fence;

import com.simibubi.create.AllBlocks;
import dev.createoddities.config.OdditiesServerConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Converts a fence/railing and a Create shaft into one technical block.
 *
 * <p>Both directions are accepted:</p>
 * <ul>
 *   <li>Create shaft in hand, right-click a fence/bars;</li>
 *   <li>fence/bars block item in hand, right-click a horizontal shaft.</li>
 * </ul>
 */
public final class FenceEncasedShaftHandler {
    private static final Logger LOGGER = LoggerFactory.getLogger("Create Oddities");

    private FenceEncasedShaftHandler() {
    }

    public static void onRightClick(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) {
            return;
        }
        Player player = event.getEntity();
        if (player == null || player.isSpectator()) {
            return;
        }

        Level level = event.getLevel();
        BlockPos pos = event.getPos();
        BlockState target = level.getBlockState(pos);
        ItemStack stack = event.getItemStack();

        if (stack.is(AllBlocks.SHAFT.asItem()) && FenceEncasedShaftBlock.isSupportedRail(target)) {
            Direction.Axis axis = event.getFace() != null && event.getFace().getAxis().isHorizontal()
                    ? event.getFace().getAxis()
                    : player.getDirection().getAxis();
            boolean waterlogged = target.hasProperty(BlockStateProperties.WATERLOGGED)
                    && target.getValue(BlockStateProperties.WATERLOGGED);
            convert(event, player, level, pos, target, target, axis, waterlogged, stack);
            return;
        }

        if (target.is(AllBlocks.SHAFT.get()) && stack.getItem() instanceof BlockItem blockItem
                && isSupportedRailBlock(blockItem.getBlock())) {
            if (!target.hasProperty(BlockStateProperties.AXIS)) {
                return;
            }
            Direction.Axis axis = target.getValue(BlockStateProperties.AXIS);
            if (!axis.isHorizontal()) {
                return;
            }
            BlockState appearance = blockItem.getBlock().defaultBlockState();
            boolean waterlogged = level.getFluidState(pos).is(Fluids.WATER);
            convert(event, player, level, pos, target, appearance, axis, waterlogged, stack);
        }
    }

    private static void convert(PlayerInteractEvent.RightClickBlock event, Player player, Level level,
                                BlockPos pos, BlockState replaced, BlockState appearance,
                                Direction.Axis axis, boolean waterlogged, ItemStack consumed) {
        if (!level.isClientSide && !OdditiesServerConfig.isFenceEncasedShaftEnabled()) {
            return;
        }
        LOGGER.info("Fence encased shaft conversion: side={}, pos={}, appearance={}, axis={}",
                level.isClientSide ? "client" : "server", pos, appearance, axis);

        if (level.isClientSide) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
            return;
        }

        Block encasedBlock = appearance.getBlock() instanceof IronBarsBlock
                ? OdditiesBlocks.BAR_ENCASED_SHAFT.get()
                : OdditiesBlocks.FENCE_ENCASED_SHAFT.get();
        BlockState replacement = encasedBlock.defaultBlockState()
                .setValue(FenceEncasedShaftBlock.HORIZONTAL_AXIS, axis)
                .setValue(FenceEncasedShaftBlock.WATERLOGGED, waterlogged);
        if (waterlogged && appearance.hasProperty(BlockStateProperties.WATERLOGGED)) {
            appearance = appearance.setValue(BlockStateProperties.WATERLOGGED, true);
        }
        appearance = FenceEncasedShaftBlock.clearAxisConnections(appearance, axis);

        level.setBlock(pos, replacement, Block.UPDATE_ALL);
        BlockEntity blockEntity = level.getBlockEntity(pos);
        if (!(blockEntity instanceof FenceEncasedShaftBlockEntity encased)) {
            level.setBlock(pos, replaced, Block.UPDATE_ALL);
            return;
        }
        encased.setAppearance(appearance);
        encased.refreshAppearance();
        level.sendBlockUpdated(pos, replacement, replacement, Block.UPDATE_ALL);
        if (!player.isCreative()) {
            consumed.shrink(1);
        }
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }

    private static boolean isSupportedRailBlock(Block block) {
        return block instanceof FenceBlock || block instanceof IronBarsBlock;
    }
}
