package dev.createoddities.blueprint;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class TrackCurveTest {
    private static final double EPS = 1.0E-6;

    /** Straight E from a to b plus a curve from b (raw axes E then N) to c. */
    private static TrackPlan planWithStraightAndCurve() {
        TrackPlan plan = new TrackPlan();
        TrackPlan.PlanNode a = plan.addNode(0.5, 64.0, 0.5);
        TrackPlan.PlanNode b = plan.addNode(10.5, 64.0, 0.5);
        plan.connect(a.id, b.id); // E straight, 10 blocks
        TrackPlan.PlanNode c = plan.addNode(20.5, 64.0, 10.5);
        plan.addCurve(b.id, c.id, 1.0, 0.0, 0.0, -1.0);
        return plan;
    }

    @Test
    void curveOnBlockCentreNodesIsStructurallyValid() {
        TrackPlan plan = planWithStraightAndCurve();
        assertEquals(1, plan.curves.size());
        assertNull(plan.firstErrorToken());
        TrackPlan.PlanNode from = plan.nodes.get(1);
        TrackPlan.PlanNode to = plan.nodes.get(2);
        TrackCurveGeometry.Info info = TrackCurveGeometry.analyze(plan.curves.get(0), from, to);
        assertTrue(info.valid(), () -> "unexpected error " + info.error());
        assertTrue(info.length() > 0.0);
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
        copy.curves.get(0).a1x = 2.0;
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
        assertEquals(2, plan.nodes.size());

        TrackPlan plan2 = planWithStraightAndCurve();
        UUID shared = plan2.curves.get(0).from;
        plan2.removeNode(shared);
        plan2.pruneOrphanNodes();
        assertEquals(0, plan2.curves.size());
        assertEquals(0, plan2.segments.size());
        assertEquals(0, plan2.nodes.size());
    }

    @Test
    void curveRequiresBlockCentreNodesAndAlignedStraights() {
        TrackPlan plan = new TrackPlan();
        TrackPlan.PlanNode a = plan.addNode(0.5, 64.0, 0.5);
        TrackPlan.PlanNode b = plan.addNode(10.5, 64.0, 0.5);
        plan.connect(a.id, b.id);
        TrackPlan.PlanNode c = plan.addNode(15.0, 64.0, 5.5); // not a block centre
        plan.addCurve(b.id, c.id, 1.0, 0.0, 0.0, 1.0);
        assertEquals("grid", plan.firstErrorToken());
    }

    @Test
    void changingStraightDirectionBreaksCurveTangency() {
        TrackPlan plan = new TrackPlan();
        TrackPlan.PlanNode a = plan.addNode(0.5, 64.0, 0.5);
        TrackPlan.PlanNode b = plan.addNode(10.5, 64.0, 0.5);
        plan.connect(a.id, b.id);
        TrackPlan.PlanNode c = plan.addNode(20.5, 64.0, 10.5);
        plan.addCurve(b.id, c.id, 0.0, 1.0, 0.0, 1.0); // vertical tangent at b, straight is horizontal
        assertEquals("curve_tangent", plan.firstErrorToken());
    }

    @Test
    void straightMayContinueFromCurveEndpointParallelToTangent() {
        TrackPlan plan = planWithStraightAndCurve();
        TrackPlan.PlanNode anchor = plan.nodes.get(2); // (20.5,64,10.5), curve raw axis at end is (0,-1)
        // Straight south (raw (0,1)) is parallel to the vertical tangent.
        TrackPlan.PlanNode south = plan.addNode(20.5, 64.0, 12.5);
        plan.connect(anchor.id, south.id);
        assertNull(plan.firstErrorToken());
        assertTrue(plan.analyze(plan.segments.get(1)).valid());

        TrackPlan bad = planWithStraightAndCurve();
        TrackPlan.PlanNode badAnchor = bad.nodes.get(2);
        TrackPlan.PlanNode east = bad.addNode(22.5, 64.0, 10.5);
        bad.connect(badAnchor.id, east.id);
        assertEquals("curve_tangent", bad.firstErrorToken());
        assertTrue(bad.analyze(bad.segments.get(bad.segments.size() - 1)).valid());
    }

    @Test
    void createPlacementQuarterTurnUsesExtentsAndMatchesStoredGeometry() {
        BlockPos pos1 = new BlockPos(0, 64, 0);
        BlockPos pos2 = new BlockPos(10, 64, 10);
        CreateCurvePlacement.Result normal = CreateCurvePlacement.place(pos1, 1.0, 0.0, pos2, 0.0, -1.0, false);
        assertTrue(normal.valid(), () -> "unexpected error " + normal.error());
        assertNotNull(normal.curve());
        assertTrue(normal.end1Extent() > 0 || normal.end2Extent() > 0,
                "Create should extend/trim straight lead-in blocks for this quarter turn");
        assertTrue(normal.info().length() > 10.0);
        assertTrue(normal.info().radius() > 0.0);

        // Ctrl / minimise extents branch: maximiseTurn zeroes the correction extents.
        CreateCurvePlacement.Result maxed = CreateCurvePlacement.place(pos1, 1.0, 0.0, pos2, 0.0, -1.0, true);
        assertTrue(maxed.valid(), () -> "unexpected error " + maxed.error());
        assertEquals(0, maxed.end1Extent());
        assertEquals(0, maxed.end2Extent());

        // Reproduce the stored representation (target block centres + raw axes) and
        // verify TrackCurveGeometry rebuilds exactly Create's curve.
        TrackPlan plan = new TrackPlan();
        TrackPlan.PlanNode from = plan.addNode(normal.target1().getX() + 0.5, normal.target1().getY(),
                normal.target1().getZ() + 0.5);
        TrackPlan.PlanNode to = plan.addNode(normal.target2().getX() + 0.5, normal.target2().getY(),
                normal.target2().getZ() + 0.5);
        TrackPlan.PlanCurve curve = plan.addCurve(from.id, to.id,
                normal.a1x(), normal.a1z(), normal.a2x(), normal.a2z());
        assertNull(plan.firstErrorToken());
        TrackCurveGeometry.Info info = TrackCurveGeometry.analyze(curve, from, to);
        assertTrue(info.valid(), () -> "unexpected error " + info.error());
        assertEquals(normal.info().length(), info.length(), 1.0E-6);
        assertEquals(normal.info().radius(), info.radius(), 1.0E-6);
        assertEquals(normal.info().trackCost(), info.trackCost());
        var rebuilt = TrackCurveGeometry.connection(curve, from, to);
        Vec3 first = TrackCurveGeometry.sample(rebuilt, 64).get(0);
        assertEquals(normal.curveStart1X(), first.x, EPS);
        assertEquals(normal.curveStart1Y(), first.y, EPS);
        assertEquals(normal.curveStart1Z(), first.z, EPS);
    }

    @Test
    void sShapedCurveIsPlaceable() {
        CreateCurvePlacement.Result r1 = CreateCurvePlacement.place(new BlockPos(0, 64, 0), 1.0, 0.0,
                new BlockPos(20, 64, 6), 1.0, 0.0, false);
        assertTrue(r1.valid(), () -> "same direction error=" + r1.error() + " extents=" + r1.end1Extent() + "," + r1.end2Extent());
        CreateCurvePlacement.Result r2 = CreateCurvePlacement.place(new BlockPos(0, 64, 0), 1.0, 0.0,
                new BlockPos(20, 64, 6), -1.0, 0.0, false);
        assertTrue(r2.valid(), () -> "opposite direction error=" + r2.error());
        assertEquals(r1.info().length(), r2.info().length(), 1.0E-6);
        // Try a tighter lateral offset typical of adjacent parallel tracks.
        for (int dz = 1; dz <= 8; dz++) {
            CreateCurvePlacement.Result r = CreateCurvePlacement.place(new BlockPos(0, 64, 0), 1.0, 0.0,
                    new BlockPos(20, 64, dz), 1.0, 0.0, false);
            System.out.println("S dz=" + dz + " valid=" + r.valid() + " error=" + r.error() + " ext=" + r.end1Extent() + "/" + r.end2Extent());
        }
        // Stored representation: Create leaves radius at 0 for S-shaped bends
        // (no single turning radius). A saved S curve must still validate.
        TrackPlan plan = new TrackPlan();
        TrackPlan.PlanNode from = plan.addNode(r1.target1().getX() + 0.5, r1.target1().getY(),
                r1.target1().getZ() + 0.5);
        TrackPlan.PlanNode to = plan.addNode(r1.target2().getX() + 0.5, r1.target2().getY(),
                r1.target2().getZ() + 0.5);
        TrackPlan.PlanCurve curve = plan.addCurve(from.id, to.id,
                r1.a1x(), r1.a1z(), r1.a2x(), r1.a2z());
        assertNull(plan.firstErrorToken());
        TrackCurveGeometry.Info info = TrackCurveGeometry.analyze(curve, from, to);
        assertTrue(info.valid(), () -> "stored S curve error=" + info.error());
        assertTrue(Double.isFinite(info.radius()) && info.radius() > 0.0,
                () -> "S curve radius should be fitted, got " + info.radius());
        assertEquals(r1.info().radius(), info.radius(), 1.0E-6);
        assertEquals(r1.info().length(), info.length(), 1.0E-6);
        System.out.println("S fitted radius=" + info.radius() + " length=" + info.length());
    }

    @Test
    void rampPlacementAllowsDifferentEndpointHeights() {
        // Turning ramp (quarter turn with a height difference inside Create's slope allowance).
        CreateCurvePlacement.Result turn = CreateCurvePlacement.place(new BlockPos(0, 64, 0), 1.0, 0.0,
                new BlockPos(10, 67, 10), 0.0, -1.0, false);
        assertTrue(turn.valid(), () -> "turning ramp error=" + turn.error());
        assertNotNull(turn.curve());
        assertTrue(turn.info().length() > 10.0);
        assertTrue(turn.info().radius() > 0.0);

        // Stored representation: target block centres (different Y) + raw axes.
        TrackPlan plan = new TrackPlan();
        TrackPlan.PlanNode from = plan.addNode(turn.target1().getX() + 0.5, turn.target1().getY(),
                turn.target1().getZ() + 0.5);
        TrackPlan.PlanNode to = plan.addNode(turn.target2().getX() + 0.5, turn.target2().getY(),
                turn.target2().getZ() + 0.5);
        assertTrue(Math.abs(from.y - to.y) > 0.5, "ramp endpoints should have different heights");
        TrackPlan.PlanCurve curve = plan.addCurve(from.id, to.id, turn.a1x(), turn.a1z(), turn.a2x(), turn.a2z());
        assertNull(plan.firstErrorToken());
        TrackCurveGeometry.Info info = TrackCurveGeometry.analyze(curve, from, to);
        assertTrue(info.valid(), () -> "stored ramp error=" + info.error());
        assertEquals(turn.info().length(), info.length(), 1.0E-6);
        assertEquals(1, TrackPlan.fromTag(plan.toTag()).curves.size());

        // Straight ramp: collinear horizontal projection with a height difference.
        CreateCurvePlacement.Result straight = CreateCurvePlacement.place(new BlockPos(0, 64, 0), 1.0, 0.0,
                new BlockPos(20, 66, 0), 1.0, 0.0, false);
        assertTrue(straight.valid(), () -> "straight ramp error=" + straight.error());
        assertNotNull(straight.curve());
        assertTrue(straight.info().length() > 6.0);

        // Too steep for Create's ascending turn limit.
        CreateCurvePlacement.Result steep = CreateCurvePlacement.place(new BlockPos(0, 64, 0), 1.0, 0.0,
                new BlockPos(10, 72, 10), 0.0, -1.0, false);
        assertEquals("curve_too_steep", steep.error());

        // S-shaped (parallel offset) connections cannot ascend.
        CreateCurvePlacement.Result sRamp = CreateCurvePlacement.place(new BlockPos(0, 64, 0), 1.0, 0.0,
                new BlockPos(20, 66, 6), 1.0, 0.0, false);
        assertEquals("ascending_s_curve", sRamp.error());
    }

    @Test
    void createPlacementRejectsTooFarAndTooSharp() {
        assertEquals("too_far", CreateCurvePlacement.place(new BlockPos(0, 64, 0), 1.0, 0.0,
                new BlockPos(2000, 64, 0), 1.0, 0.0, false).error());
        assertEquals("curve_too_sharp", CreateCurvePlacement.place(new BlockPos(0, 64, 0), 1.0, 0.0,
                new BlockPos(3, 64, 3), 0.0, -1.0, false).error());
    }
}
