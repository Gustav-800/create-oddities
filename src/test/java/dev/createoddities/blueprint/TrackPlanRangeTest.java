package dev.createoddities.blueprint;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class TrackPlanRangeTest {
    private static final double EPS = 1.0E-9;

    @Test
    void noStationsHasNoRange() {
        assertNull(TrackPlanRange.fromStationBlocks(List.of()));
    }

    @Test
    void smallStationSetsUseThreeByThreeChunkLowerBoundWithoutDoubling() {
        // One station: span 0 < 48 -> actual range 48 (not 96), centered on the station block center.
        TrackPlanRange single = TrackPlanRange.fromStationBlocks(List.<int[]>of(new int[]{0, 0}));
        assertEquals(48.0, single.side(), EPS);
        assertEquals(0.5, single.centerX(), EPS);
        assertEquals(0.5, single.centerZ(), EPS);
        assertEquals(-23.5, single.minX(), EPS);
        assertEquals(24.5, single.maxX(), EPS);

        // Span 47 < 48 -> still 48, centered on the bounding box center.
        TrackPlanRange small = TrackPlanRange.fromStationBlocks(List.<int[]>of(new int[]{0, 0}, new int[]{47, 0}));
        assertEquals(48.0, small.side(), EPS);
        assertEquals(24.0, small.centerX(), EPS);
    }

    @Test
    void spanAtLeastThreeChunksIsDoubled() {
        // Span exactly 48 is not below the lower bound -> doubled to 96.
        TrackPlanRange atLimit = TrackPlanRange.fromStationBlocks(List.<int[]>of(new int[]{0, 0}, new int[]{48, 0}));
        assertEquals(96.0, atLimit.side(), EPS);
        assertEquals(24.5, atLimit.centerX(), EPS);

        // Span 200 -> 400, center is the bounding box center; uses the larger X/Z span for the square.
        TrackPlanRange large = TrackPlanRange.fromStationBlocks(List.<int[]>of(
                new int[]{0, 0}, new int[]{200, 0}, new int[]{100, 30}));
        assertEquals(400.0, large.side(), EPS);
        assertEquals(100.5, large.centerX(), EPS);
        assertEquals(15.5, large.centerZ(), EPS);
    }

    @Test
    void rangeContainsStationsAndChunksOnlyWithinSquare() {
        TrackPlanRange range = TrackPlanRange.fromStationBlocks(List.<int[]>of(new int[]{0, 0}, new int[]{200, 0}));
        assertTrue(range.contains(0.5, 0.5));
        assertTrue(range.contains(200.5, 0.5));
        assertTrue(range.contains(0.5, 200.5));
        assertFalse(range.contains(0.5, 201.0));
        // Actual side is 400 centered at x=100.5, z=0.5 -> chunk centers within [100.5±200, 0.5±200].
        assertTrue(range.containsChunk(0, 0));
        assertTrue(range.containsChunk(6, 0));
        assertFalse(range.containsChunk(-7, 0));
    }
}
