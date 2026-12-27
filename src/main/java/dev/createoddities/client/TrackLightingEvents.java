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
    private static final Set<ChunkPos> LOAD_SETTLE_FALLBACK = ConcurrentHashMap.newKeySet();
    private static volatile long loadSettleDeadlineNanos;
    private static volatile long loadSettleFallbackDeadlineNanos;
    private static final long LOAD_SETTLE_DELAY_NANOS = 150_000_000L;
    private static final long LOAD_SETTLE_FALLBACK_DELAY_NANOS = 500_000_000L;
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
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                ChunkPos neighbour = new ChunkPos(chunk.x + dx, chunk.z + dz);
                LOAD_SETTLE.add(neighbour);
                LOAD_SETTLE_FALLBACK.add(neighbour);
            }
        }
        long now = System.nanoTime();
        loadSettleDeadlineNanos = now + LOAD_SETTLE_DELAY_NANOS;
        loadSettleFallbackDeadlineNanos = now + LOAD_SETTLE_FALLBACK_DELAY_NANOS;
    }

    public static void tickDelayed() {
        long now = System.nanoTime();
        var player = Minecraft.getInstance().player;
        int playerChunkX = player != null ? player.getBlockX() >> 4 : 0;
        int playerChunkZ = player != null ? player.getBlockZ() >> 4 : 0;
        drainSettle(LOAD_SETTLE, true, now, playerChunkX, playerChunkZ);
        drainSettle(LOAD_SETTLE_FALLBACK, false, now, playerChunkX, playerChunkZ);
    }

    private static void drainSettle(Set<ChunkPos> queue, boolean primary, long now,
                                    int playerChunkX, int playerChunkZ) {
        long deadline = primary ? loadSettleDeadlineNanos : loadSettleFallbackDeadlineNanos;
        if (deadline == 0L || now < deadline) {
            return;
        }
        if (queue.isEmpty()) {
            clearSettleDeadline(primary);
            return;
        }
        for (int i = 0; i < SETTLE_CHUNKS_PER_TICK && !queue.isEmpty(); i++) {
            ChunkPos nearest = null;
            long nearestDistance = Long.MAX_VALUE;
            for (ChunkPos chunk : queue) {
                long dx = chunk.x - playerChunkX;
                long dz = chunk.z - playerChunkZ;
                long distance = dx * dx + dz * dz;
                if (distance < nearestDistance) {
                    nearestDistance = distance;
                    nearest = chunk;
                }
            }
            if (nearest == null || !queue.remove(nearest)) {
                break;
            }
            STRAIGHT_DIRTY.add(nearest);
            CURVE_DIRTY.add(nearest);
        }
        if (queue.isEmpty()) {
            clearSettleDeadline(primary);
        }
        // Keep the already-expired deadline so the remaining chunks are
        // drained on subsequent ticks without adding another full delay.
    }

    private static void clearSettleDeadline(boolean primary) {
        if (primary) {
            loadSettleDeadlineNanos = 0L;
        } else {
            loadSettleFallbackDeadlineNanos = 0L;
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
