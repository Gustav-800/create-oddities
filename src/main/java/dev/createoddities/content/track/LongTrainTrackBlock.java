package dev.createoddities.content.track;

import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackMaterial;
import com.simibubi.create.content.trains.track.TrackShape;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * A 2:1 straight track. Create's TrackShape enum only contains the vanilla
 * orthogonal and 45-degree shapes, so this block keeps TrackShape.PD as the
 * blockstate placeholder while overriding the geometry reported to Create's
 * track graph. Its selection and collision shapes are true 2:1 footprints.
 */
public final class LongTrainTrackBlock extends TrackBlock {
    /** Length of the track in pixels; consumed by TrackBlock's curve start. */
    private static final Vec3 AXIS = new Vec3(2, 0, 1);

    private static final double AXIS_LENGTH = Math.sqrt(5.0);
    private static final double SLEEPER_HALF_WIDTH = 22.0; // 44 px, matching the vanilla tie width
    private static final VoxelShape SELECTION_SHAPE = orientedFootprint(0.0, 4.0);
    private static final VoxelShape COLLISION_SHAPE = orientedFootprint(0.0, 2.0);
    /** Unrotated rectangle rendered by the custom selection outline. */
    private static final VoxelShape OUTLINE_SHAPE = Block.box(
            8.0 - AXIS_LENGTH * 8.0, 0.0, 8.0 - SLEEPER_HALF_WIDTH,
            8.0 + AXIS_LENGTH * 8.0, 4.0, 8.0 + SLEEPER_HALF_WIDTH);

    public static VoxelShape getOutlineShape() {
        return OUTLINE_SHAPE;
    }

    public static float getOutlineRotation() {
        return (float) -Math.atan2(1.0, 2.0);
    }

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
        return SELECTION_SHAPE;
    }

    @Override
    public VoxelShape getInteractionShape(BlockState state, BlockGetter level, BlockPos pos) {
        return SELECTION_SHAPE;
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos,
                                        CollisionContext context) {
        return COLLISION_SHAPE;
    }

    /**
     * Builds a horizontal rectangle along the (2, 0, 1) axis. Minecraft's
     * VoxelShape is restricted to axis-aligned boxes, so the rotated footprint
     * is represented as a set of thin x-slices, the same approach Create uses
     * for its diagonal track shapes.
     */
    private static VoxelShape orientedFootprint(double minY, double maxY) {
        double axisX = 2.0 / AXIS_LENGTH;
        double axisZ = 1.0 / AXIS_LENGTH;
        double crossX = -1.0 / AXIS_LENGTH;
        double crossZ = 2.0 / AXIS_LENGTH;
        double halfLength = AXIS_LENGTH * 8.0;

        double[][] corners = new double[4][2];
        int index = 0;
        for (int lengthSign : new int[] { -1, 1 }) {
            for (int widthSign : new int[] { -1, 1 }) {
                double along = lengthSign * halfLength;
                double across = widthSign * SLEEPER_HALF_WIDTH;
                corners[index][0] = 8.0 + along * axisX + across * crossX;
                corners[index][1] = 8.0 + along * axisZ + across * crossZ;
                index++;
            }
        }
        // The corner order above is a convex quad: (-,-), (-,+), (+,-), (+,+).
        // Rearrange into perimeter order so adjacent edges share vertices.
        double[][] perimeter = { corners[0], corners[2], corners[3], corners[1] };

        double minX = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        for (double[] corner : perimeter) {
            minX = Math.min(minX, corner[0]);
            maxX = Math.max(maxX, corner[0]);
        }

        int slices = 24;
        double sliceWidth = (maxX - minX) / slices;
        List<VoxelShape> boxes = new ArrayList<>(slices);
        for (int i = 0; i < slices; i++) {
            double x0 = minX + i * sliceWidth;
            double x1 = x0 + sliceWidth;
            double sampleX = (x0 + x1) * 0.5;
            double minZ = Double.POSITIVE_INFINITY;
            double maxZ = Double.NEGATIVE_INFINITY;
            for (int edge = 0; edge < perimeter.length; edge++) {
                double[] a = perimeter[edge];
                double[] b = perimeter[(edge + 1) % perimeter.length];
                if ((a[0] <= sampleX && sampleX < b[0]) || (b[0] <= sampleX && sampleX < a[0])) {
                    double t = (sampleX - a[0]) / (b[0] - a[0]);
                    double z = a[1] + t * (b[1] - a[1]);
                    minZ = Math.min(minZ, z);
                    maxZ = Math.max(maxZ, z);
                }
            }
            if (minZ < maxZ) {
                boxes.add(Block.box(x0, minY, minZ, x1, maxY, maxZ));
            }
        }
        VoxelShape result = boxes.get(0);
        for (int i = 1; i < boxes.size(); i++) {
            result = Shapes.or(result, boxes.get(i));
        }
        return result.optimize();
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
