package dev.createoddities.blueprint;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class TrackPlanRangeTest {
    private static final double EPS = 1.0E-9;

    private static void assertChunkAligned(TrackPlanRange range) {
        assertEquals(0.0, range.minX() % 16.0, EPS);
        assertEquals(0.0, range.maxX() % 16.0, EPS);
        assertEquals(0.0, range.minZ() % 16.0, EPS);
        assertEquals(0.0, range.maxZ() % 16.0, EPS);
        assertEquals(range.side(), range.maxX() - range.minX(), EPS);
        assertEquals(range.side(), range.maxZ() - range.minZ(), EPS);
    }

    @Test
    void noStationsHasNoRange() {
        assertNull(TrackPlanRange.fromStationBlocks(List.of()));
    }

    @Test
    void rangeIsExpandedToSmallestChunkAlignedSquareCoveringRawRange() {
        // One station: raw 48-block square [-23.5, 24.5]^2 intersects 4x4 chunks -> aligned 64.
        TrackPlanRange single = TrackPlanRange.fromStationBlocks(List.<int[]>of(new int[]{0, 0}));
        assertEquals(64.0, single.side(), EPS);
        assertEquals(0.0, single.centerX(), EPS);
        assertEquals(0.0, single.centerZ(), EPS);
        assertEquals(-32.0, single.minX(), EPS);
        assertEquals(32.0, single.maxX(), EPS);
        assertEquals(-32.0, single.minZ(), EPS);
        assertEquals(32.0, single.maxZ(), EPS);
        assertChunkAligned(single);

        // Span 47 (< 48, no doubling): raw x [0, 48], z [-23.5, 24.5] covers 3x4 chunks -> aligned 4x4 = 64.
        TrackPlanRange small = TrackPlanRange.fromStationBlocks(List.<int[]>of(new int[]{0, 0}, new int[]{47, 0}));
        assertEquals(64.0, small.side(), EPS);
        assertEquals(-16.0, small.minX(), EPS);
        assertEquals(48.0, small.maxX(), EPS);
        assertEquals(-32.0, small.minZ(), EPS);
        assertEquals(32.0, small.maxZ(), EPS);
        assertChunkAligned(small);

        // Span exactly 48 is not below the lower bound -> raw doubled 96:
        // x [-23.5, 72.5] covers 7 chunks, z [-47.5, 48.5] covers 7 chunks -> aligned 112.
        TrackPlanRange atLimit = TrackPlanRange.fromStationBlocks(List.<int[]>of(new int[]{0, 0}, new int[]{48, 0}));
        assertEquals(112.0, atLimit.side(), EPS);
        assertEquals(24.0, atLimit.centerX(), EPS);
        assertEquals(8.0, atLimit.centerZ(), EPS);
        assertEquals(-32.0, atLimit.minX(), EPS);
        assertEquals(80.0, atLimit.maxX(), EPS);
        assertEquals(-48.0, atLimit.minZ(), EPS);
        assertEquals(64.0, atLimit.maxZ(), EPS);
        assertChunkAligned(atLimit);

        // Span 200 -> raw 400, x [-99.5, 300.5] covers 26 chunks, z [-184.5, 215.5] covers 26 chunks
        // -> aligned 26x26 = 416. Uses the larger X/Z span for the square.
        TrackPlanRange large = TrackPlanRange.fromStationBlocks(List.<int[]>of(
                new int[]{0, 0}, new int[]{200, 0}, new int[]{100, 30}));
        assertEquals(416.0, large.side(), EPS);
        assertEquals(96.0, large.centerX(), EPS);
        assertEquals(16.0, large.centerZ(), EPS);
        assertEquals(-112.0, large.minX(), EPS);
        assertEquals(304.0, large.maxX(), EPS);
        assertEquals(-192.0, large.minZ(), EPS);
        assertEquals(224.0, large.maxZ(), EPS);
        assertChunkAligned(large);
    }

    @Test
    void alignedRangeFullyContainsChunksInsideIt() {
        TrackPlanRange range = TrackPlanRange.fromStationBlocks(List.<int[]>of(new int[]{0, 0}, new int[]{200, 0}));
        // Raw 400-block square -> 26x26 aligned chunks: x [-112, 304], z [-208, 208].
        assertEquals(-112.0, range.minX(), EPS);
        assertEquals(304.0, range.maxX(), EPS);
        assertEquals(-208.0, range.minZ(), EPS);
        assertEquals(208.0, range.maxZ(), EPS);
        assertTrue(range.contains(0.5, 0.5));
        assertTrue(range.contains(200.5, 0.5));
        assertTrue(range.contains(0.5, 200.5));
        // Chunk borders line up with the range: every chunk inside it is completely inside,
        // and adjacent chunks outside it are not intersected at all.
        for (int cx = -7; cx <= 18; cx++) {
            for (int cz = -13; cz <= 12; cz++) {
                assertTrue(range.containsChunk(cx, cz));
                assertTrue(range.intersectsChunk(cx, cz));
            }
        }
        assertFalse(range.containsChunk(-8, 0));
        assertFalse(range.intersectsChunk(-8, 0));
        assertFalse(range.containsChunk(19, 0));
        assertFalse(range.intersectsChunk(19, 0));
        assertFalse(range.containsChunk(0, -14));
        assertFalse(range.intersectsChunk(0, -14));
        assertFalse(range.containsChunk(0, 13));
        assertFalse(range.intersectsChunk(0, 13));
    }
}
