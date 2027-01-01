package dev.createoddities.client.blueprint;

import com.simibubi.create.CreateClient;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNode;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;
import com.simibubi.create.content.trains.track.BezierConnection;
import dev.createoddities.blueprint.TrackPlan;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Read-only snapshot of the current dimension's Create track network for the
 * blueprint map: sampled polylines for drawing plus every track node of
 * aligned straight tracks as snappable points. Captured from the client's
 * {@code CreateClient.RAILWAYS} graph whenever its version or the client
 * level changes.
 */
public final class ClientRailMapData {
    private static final ClientRailMapData EMPTY = new ClientRailMapData(List.of(), List.of(), List.of());

    public record Polyline(List<Vec3> points) {
    }

    public record SnapPoint(double x, double y, double z) {
    }

    /**
     * A straight-track block usable as a curve endpoint. The axis is the raw
     * Create lattice axis vector (cardinal length 1, diagonal sqrt(2), long sqrt(5)).
     */
    public record LineSnap(double x, double y, double z, double axisX, double axisZ) {
    }

    private final List<Polyline> polylines;
    private final List<SnapPoint> snapPoints;
    private final List<LineSnap> lineSnaps;

    private ClientRailMapData(List<Polyline> polylines, List<SnapPoint> snapPoints, List<LineSnap> lineSnaps) {
        this.polylines = polylines;
        this.snapPoints = snapPoints;
        this.lineSnaps = lineSnaps;
    }

    public static ClientRailMapData empty() {
        return EMPTY;
    }

    public List<Polyline> polylines() {
        return polylines;
    }

    public List<SnapPoint> snapPoints() {
        return snapPoints;
    }

    public List<LineSnap> lineSnaps() {
        return lineSnaps;
    }

    public static ClientRailMapData capture(ClientLevel level) {
        if (level == null || CreateClient.RAILWAYS == null || CreateClient.RAILWAYS.trackNetworks == null) {
            return EMPTY;
        }
        List<Polyline> lines = new ArrayList<>();
        List<SnapPoint> snaps = new ArrayList<>();
        List<LineSnap> lineSnaps = new ArrayList<>();
        Set<Long> snapKeys = new HashSet<>();
        try {
            for (TrackGraph graph : CreateClient.RAILWAYS.trackNetworks.values()) {
                for (TrackNodeLocation location : graph.getNodes()) {
                    if (!level.dimension().equals(location.dimension)) {
                        continue;
                    }
                    TrackNode node = graph.locateNode(location);
                    if (node == null) {
                        continue;
                    }
                    Vec3 start = node.getLocation().getLocation();
                    int hash = node.hashCode();
                    Map<TrackNode, TrackEdge> connections = graph.getConnectionsFrom(node);
                    if (connections == null) {
                        continue;
                    }
                    for (Map.Entry<TrackNode, TrackEdge> entry : connections.entrySet()) {
                        TrackNode other = entry.getKey();
                        if (other == null || other.hashCode() > hash) {
                            continue;
                        }
                        TrackEdge edge = entry.getValue();
                        if (edge == null || edge.isInterDimensional()) {
                            continue;
                        }
                        Vec3 end = other.getLocation().getLocation();
                        BezierConnection turn = edge.getTurn();
                        if (turn != null) {
                            int steps = 8;
                            try {
                                double length = turn.getLength();
                                steps = Math.max(6, Math.min(96, (int) Math.ceil(length * 2.0)));
                            } catch (Throwable ignored) {
                            }
                            List<Vec3> points = new ArrayList<>(steps + 1);
                            for (int i = 0; i <= steps; i++) {
                                try {
                                    Vec3 point = turn.getPosition(i / (double) steps);
                                    if (point != null) {
                                        points.add(point);
                                    }
                                } catch (Throwable ignored) {
                                }
                            }
                            if (points.size() >= 2) {
                                lines.add(new Polyline(List.copyOf(points)));
                            }
                            // Curve endpoints are valid track nodes and remain snappable.
                            addSnapPoint(snaps, snapKeys, start);
                            addSnapPoint(snaps, snapKeys, end);
                            continue;
                        }
                        TrackPlan.SegmentGeometry geometry = TrackPlan.analyzePoints(
                                start.x, 0.0, start.z, end.x, 0.0, end.z);
                        if (geometry.valid()) {
                            TrackPlan.Direction dir = TrackPlan.DIRECTIONS.get(geometry.directionIndex());
                            int steps = geometry.steps();
                            List<Vec3> points = new ArrayList<>(steps + 1);
                            for (int i = 0; i <= steps; i++) {
                                double fraction = steps == 0 ? 0.0 : i / (double) steps;
                                double y = start.y + (end.y - start.y) * fraction;
                                Vec3 point;
                                if (i == steps) {
                                    point = new Vec3(end.x, end.y, end.z);
                                } else {
                                    point = new Vec3(start.x + dir.stepX() * i, y,
                                            start.z + dir.stepZ() * i);
                                }
                                points.add(point);
                                addSnapPoint(snaps, snapKeys, point);
                            }
                            if (points.size() >= 2) {
                                lines.add(new Polyline(List.copyOf(points)));
                            }
                            // Snap points are track-block centres (midway between two
                            // consecutive graph lattice points); the axis stays Create's
                            // raw lattice vector for the placement algorithm.
                            double axisX = dir.stepX();
                            double axisZ = dir.stepZ();
                            for (int k = 0; k + 1 < points.size(); k++) {
                                Vec3 a = points.get(k);
                                Vec3 b = points.get(k + 1);
                                lineSnaps.add(new LineSnap((a.x + b.x) * 0.5, (a.y + b.y) * 0.5,
                                        (a.z + b.z) * 0.5, axisX, axisZ));
                            }
                        } else {
                            // Sloped/unsupported straight edge: draw it, keep only its endpoints snappable.
                            if (!start.equals(end)) {
                                lines.add(new Polyline(List.of(start, end)));
                            }
                            addSnapPoint(snaps, snapKeys, start);
                            addSnapPoint(snaps, snapKeys, end);
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
            return new ClientRailMapData(List.copyOf(lines), List.copyOf(snaps), List.copyOf(lineSnaps));
        }
        return new ClientRailMapData(List.copyOf(lines), List.copyOf(snaps), List.copyOf(lineSnaps));
    }

    private static void addSnapPoint(List<SnapPoint> snaps, Set<Long> keys, Vec3 point) {
        if (point == null || !Double.isFinite(point.x) || !Double.isFinite(point.y) || !Double.isFinite(point.z)) {
            return;
        }
        long bx = (long) Math.floor(point.x);
        long bz = (long) Math.floor(point.z);
        long key = (bx << 32) ^ (bz & 0xFFFFFFFFL);
        if (keys.add(key)) {
            snaps.add(new SnapPoint(point.x, point.y, point.z));
        }
    }
}
