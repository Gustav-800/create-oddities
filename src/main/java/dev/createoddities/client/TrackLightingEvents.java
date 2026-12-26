package dev.createoddities.client;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Converts client block updates into small per-chunk invalidation sets for
 * the custom track renderers.
 *
 * <p>Block light and smooth lighting can only be affected within a 15 block
 * radius. Marking the 3x3 chunk neighbourhood covers that radius without
 * rescanning every track segment or rebuilding the entire VBO cache.</p>
 */
public final class TrackLightingEvents {
    private static final Set<ChunkPos> STRAIGHT_DIRTY = ConcurrentHashMap.newKeySet();
    private static final Set<ChunkPos> CURVE_DIRTY = ConcurrentHashMap.newKeySet();

    private TrackLightingEvents() {
    }

    public static void onBlockChanged(BlockPos pos) {
        int centerX = pos.getX() >> 4;
        int centerZ = pos.getZ() >> 4;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                ChunkPos chunk = new ChunkPos(centerX + dx, centerZ + dz);
                STRAIGHT_DIRTY.add(chunk);
                CURVE_DIRTY.add(chunk);
            }
        }
    }

    public static Set<ChunkPos> drainStraight() {
        return drain(STRAIGHT_DIRTY);
    }

    public static Set<ChunkPos> drainCurve() {
        return drain(CURVE_DIRTY);
    }

    public static void clearStraight() {
        STRAIGHT_DIRTY.clear();
    }

    public static void clearCurve() {
        CURVE_DIRTY.clear();
    }

    private static Set<ChunkPos> drain(Set<ChunkPos> source) {
        if (source.isEmpty()) {
            return Set.of();
        }
        HashSet<ChunkPos> result = new HashSet<>(source);
        source.removeAll(result);
        return result;
    }
}
