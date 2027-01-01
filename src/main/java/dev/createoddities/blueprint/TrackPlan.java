package dev.createoddities.blueprint;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Pure geometry/logic model of a blueprint's planned track segments.
 *
 * <p>Nodes are placed at block centres (x/z = block + 0.5) and carry a Y
 * height. A straight segment must run along one of 16 horizontal directions:
 * 8 ordinary Create directions (4 cardinal + 4 diagonal, step length 1 or
 * sqrt(2)) interleaved clockwise with 8 directed 2:1 long-track directions
 * (step (2,1) and its rotations, step length sqrt(5)). Y is locked equal on
 * both ends because horizontal straight lines are planned with this tool.
 * (Curves and ramps are separate tools/milestones.)</p>
 */
public final class TrackPlan {
    public static final int MAX_NODES = 1024;
    public static final int MAX_SEGMENTS = 2048;
    public static final int MAX_CURVES = 1024;
    public static final String ERROR_PREFIX = "screen.create_oddities.track_planning_blueprint.err.";

    /**
     * One of the 16 directed horizontal directions, clockwise from east.
     * {@code abbreviation} is a compact 16-point compass label used on the UI
     * buttons; {@code longTrack} selects the 2:1 long-track block type.
     */
    public record Direction(String abbreviation, int stepX, int stepZ, boolean longTrack) {
        public double stepLength() {
            return Math.sqrt((double) stepX * stepX + (double) stepZ * stepZ);
        }
    }

    /**
     * E, ESE(long), SE, SSE(long), S, SSW(long), SW, WSW(long), W, WNW(long),
     * NW, NNW(long), N, NNE(long), NE, ENE(long).
     */
    public static final List<Direction> DIRECTIONS = List.of(
            new Direction("E", 1, 0, false),
            new Direction("ESE", 2, 1, true),
            new Direction("SE", 1, 1, false),
            new Direction("SSE", 1, 2, true),
            new Direction("S", 0, 1, false),
            new Direction("SSW", -1, 2, true),
            new Direction("SW", -1, 1, false),
            new Direction("WSW", -2, 1, true),
            new Direction("W", -1, 0, false),
            new Direction("WNW", -2, -1, true),
            new Direction("NW", -1, -1, false),
            new Direction("NNW", -1, -2, true),
            new Direction("N", 0, -1, false),
            new Direction("NNE", 1, -2, true),
            new Direction("NE", 1, -1, false),
            new Direction("ENE", 2, -1, true));

    public static final class PlanNode {
        public final UUID id;
        public double x;
        public double y;
        public double z;

        public PlanNode(UUID id, double x, double y, double z) {
            this.id = id;
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }

    public static final class PlanSegment {
        public final UUID id;
        public final UUID from;
        public final UUID to;

        public PlanSegment(UUID id, UUID from, UUID to) {
            this.id = id;
            this.from = from;
            this.to = to;
        }
    }

    /**
     * Horizontal Bezier curve between two straight-track nodes. The axes are
     * unit tangent vectors pointing from each endpoint into the curve:
     * {@code (a1x,a1z)} at {@code from}, {@code (a2x,a2z)} at {@code to}.
     */
    public static final class PlanCurve {
        public final UUID id;
        public final UUID from;
        public final UUID to;
        public double a1x;
        public double a1z;
        public double a2x;
        public double a2z;

        public PlanCurve(UUID id, UUID from, UUID to, double a1x, double a1z, double a2x, double a2z) {
            this.id = id;
            this.from = from;
            this.to = to;
            this.a1x = a1x;
            this.a1z = a1z;
            this.a2x = a2x;
            this.a2z = a2z;
        }
    }

    /**
     * Result of checking one segment against the 16-direction horizontal grid.
     * {@code error} is a short token (translated through {@link #errorKey}), or
     * null when valid.
     */
    public record SegmentGeometry(boolean valid, String error, int directionIndex, int steps,
                                  boolean longTrack, double length, double dx, double dz) {
        static SegmentGeometry invalid(String error) {
            return new SegmentGeometry(false, error, -1, 0, false, 0.0, 0.0, 0.0);
        }
    }

    public record CostEstimate(int normalBlocks, int longBlocks, int invalidSegments) {
        public int totalBlocks() {
            return normalBlocks + longBlocks;
        }
    }

    public final List<PlanNode> nodes = new ArrayList<>();
    public final List<PlanSegment> segments = new ArrayList<>();
    public final List<PlanCurve> curves = new ArrayList<>();

    public PlanNode findNode(UUID id) {
        if (id == null) {
            return null;
        }
        for (PlanNode node : nodes) {
            if (id.equals(node.id)) {
                return node;
            }
        }
        return null;
    }

    public PlanSegment findSegment(UUID id) {
        if (id == null) {
            return null;
        }
        for (PlanSegment segment : segments) {
            if (id.equals(segment.id)) {
                return segment;
            }
        }
        return null;
    }

    public PlanNode addNode(double x, double y, double z) {
        PlanNode node = new PlanNode(UUID.randomUUID(), x, y, z);
        nodes.add(node);
        return node;
    }

    public PlanSegment connect(UUID from, UUID to) {
        PlanSegment segment = new PlanSegment(UUID.randomUUID(), from, to);
        segments.add(segment);
        return segment;
    }

    public boolean removeSegment(UUID id) {
        return segments.removeIf(segment -> segment.id.equals(id));
    }

    public PlanCurve addCurve(UUID from, UUID to, double a1x, double a1z, double a2x, double a2z) {
        PlanCurve curve = new PlanCurve(UUID.randomUUID(), from, to, a1x, a1z, a2x, a2z);
        curves.add(curve);
        return curve;
    }

    public PlanCurve findCurve(UUID id) {
        if (id == null) {
            return null;
        }
        for (PlanCurve curve : curves) {
            if (id.equals(curve.id)) {
                return curve;
            }
        }
        return null;
    }

    public boolean removeCurve(UUID id) {
        return id != null && curves.removeIf(curve -> id.equals(curve.id));
    }

    /** Removes a node together with every segment attached to it. */
    public int removeNode(UUID id) {
        if (id == null) {
            return 0;
        }
        int removed = 0;
        for (int i = segments.size() - 1; i >= 0; i--) {
            PlanSegment segment = segments.get(i);
            if (id.equals(segment.from) || id.equals(segment.to)) {
                segments.remove(i);
                removed++;
            }
        }
        for (int i = curves.size() - 1; i >= 0; i--) {
            PlanCurve curve = curves.get(i);
            if (id.equals(curve.from) || id.equals(curve.to)) {
                curves.remove(i);
                removed++;
            }
        }
        if (nodes.removeIf(node -> id.equals(node.id))) {
            removed++;
        }
        return removed;
    }

    /** Removes nodes that are no longer referenced by any segment. */
    public int pruneOrphanNodes() {
        Set<UUID> used = new HashSet<>();
        for (PlanSegment segment : segments) {
            used.add(segment.from);
            used.add(segment.to);
        }
        for (PlanCurve curve : curves) {
            used.add(curve.from);
            used.add(curve.to);
        }
        int before = nodes.size();
        nodes.removeIf(node -> !used.contains(node.id));
        return before - nodes.size();
    }

    public boolean hasDuplicateSegment(UUID from, UUID to) {
        for (PlanSegment segment : segments) {
            if ((segment.from.equals(from) && segment.to.equals(to))
                    || (segment.from.equals(to) && segment.to.equals(from))) {
                return true;
            }
        }
        return false;
    }

    public TrackPlan copy() {
        TrackPlan copy = new TrackPlan();
        for (PlanNode node : nodes) {
            copy.nodes.add(new PlanNode(node.id, node.x, node.y, node.z));
        }
        for (PlanSegment segment : segments) {
            copy.segments.add(new PlanSegment(segment.id, segment.from, segment.to));
        }
        for (PlanCurve curve : curves) {
            copy.curves.add(new PlanCurve(curve.id, curve.from, curve.to,
                    curve.a1x, curve.a1z, curve.a2x, curve.a2z));
        }
        return copy;
    }

    public void replaceWith(TrackPlan other) {
        nodes.clear();
        segments.clear();
        curves.clear();
        if (other == null) {
            return;
        }
        for (PlanNode node : other.nodes) {
            nodes.add(new PlanNode(node.id, node.x, node.y, node.z));
        }
        for (PlanSegment segment : other.segments) {
            segments.add(new PlanSegment(segment.id, segment.from, segment.to));
        }
        for (PlanCurve curve : other.curves) {
            curves.add(new PlanCurve(curve.id, curve.from, curve.to,
                    curve.a1x, curve.a1z, curve.a2x, curve.a2z));
        }
    }

    public CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        ListTag nodeList = new ListTag();
        for (PlanNode node : nodes) {
            CompoundTag entry = new CompoundTag();
            entry.putUUID("id", node.id);
            entry.putDouble("x", node.x);
            entry.putDouble("y", node.y);
            entry.putDouble("z", node.z);
            nodeList.add(entry);
        }
        tag.put("nodes", nodeList);
        ListTag segmentList = new ListTag();
        for (PlanSegment segment : segments) {
            CompoundTag entry = new CompoundTag();
            entry.putUUID("id", segment.id);
            entry.putUUID("from", segment.from);
            entry.putUUID("to", segment.to);
            segmentList.add(entry);
        }
        tag.put("segments", segmentList);
        ListTag curveList = new ListTag();
        for (PlanCurve curve : curves) {
            CompoundTag entry = new CompoundTag();
            entry.putUUID("id", curve.id);
            entry.putUUID("from", curve.from);
            entry.putUUID("to", curve.to);
            entry.putDouble("a1x", curve.a1x);
            entry.putDouble("a1z", curve.a1z);
            entry.putDouble("a2x", curve.a2x);
            entry.putDouble("a2z", curve.a2z);
            curveList.add(entry);
        }
        tag.put("curves", curveList);
        return tag;
    }

    public static TrackPlan fromTag(CompoundTag tag) {
        TrackPlan plan = new TrackPlan();
        if (tag == null || tag.isEmpty()) {
            return plan;
        }
        ListTag nodeList = tag.getList("nodes", Tag.TAG_COMPOUND);
        for (int i = 0; i < nodeList.size(); i++) {
            CompoundTag entry = nodeList.getCompound(i);
            if (entry.hasUUID("id")) {
                plan.nodes.add(new PlanNode(entry.getUUID("id"), entry.getDouble("x"),
                        entry.getDouble("y"), entry.getDouble("z")));
            }
        }
        ListTag segmentList = tag.getList("segments", Tag.TAG_COMPOUND);
        for (int i = 0; i < segmentList.size(); i++) {
            CompoundTag entry = segmentList.getCompound(i);
            if (entry.hasUUID("id") && entry.hasUUID("from") && entry.hasUUID("to")) {
                plan.segments.add(new PlanSegment(entry.getUUID("id"), entry.getUUID("from"),
                        entry.getUUID("to")));
            }
        }
        ListTag curveList = tag.getList("curves", Tag.TAG_COMPOUND);
        for (int i = 0; i < curveList.size(); i++) {
            CompoundTag entry = curveList.getCompound(i);
            if (entry.hasUUID("id") && entry.hasUUID("from") && entry.hasUUID("to")) {
                plan.curves.add(new PlanCurve(entry.getUUID("id"), entry.getUUID("from"),
                        entry.getUUID("to"), entry.getDouble("a1x"), entry.getDouble("a1z"),
                        entry.getDouble("a2x"), entry.getDouble("a2z")));
            }
        }
        return plan;
    }

    public static String errorKey(String token) {
        return ERROR_PREFIX + token;
    }

    public static boolean isBlockCenter(double value) {
        if (!Double.isFinite(value)) {
            return false;
        }
        double fraction = value - Math.floor(value);
        return Math.abs(fraction - 0.5) < 1.0E-6;
    }

    public SegmentGeometry analyze(PlanSegment segment) {
        if (segment == null) {
            return SegmentGeometry.invalid("ref");
        }
        return analyze(segment.from, segment.to);
    }

    public SegmentGeometry analyze(UUID fromId, UUID toId) {
        PlanNode from = findNode(fromId);
        PlanNode to = findNode(toId);
        if (from == null || to == null) {
            return SegmentGeometry.invalid("ref");
        }
        return analyzePoints(from.x, from.y, from.z, to.x, to.y, to.z);
    }

    public static SegmentGeometry analyzePoints(double ax, double ay, double az,
                                                double bx, double by, double bz) {
        if (!Double.isFinite(ax) || !Double.isFinite(ay) || !Double.isFinite(az)
                || !Double.isFinite(bx) || !Double.isFinite(by) || !Double.isFinite(bz)) {
            return SegmentGeometry.invalid("invalid");
        }
        if (Math.abs(by - ay) > 1.0E-6) {
            return SegmentGeometry.invalid("unequal_height");
        }
        double dx = bx - ax;
        double dz = bz - az;
        if (Math.abs(dx) < 1.0E-9 && Math.abs(dz) < 1.0E-9) {
            return SegmentGeometry.invalid("zero_length");
        }
        for (int i = 0; i < DIRECTIONS.size(); i++) {
            Direction dir = DIRECTIONS.get(i);
            double n;
            if (dir.stepX != 0) {
                n = dx / dir.stepX;
            } else {
                if (Math.abs(dx) > 1.0E-6) {
                    continue;
                }
                n = dz / dir.stepZ;
            }
            if (!Double.isFinite(n)) {
                continue;
            }
            double rounded = Math.rint(n);
            if (rounded < 1.0 || Math.abs(n - rounded) > 1.0E-6) {
                continue;
            }
            if (Math.abs(dx - dir.stepX * rounded) > 1.0E-6
                    || Math.abs(dz - dir.stepZ * rounded) > 1.0E-6) {
                continue;
            }
            int steps = (int) rounded;
            return new SegmentGeometry(true, null, i, steps, dir.longTrack,
                    rounded * dir.stepLength(), dx, dz);
        }
        return SegmentGeometry.invalid("not_direction");
    }

    /**
     * Block positions that must be filled for this segment. Following the same
     * convention as Create's track chain (and our wrench batch removal), the
     * start node's block is the existing/starting block and the returned list
     * contains the {@code steps} blocks from just after the start through the
     * end node block, in walking order.
     */
    public static List<int[]> blockPositions(PlanNode from, SegmentGeometry geometry) {
        List<int[]> result = new ArrayList<>();
        if (from == null || geometry == null || !geometry.valid()) {
            return result;
        }
        Direction dir = DIRECTIONS.get(geometry.directionIndex());
        int steps = geometry.steps();
        for (int i = 0; i < steps; i++) {
            double x = from.x + dir.stepX * (i + 0.5);
            double z = from.z + dir.stepZ * (i + 0.5);
            result.add(new int[]{(int) Math.floor(x), (int) Math.floor(z)});
        }
        return result;
    }

    /**
     * Estimated track items for the whole plan. Create's straight placement
     * fills every block from the start node block through the end node block
     * (inclusive), so each segment contributes steps + 1 blocks; blocks of
     * shared nodes are counted only once across the plan.
     */
    public CostEstimate cost() {
        int normal = 0;
        int longBlocks = 0;
        int invalid = 0;
        Set<Long> counted = new HashSet<>();
        for (PlanSegment segment : segments) {
            SegmentGeometry geometry = analyze(segment);
            PlanNode from = findNode(segment.from);
            if (!geometry.valid() || from == null) {
                invalid++;
                continue;
            }
            // The start node's own block, then every block after it through the end block.
            List<int[]> blocks = new ArrayList<>(geometry.steps() + 1);
            blocks.add(new int[]{(int) Math.floor(from.x), (int) Math.floor(from.z)});
            blocks.addAll(blockPositions(from, geometry));
            for (int[] block : blocks) {
                long key = ((long) block[0] << 32) ^ (block[1] & 0xFFFFFFFFL);
                if (counted.add(key)) {
                    if (geometry.longTrack()) {
                        longBlocks++;
                    } else {
                        normal++;
                    }
                }
            }
        }
        return new CostEstimate(normal, longBlocks, invalid);
    }

    /** Adds the curve track blocks (normal track items) and invalid curve count to a straight-only estimate. */
    public CostEstimate costWithCurves(int curveNormalBlocks, int invalidCurves) {
        CostEstimate base = cost();
        return new CostEstimate(base.normalBlocks() + curveNormalBlocks, base.longBlocks(),
                base.invalidSegments() + invalidCurves);
    }

    /**
     * Checks structural/geometry validity and returns a short error token, or
     * null when the plan is structurally valid. Survey/range checks and the
     * Create Bezier geometry checks are world/tool specific and are performed
     * by the caller through TrackCurveGeometry.
     */
    public String firstErrorToken() {
        if (nodes.size() > MAX_NODES || segments.size() > MAX_SEGMENTS || curves.size() > MAX_CURVES) {
            return "limit";
        }
        Set<UUID> straightNodes = new HashSet<>();
        for (PlanSegment segment : segments) {
            straightNodes.add(segment.from);
            straightNodes.add(segment.to);
        }
        Set<UUID> curveNodes = new HashSet<>();
        for (PlanCurve curve : curves) {
            curveNodes.add(curve.from);
            curveNodes.add(curve.to);
        }
        Set<UUID> nodeIds = new HashSet<>();
        for (PlanNode node : nodes) {
            if (node.id == null || !nodeIds.add(node.id)) {
                return "invalid";
            }
            if (!Double.isFinite(node.x) || !Double.isFinite(node.y) || !Double.isFinite(node.z)
                    || node.y < -2048.0 || node.y > 4096.0) {
                return "height";
            }
            // Straight segments live on block centres. Curve-only endpoints may sit
            // on an existing Create rail node (integer coordinate along the line).
            // Nodes attached to any straight/curve may sit on an existing rail
            // node lattice (e.g. integer along an aligned straight). Only truly
            // free, unreferenced nodes are still required to be block centres.
            if (!straightNodes.contains(node.id) && !curveNodes.contains(node.id)
                    && (!isBlockCenter(node.x) || !isBlockCenter(node.z))) {
                return "grid";
            }
        }
        Set<UUID> allIds = new HashSet<>();
        for (PlanSegment segment : segments) {
            if (segment.id == null || !allIds.add(segment.id) || segment.from == null || segment.to == null) {
                return "invalid";
            }
            SegmentGeometry geometry = analyze(segment);
            if (!geometry.valid()) {
                return geometry.error();
            }
        }
        for (PlanCurve curve : curves) {
            if (curve.id == null || !allIds.add(curve.id) || curve.from == null || curve.to == null) {
                return "invalid";
            }
            PlanNode from = findNode(curve.from);
            PlanNode to = findNode(curve.to);
            if (from == null || to == null) {
                return "ref";
            }
            if (curve.from.equals(curve.to)) {
                return "zero_length";
            }
            if (Math.abs(from.y - to.y) > 1.0E-6) {
                return "curve_unequal_height";
            }
            if (!isUnitAxis(curve.a1x, curve.a1z) || !isUnitAxis(curve.a2x, curve.a2z)) {
                return "invalid";
            }
            if (!tangentMatchesAttachedStraight(from.id, curve.a1x, curve.a1z)
                    || !tangentMatchesAttachedStraight(to.id, curve.a2x, curve.a2z)) {
                return "curve_tangent";
            }
        }
        return null;
    }

    private static boolean isUnitAxis(double x, double z) {
        if (!Double.isFinite(x) || !Double.isFinite(z)) {
            return false;
        }
        double length = Math.hypot(x, z);
        return Math.abs(length - 1.0) < 1.0E-3;
    }

    /**
     * When a curve endpoint is shared with planned straight segments, its
     * tangent must still be parallel to at least one of them. Curve-only nodes
     * (anchored to a world track) have no planned straight and pass freely.
     */
    private boolean tangentMatchesAttachedStraight(UUID nodeId, double axisX, double axisZ) {
        boolean hasStraight = false;
        for (PlanSegment segment : segments) {
            if (!nodeId.equals(segment.from) && !nodeId.equals(segment.to)) {
                continue;
            }
            SegmentGeometry geometry = analyze(segment);
            if (!geometry.valid()) {
                continue;
            }
            hasStraight = true;
            double length = geometry.length();
            if (length < 1.0E-9) {
                continue;
            }
            double dx = geometry.dx() / length;
            double dz = geometry.dz() / length;
            if (Math.abs(axisX * dz - axisZ * dx) < 1.0E-6) {
                return true;
            }
        }
        return !hasStraight;
    }
}
