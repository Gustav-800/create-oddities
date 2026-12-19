package dev.createoddities.content.track;

import com.simibubi.create.AllShapes;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackMaterial;
import com.simibubi.create.content.trains.track.TrackShape;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * A 2:1 straight track. Create's TrackShape enum only contains the vanilla
 * orthogonal and 45-degree shapes, so this block keeps a placeholder shape
 * for the block state and overrides the geometry reported to Create's track
 * graph.
 */
public final class LongTrainTrackBlock extends TrackBlock {
    /** Length of the track in pixels; consumed by TrackBlock's curve start. */
    private static final Vec3 AXIS = new Vec3(2, 0, 1);

    public LongTrainTrackBlock(Properties properties, TrackMaterial material) {
        super(properties, material);
        registerDefaultState(defaultBlockState()
                .setValue(SHAPE, TrackShape.PD)
                .setValue(HAS_BE, false)
                .setValue(WATERLOGGED, false));
    }

    @Override
    public @Nullable BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState state = super.getStateForPlacement(context);
        if (state == null) {
            return null;
        }
        // PD is only a placeholder that selects the long-track blockstate.
        // The real axis is returned by getTrackAxes().
        return state.setValue(SHAPE, TrackShape.PD);
    }

    @Override
    public List<Vec3> getTrackAxes(BlockGetter level, BlockPos pos, BlockState state) {
        return List.of(AXIS);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos,
                               CollisionContext context) {
        // Collision will be replaced by an exact oriented shape in a later pass.
        return AllShapes.TRACK_DIAG.get(Direction.EAST);
    }

    @Override
    public VoxelShape getInteractionShape(BlockState state, BlockGetter level, BlockPos pos) {
        return getShape(state, level, pos, CollisionContext.empty());
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos,
                                        CollisionContext context) {
        return AllShapes.TRACK_COLLISION;
    }

    @Override
    public BlockState rotate(BlockState state, Rotation rotation) {
        // The placeholder shape must not change; the real axis is fixed.
        return state;
    }

    @Override
    public BlockState mirror(BlockState state, Mirror mirror) {
        return state;
    }
}
