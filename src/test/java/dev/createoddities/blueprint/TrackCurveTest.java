package dev.createoddities.blueprint;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class TrackCurveTest {
    private static final double EPS = 1.0E-6;

    private static TrackPlan planWithStraightAndCurve() {
        TrackPlan plan = new TrackPlan();
        TrackPlan.PlanNode a = plan.addNode(0.5, 64.0, 0.5);
        TrackPlan.PlanNode b = plan.addNode(10.5, 64.0, 0.5);
        plan.connect(a.id, b.id); // E straight, 10 blocks
        TrackPlan.PlanNode c = plan.addNode(20.0, 64.0, 10.5); // existing-rail style node (not a block centre)
        plan.addCurve(b.id, c.id, 1.0, 0.0, 0.0, -1.0);
        return plan;
    }

    @Test
    void curveWithCurveOnlyNodeIsStructurallyValid() {
        TrackPlan plan = planWithStraightAndCurve();
        assertEquals(1, plan.curves.size());
        assertNull(plan.firstErrorToken());
    }

    @Test
    void curveSurvivesNbtRoundTrip() {
        TrackPlan plan = planWithStraightAndCurve();
        TrackPlan loaded = TrackPlan.fromTag(plan.toTag());
        assertEquals(1, loaded.curves.size());
        assertEquals(3, loaded.nodes.size());
        TrackPlan.PlanCurve curve = loaded.curves.get(0);
        assertEquals(1.0, curve.a1x, EPS);
        assertEquals(0.0, curve.a1z, EPS);
        assertEquals(0.0, curve.a2x, EPS);
        assertEquals(-1.0, curve.a2z, EPS);
        assertEquals(plan.curves.get(0).from, curve.from);
        assertNull(loaded.firstErrorToken());
    }

    @Test
    void copyAndReplaceKeepCurves() {
        TrackPlan plan = planWithStraightAndCurve();
        TrackPlan copy = plan.copy();
        assertEquals(1, copy.curves.size());
        copy.curves.get(0).a1x = 0.0;
        assertEquals(1.0, plan.curves.get(0).a1x, EPS);
        TrackPlan target = new TrackPlan();
        target.replaceWith(plan);
        assertEquals(1, target.curves.size());
        assertEquals(3, target.nodes.size());
    }

    @Test
    void deletingCurveOrSharedNodeRemovesTheRightParts() {
        TrackPlan plan = planWithStraightAndCurve();
        UUID curveId = plan.curves.get(0).id;
        assertTrue(plan.removeCurve(curveId));
        assertEquals(0, plan.curves.size());
        plan.pruneOrphanNodes();
        assertEquals(2, plan.nodes.size()); // curve-only node is pruned, straight nodes stay

        TrackPlan plan2 = planWithStraightAndCurve();
        UUID shared = plan2.curves.get(0).from;
        plan2.removeNode(shared);
        plan2.pruneOrphanNodes();
        assertEquals(0, plan2.curves.size());
        assertEquals(0, plan2.segments.size());
        assertEquals(0, plan2.nodes.size()); // both remaining nodes are unused after the shared node is removed
    }

    @Test
    void changingStraightDirectionBreaksCurveTangency() {
        TrackPlan plan = new TrackPlan();
        TrackPlan.PlanNode a = plan.addNode(0.5, 64.0, 0.5);
        TrackPlan.PlanNode b = plan.addNode(2.5, 64.0, 0.5);
        plan.connect(a.id, b.id);
        TrackPlan.PlanNode c = plan.addNode(5.0, 64.0, 5.5);
        plan.addCurve(b.id, c.id, 0.0, 1.0, 0.0, 1.0);
        assertEquals("curve_tangent", plan.firstErrorToken());
    }

    @Test
    void straightMayStartAtCurveEndpointAndKeepTangentParallel() {
        TrackPlan plan = planWithStraightAndCurve();
        TrackPlan.PlanCurve curve = plan.curves.get(0);
        TrackPlan.PlanNode anchor = plan.findNode(curve.to); // (20.0, 64, 10.5), tangent axis vertical at the end
        TrackPlan.PlanNode south = plan.addNode(20.0, 64.0, 12.5);
        plan.connect(anchor.id, south.id); // S along the curve endpoint's tangent axis
        assertNull(plan.firstErrorToken());
        assertTrue(plan.analyze(plan.segments.get(1)).valid());

        TrackPlan bad = planWithStraightAndCurve();
        TrackPlan.PlanCurve badCurve = bad.curves.get(0);
        TrackPlan.PlanNode badAnchor = bad.findNode(badCurve.to);
        TrackPlan.PlanNode east = bad.addNode(22.0, 64.0, 10.5);
        bad.connect(badAnchor.id, east.id); // E, perpendicular to the curve endpoint's vertical tangent
        assertEquals("curve_tangent", bad.firstErrorToken());
        TrackPlan.PlanSegment badSegment = bad.segments.get(bad.segments.size() - 1);
        assertTrue(bad.analyze(badSegment).valid()); // straight geometry itself is fine; only tangency breaks
    }

    @Test
    void createBezierQuarterTurnIsValid() {
        TrackCurveGeometry.Info info = TrackCurveGeometry.analyzePoints(
                10.5, 64.0, 0.5, 1.0, 0.0,
                20.0, 64.0, 10.5, 0.0, -1.0);
        assertTrue(info.valid(), () -> "unexpected error " + info.error());
        assertTrue(info.length() > 10.0);
        assertTrue(Double.isFinite(info.radius()) && info.radius() > 0.0);
        assertTrue(info.trackCost() >= 1);
        TrackCurveGeometry.Info same = TrackCurveGeometry.analyze(
                planWithStraightAndCurve().curves.get(0),
                planWithStraightAndCurve().nodes.get(1), planWithStraightAndCurve().nodes.get(2));
        assertTrue(same.valid());
    }

    @Test
    void createBezierEndpointsAndSampleAreCorrect() {
        double ax = 10.5, ay = 64.0, az = 0.5, bx = 20.0, by = 64.0, bz = 10.5;
        var connection = TrackCurveGeometry.build(ax, ay, az, 1.0, 0.0, bx, by, bz, 0.0, -1.0);
        List<Vec3> points = TrackCurveGeometry.sample(connection, 64);
        assertTrue(points.size() >= 8);
        Vec3 first = points.get(0);
        Vec3 last = points.get(points.size() - 1);
        assertEquals(ax, first.x, EPS);
        assertEquals(az, first.z, EPS);
        assertEquals(bx, last.x, EPS);
        assertEquals(bz, last.z, EPS);
    }

    @Test
    void sharpAndCollinearAndUnequalHeightCurvesAreRejected() {
        assertEquals("curve_too_sharp", TrackCurveGeometry.analyzePoints(
                0.5, 64.0, 0.5, 1.0, 0.0, 4.5, 64.0, 4.5, 0.0, -1.0).error());
        assertEquals("curve_straight", TrackCurveGeometry.analyzePoints(
                0.5, 64.0, 0.5, 1.0, 0.0, 10.5, 64.0, 0.5, -1.0, 0.0).error());
        assertEquals("curve_unequal_height", TrackCurveGeometry.analyzePoints(
                0.5, 64.0, 0.5, 1.0, 0.0, 20.0, 65.0, 10.5, 0.0, -1.0).error());
    }
}
