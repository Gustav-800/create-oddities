package dev.createoddities.blueprint;

import com.simibubi.create.content.trains.track.BezierConnection;
import com.simibubi.create.content.trains.track.TrackMaterial;
import com.simibubi.create.infrastructure.config.AllConfigs;
import net.createmod.catnip.data.Couple;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Create-compatible geometry for planned curves.
 *
 * <p>A curve is stored as two endpoint track-block centres (they are also
 * ordinary alignment nodes) and the raw lattice axis of each endpoint block
 * (Create's axis vectors, whose length depends on the direction: 1 for
 * cardinal, sqrt(2) for diagonals, sqrt(5) for 2:1 long tracks). The curve
 * starts at {@code blockCenter + rawAxis * 0.5} (Create's getCurveStart) and
 * is a real {@link BezierConnection} computed with Create's own handle,
 * radius and length math. Placement (axis flips, endpoint extents, Ctrl
 * maximise-turn branch, sharpness limits) is done by
 * {@link CreateCurvePlacement}, a direct port of TrackPlacement.tryConnect.</p>
 */
public final class TrackCurveGeometry {
    private TrackCurveGeometry() {
    }

    public record Info(boolean valid, String error, double length, double radius, int trackCost) {
        public static Info invalid(String error) {
            return new Info(false, error, 0.0, 0.0, 0);
        }
    }

    /** Real Create material in game; null only in plain unit tests without a bootstrapped registry. */
    private static TrackMaterial curveMaterial() {
        try {
            return TrackMaterial.ANDESITE;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Maximum endpoint distance for curves/ramps, read from Create's server config. */
    public static int maxPlacementLength() {
        try {
            return AllConfigs.server().trains.maxTrackPlacementLength.get();
        } catch (Throwable ignored) {
            return 1024;
        }
    }

    /** Whether the value pair is one of Create's directed lattice axis vectors. */
    public static boolean isRawAxis(double x, double z) {
        if (!Double.isFinite(x) || !Double.isFinite(z)) {
            return false;
        }
        for (TrackPlan.Direction direction : TrackPlan.DIRECTIONS) {
            if (Math.abs(direction.stepX() - x) < 1.0E-6 && Math.abs(direction.stepZ() - z) < 1.0E-6) {
                return true;
            }
        }
        return false;
    }

    private static BlockPos blockPosOf(TrackPlan.PlanNode node) {
        return new BlockPos((int) Math.floor(node.x), (int) Math.round(node.y), (int) Math.floor(node.z));
    }

    /**
     * Builds Create's BezierConnection for a stored curve. The stored node
     * positions are track-block centres; the actual rail curve starts half a
     * raw axis beyond each block centre.
     */
    public static BezierConnection connection(TrackPlan.PlanCurve curve, TrackPlan.PlanNode from, TrackPlan.PlanNode to) {
        if (curve == null || from == null || to == null) {
            return null;
        }
        double l1 = Math.hypot(curve.a1x, curve.a1z);
        double l2 = Math.hypot(curve.a2x, curve.a2z);
        if (l1 < 1.0E-9 || l2 < 1.0E-9) {
            return null;
        }
        Vec3 axis1 = new Vec3(curve.a1x / l1, 0.0, curve.a1z / l1);
        Vec3 axis2 = new Vec3(curve.a2x / l2, 0.0, curve.a2z / l2);
        Vec3 start1 = new Vec3(from.x + curve.a1x * 0.5, from.y, from.z + curve.a1z * 0.5);
        Vec3 start2 = new Vec3(to.x + curve.a2x * 0.5, to.y, to.z + curve.a2z * 0.5);
        Vec3 up = new Vec3(0.0, 1.0, 0.0);
        return new BezierConnection(
                Couple.create(blockPosOf(from), blockPosOf(to)),
                Couple.create(start1, start2),
                Couple.create(axis1, axis2),
                Couple.create(up, up),
                true, false, curveMaterial());
    }

    /** Validates a stored curve (structure + raw axes + Create Bezier geometry). */
    public static Info analyze(TrackPlan.PlanCurve curve, TrackPlan.PlanNode from, TrackPlan.PlanNode to) {
        if (curve == null || from == null || to == null) {
            return Info.invalid("ref");
        }
        // Ramp (slope) curves link nodes of different heights; Create's Bezier
        // construction handles the vertical difference between the endpoints.
        if (!isRawAxis(curve.a1x, curve.a1z) || !isRawAxis(curve.a2x, curve.a2z)) {
            return Info.invalid("invalid");
        }
        try {
            BezierConnection connection = connection(curve, from, to);
            if (connection == null) {
                return Info.invalid("invalid");
            }
            double length = connection.getLength();
            double radius = connection.getRadius();
            if (Double.isFinite(radius) && radius <= 0.0) {
                radius = fitEquivalentRadius(connection);
            }
            double handle = connection.getHandleLength();
            // S-shaped (parallel) curves have no single radius from Create; use the fitted equivalent.
            if (!Double.isFinite(length) || length <= 0.0 || !Double.isFinite(radius) || radius < 0.0
                    || !Double.isFinite(handle) || handle <= 0.0) {
                return Info.invalid("curve_invalid");
            }
            int cost = Math.max(1, (connection.getSegmentCount() + 1) / 2);
            return new Info(true, null, length, radius, cost);
        } catch (Throwable throwable) {
            return Info.invalid("curve_invalid");
        }
    }

    /** Samples the curve for drawing/survey checks (t from 0 to 1, inclusive). */
    public static List<Vec3> sample(BezierConnection connection, int maxSteps) {
        if (connection == null) {
            return List.of();
        }
        int steps = 16;
        try {
            double length = connection.getLength();
            if (Double.isFinite(length) && length > 0.0) {
                steps = Math.max(8, Math.min(Math.max(8, maxSteps), (int) Math.ceil(length * 3.0)));
            }
        } catch (Throwable ignored) {
        }
        List<Vec3> points = new ArrayList<>(steps + 1);
        for (int i = 0; i <= steps; i++) {
            try {
                Vec3 point = connection.getPosition(i / (double) steps);
                if (point != null && Double.isFinite(point.x) && Double.isFinite(point.y) && Double.isFinite(point.z)) {
                    points.add(point);
                }
            } catch (Throwable ignored) {
            }
        }
        return points;
    }

    /**
     * Screen-oriented world polyline for a curve: from endpoint block centre,
     * through its Create curve start, all sampled curve points, curve end and
     * the second endpoint block centre. The short centre stubs are the half
     * block of rail inside the endpoint track blocks, matching Create.
     */
    public static List<Vec3> polyline(BezierConnection connection, Vec3 blockCenter1, Vec3 blockCenter2) {
        List<Vec3> result = new ArrayList<>();
        if (connection == null) {
            return result;
        }
        if (blockCenter1 != null) {
            result.add(blockCenter1);
        }
        try {
            List<Vec3> samples = sample(connection, 400);
            result.addAll(samples);
        } catch (Throwable ignored) {
        }
        if (blockCenter2 != null) {
            result.add(blockCenter2);
        }
        return result;
    }

    /**
     * Fits an equivalent turning radius for S-shaped (parallel / anti-parallel)
     * curves, for which Create leaves {@code getRadius()} at 0. An S bend is two
     * ordinary bends with opposite curvature meeting at an inflection point:
     * locate that point from the sign change of the discrete turning cross
     * product, fit a circle to each half by least squares, then average both
     * radii weighted by their arc length. Returns 0 when no fit is possible.
     */
    public static double fitEquivalentRadius(BezierConnection connection) {
        if (connection == null) {
            return 0.0;
        }
        final int sampleCount = 60;
        double[] px = new double[sampleCount + 1];
        double[] pz = new double[sampleCount + 1];
        int count = 0;
        for (int i = 0; i <= sampleCount; i++) {
            try {
                Vec3 point = connection.getPosition(i / (double) sampleCount);
                if (point != null && Double.isFinite(point.x) && Double.isFinite(point.z)) {
                    px[count] = point.x;
                    pz[count] = point.z;
                    count++;
                }
            } catch (Throwable ignored) {
            }
        }
        if (count < 12) {
            return 0.0;
        }
        double previousSign = 0.0;
        int inflection = -1;
        for (int i = 2; i <= count - 3; i++) {
            double cross = (px[i] - px[i - 2]) * (pz[i + 2] - pz[i])
                    - (pz[i] - pz[i - 2]) * (px[i + 2] - px[i]);
            if (Math.abs(cross) < 1.0E-9) {
                continue;
            }
            double sign = Math.signum(cross);
            if (previousSign != 0.0 && sign != previousSign) {
                inflection = i;
                break;
            }
            previousSign = sign;
        }
        if (inflection < 3 || inflection > count - 4) {
            return 0.0;
        }
        double firstRadius = fitCircleRadius(px, pz, 0, inflection);
        double secondRadius = fitCircleRadius(px, pz, inflection, count - 1);
        if (firstRadius > 0.0 && secondRadius > 0.0) {
            double firstLength = pathLength(px, pz, 0, inflection);
            double secondLength = pathLength(px, pz, inflection, count - 1);
            double total = firstLength + secondLength;
            if (total > 0.0) {
                return (firstRadius * firstLength + secondRadius * secondLength) / total;
            }
            return (firstRadius + secondRadius) * 0.5;
        }
        return firstRadius > 0.0 ? firstRadius : Math.max(0.0, secondRadius);
    }

    /** Least-squares circle fit (Kasa method); returns the fitted radius or 0 when degenerate. */
    private static double fitCircleRadius(double[] px, double[] pz, int from, int to) {
        int n = to - from + 1;
        if (n < 4) {
            return 0.0;
        }
        double meanX = 0.0;
        double meanZ = 0.0;
        for (int i = from; i <= to; i++) {
            meanX += px[i];
            meanZ += pz[i];
        }
        meanX /= n;
        meanZ /= n;
        double sxx = 0.0, sxz = 0.0, szz = 0.0, sx = 0.0, sz = 0.0;
        double sx3 = 0.0, sxzz = 0.0, sxxz = 0.0, sz3 = 0.0;
        for (int i = from; i <= to; i++) {
            double x = px[i] - meanX;
            double z = pz[i] - meanZ;
            double xx = x * x;
            double zz = z * z;
            sxx += xx;
            sxz += x * z;
            szz += zz;
            sx += x;
            sz += z;
            sx3 += xx * x;
            sxzz += x * zz;
            sxxz += xx * z;
            sz3 += zz * z;
        }
        // Normal equations of x^2 + z^2 + D*x + E*z + F = 0.
        double r0 = -(sx3 + sxzz);
        double r1 = -(sxxz + sz3);
        double r2 = -(sxx + szz);
        double det = determinant3(sxx, sxz, sx, sxz, szz, sz, sx, sz, n);
        if (Math.abs(det) < 1.0E-12) {
            return 0.0;
        }
        double d = determinant3(r0, sxz, sx, r1, szz, sz, r2, sz, n) / det;
        double e = determinant3(sxx, r0, sx, sxz, r1, sz, sx, r2, n) / det;
        double f = determinant3(sxx, sxz, r0, sxz, szz, r1, sx, sz, r2) / det;
        double centerX = -d * 0.5;
        double centerZ = -e * 0.5;
        double radiusSq = centerX * centerX + centerZ * centerZ - f;
        if (!Double.isFinite(radiusSq) || radiusSq <= 0.0) {
            return 0.0;
        }
        double radius = Math.sqrt(radiusSq);
        return Double.isFinite(radius) ? radius : 0.0;
    }

    private static double determinant3(double a, double b, double c,
                                      double d, double e, double f,
                                      double g, double h, double i) {
        return a * (e * i - f * h) - b * (d * i - f * g) + c * (d * h - e * g);
    }

    private static double pathLength(double[] px, double[] pz, int from, int to) {
        double length = 0.0;
        for (int i = from; i < to; i++) {
            length += Math.hypot(px[i + 1] - px[i], pz[i + 1] - pz[i]);
        }
        return length;
    }
}
