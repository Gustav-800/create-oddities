package dev.createoddities.content.fence;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllShapes;
import com.simibubi.create.content.equipment.wrench.IWrenchable;
import com.simibubi.create.content.kinetics.base.HorizontalAxisKineticBlock;
import com.simibubi.create.foundation.block.IBE;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A technical block that renders a stored fence/railing and a kinetic shaft at
 * the same position. It has no BlockItem and cannot be obtained directly.
 */
public class FenceEncasedShaftBlock extends HorizontalAxisKineticBlock
        implements IBE<FenceEncasedShaftBlockEntity>, SimpleWaterloggedBlock, IWrenchable {
    public static final BooleanProperty WATERLOGGED = BlockStateProperties.WATERLOGGED;

    public FenceEncasedShaftBlock() {
        super(BlockBehaviour.Properties.of()
                .strength(2.0F)
                .noOcclusion()
                .sound(net.minecraft.world.level.block.SoundType.WOOD));
        registerDefaultState(super.defaultBlockState()
                .setValue(HORIZONTAL_AXIS, Direction.Axis.X)
                .setValue(WATERLOGGED, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(WATERLOGGED);
        super.createBlockStateDefinition(builder);
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        VoxelShape rail = appearance(level, pos).getShape(level, pos, context);
        return Shapes.or(rail, AllShapes.SIX_VOXEL_POLE.get(state.getValue(HORIZONTAL_AXIS)));
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return getShape(state, level, pos, context);
    }

    @Override
    public FluidState getFluidState(BlockState state) {
        return state.getValue(WATERLOGGED) ? Fluids.WATER.getSource(false) : Fluids.EMPTY.defaultFluidState();
    }

    @Override
    public BlockState updateShape(BlockState state, Direction direction, BlockState neighbourState,
                                  LevelAccessor level, BlockPos pos, BlockPos neighbourPos) {
        if (state.getValue(WATERLOGGED)) {
            level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
        }
        withBlockEntityDo(level, pos, FenceEncasedShaftBlockEntity::refreshAppearance);
        return state;
    }

    @Override
    public void neighborChanged(BlockState state, Level level, BlockPos pos, Block block,
                                BlockPos fromPos, boolean isMoving) {
        super.neighborChanged(state, level, pos, block, fromPos, isMoving);
        if (!level.isClientSide) {
            withBlockEntityDo(level, pos, FenceEncasedShaftBlockEntity::refreshAppearance);
        }
    }

    @Override
    public Class<FenceEncasedShaftBlockEntity> getBlockEntityClass() {
        return FenceEncasedShaftBlockEntity.class;
    }

    @Override
    public BlockEntityType<? extends FenceEncasedShaftBlockEntity> getBlockEntityType() {
        return OdditiesBlocks.FENCE_ENCASED_SHAFT_BE.get();
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        IBE.onRemove(state, level, pos, newState);
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    @Override
    public void playerDestroy(Level level, Player player, BlockPos pos, BlockState state,
                              @Nullable BlockEntity blockEntity, ItemStack tool) {
        if (!level.isClientSide && !player.isCreative() && blockEntity instanceof FenceEncasedShaftBlockEntity encased) {
            dropParts(level, pos, encased.getAppearance());
        }
        level.removeBlock(pos, false);
    }

    @Override
    public InteractionResult onWrenched(BlockState state, UseOnContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        if (!level.isClientSide) {
            withBlockEntityDo(level, pos, encased -> {
                BlockState appearance = encased.getAppearance();
                level.setBlock(pos, appearance, Block.UPDATE_ALL);

                Player player = context.getPlayer();
                ItemStack shaft = new ItemStack(AllBlocks.SHAFT.asItem());
                if (player == null) {
                    Block.popResource(level, pos, shaft);
                } else if (!player.isCreative()) {
                    player.getInventory().placeItemBackInInventory(shaft);
                }
            });
        }
        return InteractionResult.SUCCESS;
    }

    private static void dropParts(Level level, BlockPos pos, BlockState appearance) {
        if (!(level instanceof ServerLevel)) {
            return;
        }
        Block railBlock = appearance.getBlock();
        if (railBlock != net.minecraft.world.level.block.Blocks.AIR) {
            Block.popResource(level, pos, new ItemStack(railBlock));
        }
        Block.popResource(level, pos, new ItemStack(AllBlocks.SHAFT.asItem()));
    }

    /**
     * Fence/bars connection booleans run through the shaft. Hide those two
     * arms so the shaft does not look like a fence post.
     */
    public static BlockState hideShaftSides(BlockState state, BlockGetter level, BlockPos pos) {
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            BlockState neighbour = level.getBlockState(pos.relative(direction));
            if (neighbour.getBlock() instanceof FenceEncasedShaftBlock
                    && neighbour.hasProperty(HORIZONTAL_AXIS)
                    && direction.getAxis() == neighbour.getValue(HORIZONTAL_AXIS)) {
                state = clear(state, switch (direction) {
                    case NORTH -> BlockStateProperties.NORTH;
                    case EAST -> BlockStateProperties.EAST;
                    case SOUTH -> BlockStateProperties.SOUTH;
                    case WEST -> BlockStateProperties.WEST;
                    default -> null;
                });
            }
        }
        return state;
    }

    public static BlockState clearAxisConnections(BlockState state, Direction.Axis axis) {
        if (axis == Direction.Axis.X) {
            state = clear(state, BlockStateProperties.EAST);
            state = clear(state, BlockStateProperties.WEST);
        } else if (axis == Direction.Axis.Z) {
            state = clear(state, BlockStateProperties.NORTH);
            state = clear(state, BlockStateProperties.SOUTH);
        }
        return state;
    }

    private static BlockState clear(BlockState state, net.minecraft.world.level.block.state.properties.BooleanProperty property) {
        return property != null && state.hasProperty(property) ? state.setValue(property, false) : state;
    }

    public static BlockState appearance(BlockGetter level, BlockPos pos) {
        BlockEntity blockEntity = level.getBlockEntity(pos);
        if (blockEntity instanceof FenceEncasedShaftBlockEntity encased) {
            return encased.getAppearance();
        }
        return net.minecraft.world.level.block.Blocks.OAK_FENCE.defaultBlockState();
    }

    static boolean isSupportedRail(BlockState state) {
        return state.getBlock() instanceof net.minecraft.world.level.block.FenceBlock
                || state.getBlock() instanceof net.minecraft.world.level.block.IronBarsBlock;
    }
}
