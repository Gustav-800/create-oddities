package dev.createoddities.content.track;

import com.simibubi.create.AllPartialModels;
import com.simibubi.create.content.trains.track.BezierTrackPointLocation;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackBlockEntity;
import com.simibubi.create.content.trains.track.TrackMaterial;
import com.simibubi.create.content.trains.track.TrackRenderer;
import com.simibubi.create.content.trains.track.TrackShape;
import com.simibubi.create.content.trains.track.TrackTargetingBehaviour.RenderedTrackOverlayType;
import dev.engine_room.flywheel.lib.model.baked.PartialModel;
import dev.engine_room.flywheel.lib.transform.Affine;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction.AxisDirection;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * A 2:1 straight track. Create's TrackShape enum only contains the vanilla
 * orthogonal and 45-degree shapes, so this block keeps TrackShape.PD as the
 * blockstate placeholder while overriding the geometry reported to Create's
 * track graph. Its direction, selection and collision shapes are true 2:1
 * footprints.
 */
public final class LongTrainTrackBlock extends TrackBlock {
    /** Length of the track in pixels; consumed by TrackBlock's curve start. */
    public static final double AXIS_LENGTH = Math.sqrt(5.0);

    /** Eight directed 2:1 axes, starting at angle 26.565 degrees. */
    private static final Vec3[] DIRECTIONS = {
            new Vec3(2, 0, 1),
            new Vec3(1, 0, 2),
            new Vec3(-1, 0, 2),
            new Vec3(-2, 0, 1),
            new Vec3(-2, 0, -1),
            new Vec3(-1, 0, -2),
            new Vec3(1, 0, -2),
            new Vec3(2, 0, -1)
    };

    public static final IntegerProperty LONG_DIRECTION = IntegerProperty.create("long_direction", 0, 7);

    private static final double SLEEPER_HALF_WIDTH = 22.0; // 44 px, matching the vanilla tie width
    private static final VoxelShape[] SELECTION_SHAPES = new VoxelShape[DIRECTIONS.length];
    private static final VoxelShape[] COLLISION_SHAPES = new VoxelShape[DIRECTIONS.length];

    static {
        for (int i = 0; i < DIRECTIONS.length; i++) {
            SELECTION_SHAPES[i] = orientedFootprint(DIRECTIONS[i], 0.0, 4.0);
            COLLISION_SHAPES[i] = orientedFootprint(DIRECTIONS[i], 0.0, 2.0);
        }
    }

    /** Unrotated rectangle rendered by the custom selection outline. */
    private static final VoxelShape OUTLINE_SHAPE = Block.box(
            8.0 - AXIS_LENGTH * 8.0, 0.0, 8.0 - SLEEPER_HALF_WIDTH,
            8.0 + AXIS_LENGTH * 8.0, 4.0, 8.0 + SLEEPER_HALF_WIDTH);

    public LongTrainTrackBlock(Properties properties, TrackMaterial material) {
        super(properties, material);
        registerDefaultState(defaultBlockState()
                .setValue(SHAPE, TrackShape.PD)
                .setValue(HAS_BE, false)
                .setValue(WATERLOGGED, false)
                .setValue(LONG_DIRECTION, 0));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(LONG_DIRECTION);
    }

    @Override
    public @Nullable BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState state = super.getStateForPlacement(context);
        if (state == null) {
            return null;
        }

        Vec3 desired = context.getPlayer() == null ? null : context.getPlayer().getLookAngle();
        int direction = desired == null ? 0 : directionIndex(desired);
        // PD is only a placeholder that selects the long-track blockstate.
        // The real axis is returned by getTrackAxes().
        return state.setValue(SHAPE, TrackShape.PD)
                .setValue(LONG_DIRECTION, direction);
    }

    @Override
    public List<Vec3> getTrackAxes(BlockGetter level, BlockPos pos, BlockState state) {
        return List.of(directionOf(state));
    }

    public static Vec3 directionOf(BlockState state) {
        return DIRECTIONS[state.getValue(LONG_DIRECTION)];
    }

    public static float getOutlineRotation(BlockState state) {
        Vec3 axis = directionOf(state);
        return (float) -Math.atan2(axis.z, axis.x);
    }

    public static VoxelShape getOutlineShape() {
        return OUTLINE_SHAPE;
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos,
                               CollisionContext context) {
        return SELECTION_SHAPES[state.getValue(LONG_DIRECTION)];
    }

    @Override
    public VoxelShape getInteractionShape(BlockState state, BlockGetter level, BlockPos pos) {
        return SELECTION_SHAPES[state.getValue(LONG_DIRECTION)];
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos,
                                        CollisionContext context) {
        return COLLISION_SHAPES[state.getValue(LONG_DIRECTION)];
    }

    @Override
    @OnlyIn(Dist.CLIENT)
    public <Self extends Affine<Self>> PartialModel prepareTrackOverlay(Affine<Self> affine, BlockGetter world,
                                                                        BlockPos pos, BlockState state,
                                                                        BezierTrackPointLocation bezierPoint,
                                                                        AxisDirection direction,
                                                                        RenderedTrackOverlayType type) {
        // Create's default overlay reads TrackShape.getAxes(), which is the
        // ordinary 45-degree diagonal for our PD placeholder. Use the real 2:1
        // direction instead.
        if (bezierPoint != null
                || (world.getBlockEntity(pos) instanceof TrackBlockEntity trackBE && trackBE.isTilted())) {
            return super.prepareTrackOverlay(affine, world, pos, state, bezierPoint, direction, type);
        }

        Vec3 axis = directionOf(state);
        Vec3 diff = axis.scale(direction.getStep())
                .normalize();
        Vec3 normal = getUpNormal(world, pos, state);
        Vec3 angles = TrackRenderer.getModelAngles(normal, diff);

        affine.center()
                .rotateY((float) angles.y)
                .rotateX((float) angles.x)
                .uncenter();

        return switch (type) {
            case DUAL_SIGNAL -> AllPartialModels.TRACK_SIGNAL_DUAL_OVERLAY;
            case OBSERVER -> AllPartialModels.TRACK_OBSERVER_OVERLAY;
            case SIGNAL -> AllPartialModels.TRACK_SIGNAL_OVERLAY;
            case STATION -> AllPartialModels.TRACK_STATION_OVERLAY;
        };
    }

    @Override
    public BlockState rotate(BlockState state, Rotation rotation) {
        Vec3 axis = directionOf(state);
        Vec3 rotated = switch (rotation) {
            case CLOCKWISE_90 -> new Vec3(-axis.z, 0, axis.x);
            case CLOCKWISE_180 -> new Vec3(-axis.x, 0, -axis.z);
            case COUNTERCLOCKWISE_90 -> new Vec3(axis.z, 0, -axis.x);
            default -> axis;
        };
        return state.setValue(SHAPE, TrackShape.PD)
                .setValue(LONG_DIRECTION, directionIndex(rotated));
    }

    @Override
    public BlockState mirror(BlockState state, Mirror mirror) {
        Vec3 axis = directionOf(state);
        Vec3 mirrored = switch (mirror) {
            case LEFT_RIGHT -> new Vec3(-axis.x, 0, axis.z);
            case FRONT_BACK -> new Vec3(axis.x, 0, -axis.z);
            default -> axis;
        };
        return state.setValue(SHAPE, TrackShape.PD)
                .setValue(LONG_DIRECTION, directionIndex(mirrored));
    }

    /**
     * Picks the nearest of the eight directed 2:1 axes. The sign is kept, so a
     * placement target inherits the direction selected from its source track.
     */
    private static int directionIndex(Vec3 desired) {
        double dx = desired.x;
        double dz = desired.z;
        double length = Math.sqrt(dx * dx + dz * dz);
        if (length < 1.0E-6) {
            return 0;
        }

        int best = 0;
        double bestDot = -Double.MAX_VALUE;
        for (int i = 0; i < DIRECTIONS.length; i++) {
            Vec3 direction = DIRECTIONS[i];
            double dot = (dx * direction.x + dz * direction.z) / (length * AXIS_LENGTH);
            if (dot > bestDot) {
                bestDot = dot;
                best = i;
            }
        }
        return best;
    }

    /**
     * Builds a horizontal rectangle along the given axis. Minecraft's
     * VoxelShape is restricted to axis-aligned boxes, so the rotated footprint
     * is represented as a set of thin x-slices, the same approach Create uses
     * for its diagonal track shapes.
     */
    private static VoxelShape orientedFootprint(Vec3 axis, double minY, double maxY) {
        double axisX = axis.x / AXIS_LENGTH;
        double axisZ = axis.z / AXIS_LENGTH;
        double crossX = -axisZ;
        double crossZ = axisX;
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
}
