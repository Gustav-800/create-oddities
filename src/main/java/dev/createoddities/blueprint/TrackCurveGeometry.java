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
 * Create-compatible geometry for planned horizontal curves.
 *
 * <p>The actual curve math is Create's own {@link BezierConnection}: endpoints
 * plus unit tangent axes pointing from each endpoint into the curve. Handle
 * length, curve length, equivalent radius and required track items are all
 * computed by Create, exactly like in-world curve placement. The extra checks
 * mirror the basic rules of {@code TrackPlacement.tryConnect}: both ends share
 * one height, the tangents must converge (or be an offset S-curve with enough
 * lead-in), and the turn size must not be below Create's minimum (7 blocks for
 * a quarter turn, 3.25 otherwise). We do not reproduce Create's automatic end
 * trimming; the planned endpoints are the selected straight-track nodes.</p>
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

    public static Info analyze(TrackPlan.PlanCurve curve, TrackPlan.PlanNode from, TrackPlan.PlanNode to) {
        if (curve == null || from == null || to == null) {
            return Info.invalid("ref");
        }
        return analyzePoints(from.x, from.y, from.z, curve.a1x, curve.a1z,
                to.x, to.y, to.z, curve.a2x, curve.a2z);
    }

    /**
     * Validates the horizontal curve defined by two endpoints and their unit
     * tangent axes (pointing from each endpoint into the curve).
     */
    public static Info analyzePoints(double ax, double ay, double az, double a1x, double a1z,
                                     double bx, double by, double bz, double a2x, double a2z) {
        if (!Double.isFinite(ax) || !Double.isFinite(ay) || !Double.isFinite(az)
                || !Double.isFinite(bx) || !Double.isFinite(by) || !Double.isFinite(bz)
                || !Double.isFinite(a1x) || !Double.isFinite(a1z)
                || !Double.isFinite(a2x) || !Double.isFinite(a2z)) {
            return Info.invalid("invalid");
        }
        if (Math.abs(ay - by) > 1.0E-6) {
            return Info.invalid("curve_unequal_height");
        }
        double len1 = Math.hypot(a1x, a1z);
        double len2 = Math.hypot(a2x, a2z);
        if (len1 < 1.0E-9 || len2 < 1.0E-9) {
            return Info.invalid("invalid");
        }
        double d1x = a1x / len1;
        double d1z = a1z / len1;
        double d2x = a2x / len2;
        double d2z = a2z / len2;
        double dx = bx - ax;
        double dz = bz - az;
        if (Math.hypot(dx, dz) < 1.0E-9) {
            return Info.invalid("zero_length");
        }
        double cross = d1x * d2z - d1z * d2x;
        double dot = d1x * d2x + d1z * d2z;
        if (Math.abs(cross) < 1.0E-6) {
            // Parallel lines: the axes must point in opposite directions (S-curve).
            if (dot > 0.0) {
                return Info.invalid("curve_invalid");
            }
            double offset = Math.abs(dx * d1z - dz * d1x);
            if (offset < 1.0E-6) {
                return Info.invalid("curve_straight");
            }
            double along = dx * d1x + dz * d1z;
            double target = offset <= 1.0 ? 3.0 : offset * 2.0;
            if (along < -1.0E-6 || along + 1.0E-6 < target) {
                return Info.invalid("curve_too_sharp");
            }
        } else {
            double t = (dx * d2z - dz * d2x) / cross;
            double s = (dx * d1z - dz * d1x) / cross;
            if (t <= 1.0E-6 || s <= 1.0E-6) {
                return Info.invalid("curve_too_sharp");
            }
            double turnSize = Math.min(t, s);
            double angle = Math.abs(Math.atan2(cross, dot));
            boolean ninety = Math.abs(angle - Math.PI * 0.5) < Math.toRadians(1.0);
            double minTurn = ninety ? 7.0 : 3.25;
            if (turnSize + 1.0E-6 < minTurn) {
                return Info.invalid("curve_too_sharp");
            }
        }
        try {
            BezierConnection connection = build(ax, ay, az, d1x, d1z, bx, by, bz, d2x, d2z);
            double length = connection.getLength();
            double radius = connection.getRadius();
            double handle = connection.getHandleLength();
            if (!Double.isFinite(length) || length <= 0.0 || !Double.isFinite(radius) || radius <= 0.0
                    || !Double.isFinite(handle) || handle <= 0.0) {
                return Info.invalid("curve_invalid");
            }
            int cost = Math.max(1, (connection.getSegmentCount() + 1) / 2);
            return new Info(true, null, length, radius, cost);
        } catch (Throwable throwable) {
            return Info.invalid("curve_invalid");
        }
    }

    public static BezierConnection connection(TrackPlan.PlanCurve curve, TrackPlan.PlanNode from, TrackPlan.PlanNode to) {
        if (curve == null || from == null || to == null) {
            return null;
        }
        return build(from.x, from.y, from.z, curve.a1x, curve.a1z,
                to.x, to.y, to.z, curve.a2x, curve.a2z);
    }

    /** Builds Create's BezierConnection for two endpoints and unit tangent axes. */
    public static BezierConnection build(double ax, double ay, double az, double a1x, double a1z,
                                         double bx, double by, double bz, double a2x, double a2z) {
        double len1 = Math.hypot(a1x, a1z);
        double len2 = Math.hypot(a2x, a2z);
        if (len1 < 1.0E-9 || len2 < 1.0E-9) {
            throw new IllegalArgumentException("zero tangent");
        }
        Vec3 start = new Vec3(ax, ay, az);
        Vec3 end = new Vec3(bx, by, bz);
        Vec3 axis1 = new Vec3(a1x / len1, 0.0, a1z / len1);
        Vec3 axis2 = new Vec3(a2x / len2, 0.0, a2z / len2);
        Vec3 up = new Vec3(0.0, 1.0, 0.0);
        // Geometry-only connection: the track material is never read by length/radius/
        // position/sampling, and passing it as null keeps this usable without a
        // bootstrapped registry (unit tests).
        return new BezierConnection(
                Couple.create(BlockPos.containing(ax, ay, az), BlockPos.containing(bx, by, bz)),
                Couple.create(start, end),
                Couple.create(axis1, axis2),
                Couple.create(up, up),
                true, false, curveMaterial());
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
}
