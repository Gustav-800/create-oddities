package dev.createoddities.client;

import net.minecraft.client.Minecraft;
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
    private static final Set<ChunkPos> LOAD_SETTLE = ConcurrentHashMap.newKeySet();
    private static volatile long loadSettleDeadlineNanos;
    private static final long LOAD_SETTLE_DELAY_NANOS = 150_000_000L;
    private static final int SETTLE_CHUNKS_PER_TICK = 8;

    private TrackLightingEvents() {
    }

    public static void markStraightDirty(ChunkPos chunk) {
        STRAIGHT_DIRTY.add(chunk);
    }

    public static void markCurveDirty(ChunkPos chunk) {
        CURVE_DIRTY.add(chunk);
    }

    public static void onBlockChanged(BlockPos pos) {
        if (!DistantHorizonsTrackLod.isFarRenderingEnabled()) {
            return;
        }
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

    /**
     * A reloaded chunk may receive our local rebuild before the light engine
     * has finished propagating block light. Rebuild its track neighbourhood
     * once more after the light propagation settles. This only goes through
     * the normal local dirty-chunk path, never a full cache rebuild.
     */
    public static void requestChunkLoadRebuild(ChunkPos chunk) {
        if (!DistantHorizonsTrackLod.isFarRenderingEnabled()) {
            return;
        }
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                LOAD_SETTLE.add(new ChunkPos(chunk.x + dx, chunk.z + dz));
            }
        }
        loadSettleDeadlineNanos = System.nanoTime() + LOAD_SETTLE_DELAY_NANOS;
    }

    public static void tickDelayed() {
        if (!DistantHorizonsTrackLod.isFarRenderingEnabled()) {
            return;
        }
        long now = System.nanoTime();
        long deadline = loadSettleDeadlineNanos;
        if (deadline == 0L || now < deadline) {
            return;
        }
        if (LOAD_SETTLE.isEmpty()) {
            loadSettleDeadlineNanos = 0L;
            return;
        }
        var player = Minecraft.getInstance().player;
        int playerChunkX = player != null ? player.getBlockX() >> 4 : 0;
        int playerChunkZ = player != null ? player.getBlockZ() >> 4 : 0;
        for (int i = 0; i < SETTLE_CHUNKS_PER_TICK && !LOAD_SETTLE.isEmpty(); i++) {
            ChunkPos nearest = null;
            long nearestDistance = Long.MAX_VALUE;
            for (ChunkPos chunk : LOAD_SETTLE) {
                long dx = chunk.x - playerChunkX;
                long dz = chunk.z - playerChunkZ;
                long distance = dx * dx + dz * dz;
                if (distance < nearestDistance) {
                    nearestDistance = distance;
                    nearest = chunk;
                }
            }
            if (nearest == null || !LOAD_SETTLE.remove(nearest)) {
                break;
            }
            STRAIGHT_DIRTY.add(nearest);
            CURVE_DIRTY.add(nearest);
        }
        if (LOAD_SETTLE.isEmpty()) {
            loadSettleDeadlineNanos = 0L;
        }
        // Keep the already-expired deadline so the remaining chunks are
        // drained on subsequent ticks without adding another full delay.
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

    /** Drops all pending dirty/rebuild work when the far-render system is off. */
    public static void clearPending() {
        STRAIGHT_DIRTY.clear();
        CURVE_DIRTY.clear();
        LOAD_SETTLE.clear();
        loadSettleDeadlineNanos = 0L;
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
