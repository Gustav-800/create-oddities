package dev.createoddities.blueprint;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TrackPlanTest {
    private static final double EPS = 1.0E-6;

    @Test
    void sixteenUniqueDirectionsWithEightOrdinaryAndEightLong() {
        assertEquals(16, TrackPlan.DIRECTIONS.size());
        Set<String> abbreviations = new HashSet<>();
        Set<String> vectors = new HashSet<>();
        int ordinary = 0;
        int longTracks = 0;
        for (TrackPlan.Direction direction : TrackPlan.DIRECTIONS) {
            assertTrue(abbreviations.add(direction.abbreviation()));
            assertTrue(vectors.add(direction.stepX() + "," + direction.stepZ()));
            if (direction.longTrack()) {
                longTracks++;
                assertEquals(5, direction.stepX() * direction.stepX() + direction.stepZ() * direction.stepZ());
            } else {
                ordinary++;
                int squared = direction.stepX() * direction.stepX() + direction.stepZ() * direction.stepZ();
                assertTrue(squared == 1 || squared == 2);
            }
        }
        assertEquals(8, ordinary);
        assertEquals(8, longTracks);
        // Clockwise from east: E, ESE(long), SE, SSE(long), ...
        assertEquals("E", TrackPlan.DIRECTIONS.get(0).abbreviation());
        assertEquals("ESE", TrackPlan.DIRECTIONS.get(1).abbreviation());
        assertTrue(TrackPlan.DIRECTIONS.get(1).longTrack());
        assertEquals("SE", TrackPlan.DIRECTIONS.get(2).abbreviation());
        assertEquals("ENE", TrackPlan.DIRECTIONS.get(15).abbreviation());
        assertTrue(TrackPlan.DIRECTIONS.get(15).longTrack());
    }

    @Test
    void straightSegmentGeometryMatchesDirectionGrid() {
        // East, 5 normal track blocks.
        TrackPlan.SegmentGeometry east = TrackPlan.analyzePoints(0.5, 64.0, 0.5, 5.5, 64.0, 0.5);
        assertTrue(east.valid());
        assertEquals(0, east.directionIndex());
        assertEquals(5, east.steps());
        assertFalse(east.longTrack());
        assertEquals(5.0, east.length(), EPS);

        // South-east diagonal: 3 blocks, each sqrt(2).
        TrackPlan.SegmentGeometry diagonal = TrackPlan.analyzePoints(0.5, 64.0, 0.5, 3.5, 64.0, 3.5);
        assertTrue(diagonal.valid());
        assertEquals("SE", TrackPlan.DIRECTIONS.get(diagonal.directionIndex()).abbreviation());
        assertEquals(3, diagonal.steps());
        assertFalse(diagonal.longTrack());
        assertEquals(3.0 * Math.sqrt(2.0), diagonal.length(), EPS);

        // 2:1 long track heading ESE: two blocks of (2,1).
        TrackPlan.SegmentGeometry longTrack = TrackPlan.analyzePoints(0.5, 64.0, 0.5, 4.5, 64.0, 2.5);
        assertTrue(longTrack.valid());
        assertEquals("ESE", TrackPlan.DIRECTIONS.get(longTrack.directionIndex()).abbreviation());
        assertEquals(2, longTrack.steps());
        assertTrue(longTrack.longTrack());
        assertEquals(2.0 * Math.sqrt(5.0), longTrack.length(), EPS);

        // Reverse direction (west-north-west long).
        TrackPlan.SegmentGeometry reverse = TrackPlan.analyzePoints(4.5, 64.0, 2.5, 0.5, 64.0, 0.5);
        assertTrue(reverse.valid());
        assertEquals("WNW", TrackPlan.DIRECTIONS.get(reverse.directionIndex()).abbreviation());
        assertEquals(2, reverse.steps());
        assertTrue(reverse.longTrack());
    }

    @Test
    void rejectsIllegalStraightSegments() {
        TrackPlan.SegmentGeometry unequal = TrackPlan.analyzePoints(0.5, 64.0, 0.5, 3.5, 65.0, 0.5);
        assertFalse(unequal.valid());
        assertEquals("unequal_height", unequal.error());

        TrackPlan.SegmentGeometry zero = TrackPlan.analyzePoints(0.5, 64.0, 0.5, 0.5, 64.0, 0.5);
        assertFalse(zero.valid());
        assertEquals("zero_length", zero.error());

        // (3,1) is neither a Create 45-degree/cardinal direction nor a 2:1
        // long direction integer multiple.
        TrackPlan.SegmentGeometry sloped = TrackPlan.analyzePoints(0.5, 64.0, 0.5, 3.5, 64.0, 1.5);
        assertFalse(sloped.valid());
        assertEquals("not_direction", sloped.error());

        // Half a 2:1 step is not a valid segment.
        TrackPlan.SegmentGeometry half = TrackPlan.analyzePoints(0.5, 64.0, 0.5, 1.5, 64.0, 1.0);
        assertFalse(half.valid());
        assertEquals("not_direction", half.error());
    }

    @Test
    void blockPositionsFollowCreateTrackChainConvention() {
        TrackPlan.PlanNode eastNode = new TrackPlan.PlanNode(UUID.randomUUID(), 0.5, 64.0, 0.5);
        TrackPlan.SegmentGeometry east = TrackPlan.analyzePoints(0.5, 64.0, 0.5, 3.5, 64.0, 0.5);
        List<int[]> eastBlocks = TrackPlan.blockPositions(eastNode, east);
        assertEquals(3, eastBlocks.size());
        assertArrayEquals(new int[]{1, 0}, eastBlocks.get(0));
        assertArrayEquals(new int[]{2, 0}, eastBlocks.get(1));
        assertArrayEquals(new int[]{3, 0}, eastBlocks.get(2));

        TrackPlan.PlanNode longNode = new TrackPlan.PlanNode(UUID.randomUUID(), 0.5, 64.0, 0.5);
        TrackPlan.SegmentGeometry longTrack = TrackPlan.analyzePoints(0.5, 64.0, 0.5, 4.5, 64.0, 2.5);
        List<int[]> longBlocks = TrackPlan.blockPositions(longNode, longTrack);
        assertEquals(2, longBlocks.size());
        assertArrayEquals(new int[]{1, 1}, longBlocks.get(0));
        assertArrayEquals(new int[]{3, 2}, longBlocks.get(1));

        // Negative steps pick the block across the .5 boundary correctly.
        TrackPlan.PlanNode westNode = new TrackPlan.PlanNode(UUID.randomUUID(), 0.5, 64.0, 0.5);
        TrackPlan.SegmentGeometry west = TrackPlan.analyzePoints(0.5, 64.0, 0.5, -1.5, 64.0, 0.5);
        List<int[]> westBlocks = TrackPlan.blockPositions(westNode, west);
        assertEquals(2, westBlocks.size());
        assertArrayEquals(new int[]{0, 0}, westBlocks.get(0));
        assertArrayEquals(new int[]{-1, 0}, westBlocks.get(1));
    }

    @Test
    void costEstimateSplitsNormalAndLongBlocks() {
        TrackPlan plan = new TrackPlan();
        TrackPlan.PlanNode a = plan.addNode(0.5, 64.0, 0.5);
        TrackPlan.PlanNode b = plan.addNode(4.5, 64.0, 0.5);
        TrackPlan.PlanNode c = plan.addNode(2.5, 64.0, 1.5);
        plan.connect(a.id, b.id); // blocks A..B inclusive = 5 normal blocks
        plan.connect(a.id, c.id); // A is shared; C adds 1 long block
        TrackPlan.CostEstimate cost = plan.cost();
        assertEquals(5, cost.normalBlocks());
        assertEquals(1, cost.longBlocks());
        assertEquals(6, cost.totalBlocks());
        assertEquals(0, cost.invalidSegments());
        assertNull(plan.firstErrorToken());
    }

    @Test
    void sharedNodesDeletionAndPruning() {
        TrackPlan plan = new TrackPlan();
        TrackPlan.PlanNode center = plan.addNode(0.5, 64.0, 0.5);
        TrackPlan.PlanNode east = plan.addNode(3.5, 64.0, 0.5);
        TrackPlan.PlanNode south = plan.addNode(0.5, 64.0, 4.5);
        TrackPlan.PlanSegment first = plan.connect(center.id, east.id);
        TrackPlan.PlanSegment second = plan.connect(center.id, south.id);
        assertTrue(plan.hasDuplicateSegment(center.id, east.id));
        assertTrue(plan.hasDuplicateSegment(east.id, center.id));
        assertFalse(plan.hasDuplicateSegment(east.id, south.id));

        // Deleting one segment removes only that segment and prunes its orphaned leaf node.
        plan.removeSegment(first.id);
        assertEquals(1, plan.segments.size());
        assertEquals(1, plan.pruneOrphanNodes());
        assertNull(plan.findNode(east.id));
        assertNotNull(plan.findNode(center.id));
        assertNotNull(plan.findNode(south.id));

        // Deleting the shared node removes every attached segment.
        int removed = plan.removeNode(center.id);
        assertEquals(2, removed);
        assertEquals(0, plan.segments.size());
        assertNull(plan.findNode(center.id));
        // The remaining south node is now orphaned.
        assertEquals(1, plan.pruneOrphanNodes());
        assertEquals(0, plan.nodes.size());
    }

    @Test
    void serializationRoundTripKeepsNodesAndSegments() {
        TrackPlan plan = new TrackPlan();
        TrackPlan.PlanNode a = plan.addNode(0.5, 70.25, 0.5);
        TrackPlan.PlanNode b = plan.addNode(6.5, 70.25, 3.5);
        plan.connect(a.id, b.id);
        TrackPlan restored = TrackPlan.fromTag(plan.toTag());
        assertEquals(2, restored.nodes.size());
        assertEquals(1, restored.segments.size());
        TrackPlan.PlanNode restoredB = restored.findNode(b.id);
        assertNotNull(restoredB);
        assertEquals(70.25, restoredB.y, 1.0E-9);
        assertEquals(6.5, restoredB.x, 1.0E-9);
        assertTrue(restored.analyze(restored.segments.get(0)).valid());
        assertNull(restored.firstErrorToken());
    }

    @Test
    void structuralValidationRejectsBadGridHeightAndReferences() {
        TrackPlan plan = new TrackPlan();
        TrackPlan.PlanNode offGrid = plan.addNode(1.0, 64.0, 0.5);
        assertEquals("grid", plan.firstErrorToken());
        plan.nodes.clear();

        TrackPlan.PlanNode tooHigh = plan.addNode(0.5, 5000.0, 0.5);
        assertEquals("height", plan.firstErrorToken());
        plan.nodes.clear();

        TrackPlan.PlanNode a = plan.addNode(0.5, 64.0, 0.5);
        TrackPlan.PlanNode b = plan.addNode(2.5, 64.0, 0.5);
        plan.connect(a.id, UUID.randomUUID());
        assertEquals("ref", plan.firstErrorToken());
        plan.segments.clear();
        plan.connect(a.id, b.id);
        assertNull(plan.firstErrorToken());
        assertEquals("invalid", TrackPlan.fromTag(null).firstErrorToken() == null ? "invalid" : "x");
    }

    private static void assertArrayEquals(int[] expected, int[] actual) {
        assertEquals(expected.length, actual.length);
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], actual[i], "index " + i);
        }
    }
}
