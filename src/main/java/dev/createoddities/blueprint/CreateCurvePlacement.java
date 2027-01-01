package dev.createoddities.blueprint;

import com.simibubi.create.content.trains.track.BezierConnection;
import com.simibubi.create.content.trains.track.TrackMaterial;
import net.createmod.catnip.data.Couple;
import net.createmod.catnip.math.AngleHelper;
import net.createmod.catnip.math.VecHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Pure geometry port of Create's {@code TrackPlacement.tryConnect} for the
 * horizontal case (no slopes), used by the blueprint curve tool so planned
 * curves follow exactly the same axis flips, endpoint extents and sharpness
 * limits as in-world track placement.
 *
 * <p>The two input blocks are synthetic straight track blocks: each has the
 * lattice position of a track block and its raw track axis (direction vector
 * with Create's lattice length: 1 for cardinal, sqrt(2) for diagonal, sqrt(5)
 * for 2:1 long tracks). The algorithm mirrors Create lines 71-342 of
 * {@code TrackPlacement}: axis1 is flipped toward the target, axis2 is
 * validated/flipped, turn size limits are checked (7 blocks for a quarter
 * turn, 3.25 otherwise), end1Extent/end2Extent are computed (and zeroed in
 * the relevant branches when {@code maximiseTurn} is on, i.e. Ctrl/sprint in
 * Create), and the final {@link BezierConnection} is built from the shifted
 * target positions with Create's own handle/radius/length math.</p>
 */
public final class CreateCurvePlacement {
    private CreateCurvePlacement() {
    }

    public record Result(boolean valid, String error, int end1Extent, int end2Extent,
                         BlockPos pos1, BlockPos pos2, BlockPos target1, BlockPos target2,
                         double a1x, double a1z, double a2x, double a2z,
                         double curveStart1X, double curveStart1Y, double curveStart1Z,
                         double curveStart2X, double curveStart2Y, double curveStart2Z,
                         TrackCurveGeometry.Info info, BezierConnection curve) {
        public static Result invalid(String error) {
            return new Result(false, error, 0, 0, null, null, null, null, 0, 0, 0, 0,
                    0, 0, 0, 0, 0, 0, null, null);
        }
    }

    private static TrackMaterial curveMaterial() {
        try {
            return TrackMaterial.ANDESITE;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean finite(Vec3 value) {
        return value != null && Double.isFinite(value.x) && Double.isFinite(value.y) && Double.isFinite(value.z);
    }

    /** Create's TrackBlock.getCurveStart for a horizontal straight track block. */
    private static Vec3 curveStart(BlockPos pos, Vec3 axis) {
        return VecHelper.getCenterOf(pos)
                .add(0.0, axis.y == 0.0 ? -0.5 : 0.0, 0.0)
                .add(axis.scale(0.5));
    }

    /**
     * @param axis1x raw axis of the first track block (lattice vector, any orientation)
     * @param axis2x raw axis of the second track block (lattice vector, any orientation)
     * @param maximiseTurn Create's extended-curve / smoothest-turn flag (Ctrl)
     */
    public static Result place(BlockPos pos1, double axis1x, double axis1z,
                               BlockPos pos2, double axis2x, double axis2z,
                               boolean maximiseTurn) {
        if (pos1 == null || pos2 == null) {
            return Result.invalid("invalid");
        }
        if (pos1.equals(pos2)) {
            return Result.invalid("zero_length");
        }
        int maxLength = TrackCurveGeometry.maxPlacementLength();
        if (pos1.distSqr(pos2) > (double) maxLength * maxLength) {
            return Result.invalid("too_far");
        }
        Vec3 axis1 = new Vec3(axis1x, 0.0, axis1z);
        Vec3 axis2 = new Vec3(axis2x, 0.0, axis2z);
        if (!finite(axis1) || !finite(axis2) || axis1.lengthSqr() < 1.0E-12 || axis2.lengthSqr() < 1.0E-12) {
            return Result.invalid("invalid");
        }
        Vec3 normedAxis1 = axis1.normalize();
        Vec3 normedAxis2 = axis2.normalize();
        Vec3 end1 = curveStart(pos1, axis1);
        Vec3 end2 = curveStart(pos2, axis2);
        Vec3 normal1 = new Vec3(0.0, 1.0, 0.0);
        Vec3 normal2 = new Vec3(0.0, 1.0, 0.0);

        if (axis1.dot(end2.subtract(end1)) < 0.0) {
            axis1 = axis1.scale(-1.0);
            normedAxis1 = normedAxis1.scale(-1.0);
            end1 = curveStart(pos1, axis1);
        }

        double[] intersect = VecHelper.intersect(end1, end2, normedAxis1, normedAxis2, Direction.Axis.Y);
        boolean parallel = intersect == null;
        boolean skipCurve = false;
        if (parallel && normedAxis1.dot(normedAxis2) > 0.0
                || !parallel && (intersect[0] < 0.0 || intersect[1] < 0.0)) {
            axis2 = axis2.scale(-1.0);
            normedAxis2 = normedAxis2.scale(-1.0);
            end2 = curveStart(pos2, axis2);
        }

        Vec3 cross2 = normedAxis2.cross(new Vec3(0.0, 1.0, 0.0));
        double a1 = Mth.atan2(normedAxis2.z, normedAxis2.x);
        double a2 = Mth.atan2(normedAxis1.z, normedAxis1.x);
        double angle = a1 - a2;
        double ascend = end2.subtract(end1).y;
        int end1Extent = 0;
        int end2Extent = 0;

        double dist = 0.0;
        if (parallel) {
            double[] sTest = VecHelper.intersect(end1, end2, normedAxis1, cross2, Direction.Axis.Y);
            if (sTest != null) {
                double t = Math.abs(sTest[0]);
                double u = Math.abs(sTest[1]);
                skipCurve = Mth.equal(u, 0.0);
                if (!skipCurve && sTest[0] < 0.0) {
                    return Result.invalid("curve_perpendicular");
                }
                if (skipCurve) {
                    // Collinear connection: Create places straight track. With a
                    // height difference it turns this into a sloped connection
                    // (vertical curve) unless the end blocks are already sloped shapes.
                    dist = VecHelper.getCenterOf(pos1).distanceTo(VecHelper.getCenterOf(pos2));
                    end1Extent = (int) Math.round((dist + 1.0) / axis1.length());
                } else {
                    if (!Mth.equal(ascend, 0.0) || normedAxis1.y != 0.0) {
                        return Result.invalid("ascending_s_curve");
                    }
                    double targetT = u <= 1.0 ? 3.0 : u * 2.0;
                    if (t < targetT) {
                        return Result.invalid("curve_too_sharp");
                    }
                    if (t > targetT) {
                        int correction = (int) ((t - targetT) / axis1.length());
                        end1Extent = maximiseTurn ? 0 : correction / 2 + correction % 2;
                        end2Extent = maximiseTurn ? 0 : correction / 2;
                    }
                }
            }
        }
        // Create TrackPlacement lines 255-276: collinear ramp with a height difference.
        if (skipCurve && !Mth.equal(ascend, 0.0)) {
            int hDistance = end1Extent;
            double absAscend = Math.abs(ascend);
            if (axis1.y == 0.0 || !Mth.equal(absAscend + 1.0, dist / axis1.length())) {
                if (axis1.y != 0.0 && axis1.y == -axis2.y) {
                    return Result.invalid("ascending_s_curve");
                }
                end1Extent = 0;
                double minHDistance = Math.max(absAscend < 4.0 ? absAscend * 4.0 : absAscend * 3.0, 6.0)
                        / axis1.length();
                if ((double) hDistance < minHDistance) {
                    return Result.invalid("curve_too_steep");
                }
                if ((double) hDistance > minHDistance) {
                    int correction = (int) ((double) hDistance - minHDistance);
                    end1Extent = maximiseTurn ? 0 : correction / 2 + correction % 2;
                    end2Extent = maximiseTurn ? 0 : correction / 2;
                }
                skipCurve = false;
            }
        }

        if (!parallel) {
            float absAngle = Math.abs(AngleHelper.deg(angle));
            if (absAngle < 60.0F || absAngle > 300.0F) {
                return Result.invalid("curve_turn_90");
            }
            intersect = VecHelper.intersect(end1, end2, normedAxis1, normedAxis2, Direction.Axis.Y);
            double dist1x = Math.abs(intersect[0]);
            double dist2x = Math.abs(intersect[1]);
            float ex1 = 0.0F;
            float ex2 = 0.0F;
            if (dist1x > dist2x) {
                ex1 = (float) ((dist1x - dist2x) / axis1.length());
            }
            if (dist2x > dist1x) {
                ex2 = (float) ((dist2x - dist1x) / axis2.length());
            }
            double turnSizex = Math.min(dist1x, dist2x) - 0.1;
            boolean ninety = (absAngle + 0.25F) % 90.0F < 1.0F;
            if (intersect[0] < 0.0 || intersect[1] < 0.0) {
                return Result.invalid("curve_too_sharp");
            }
            double minTurnSize = ninety ? 7.0 : 3.25;
            double absAscend = Math.abs(ascend);
            double turnSizeToFitAscend = minTurnSize + (ninety
                    ? Math.max(0.0, absAscend - 3.0) * 2.0
                    : Math.max(0.0, absAscend - 1.5) * 1.5);
            if (turnSizex < minTurnSize) {
                return Result.invalid("curve_too_sharp");
            }
            if (turnSizex < turnSizeToFitAscend) {
                return Result.invalid("curve_too_steep");
            }
            if (!maximiseTurn) {
                ex1 = (float) ((double) ex1 + (turnSizex - turnSizeToFitAscend) / axis1.length());
                ex2 = (float) ((double) ex2 + (turnSizex - turnSizeToFitAscend) / axis2.length());
            }
            end1Extent = Mth.floor(ex1);
            end2Extent = Mth.floor(ex2);
        }

        if (skipCurve) {
            return Result.invalid("curve_straight");
        }
        Vec3 offset1 = axis1.scale(end1Extent);
        Vec3 offset2 = axis2.scale(end2Extent);
        BlockPos target1 = pos1.offset(BlockPos.containing(offset1));
        BlockPos target2 = pos2.offset(BlockPos.containing(offset2));
        try {
            Vec3 start1 = end1.add(offset1);
            Vec3 start2 = end2.add(offset2);
            BezierConnection curve = new BezierConnection(
                    Couple.create(target1, target2),
                    Couple.create(start1, start2),
                    Couple.create(normedAxis1, normedAxis2),
                    Couple.create(normal1, normal2),
                    true, false, curveMaterial());
            double length = curve.getLength();
            double radius = curve.getRadius();
            if (Double.isFinite(radius) && radius <= 0.0) {
                radius = TrackCurveGeometry.fitEquivalentRadius(curve);
            }
            double handle = curve.getHandleLength();
            // Create's BezierConnection leaves radius at 0 for S-shaped (parallel)
            // curves; use the fitted equivalent radius (0 only when no fit is possible).
            if (!Double.isFinite(length) || length <= 0.0 || !Double.isFinite(radius) || radius < 0.0
                    || !Double.isFinite(handle) || handle <= 0.0) {
                return Result.invalid("curve_invalid");
            }
            int trackCost = Math.max(1, (curve.getSegmentCount() + 1) / 2);
            TrackCurveGeometry.Info info = new TrackCurveGeometry.Info(true, null, length, radius, trackCost);
            return new Result(true, null, end1Extent, end2Extent, pos1, pos2, target1, target2,
                    axis1.x, axis1.z, axis2.x, axis2.z,
                    start1.x, start1.y, start1.z, start2.x, start2.y, start2.z, info, curve);
        } catch (Throwable throwable) {
            return Result.invalid("curve_invalid");
        }
    }
}
