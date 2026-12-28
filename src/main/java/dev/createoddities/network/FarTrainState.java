package dev.createoddities.network;

import dev.createoddities.config.OdditiesCommonConfig;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Neutral client-side holder for the latest far-carriage snapshot. */
public final class FarTrainState {
    public static final FarTrainSync EMPTY = new FarTrainSync(
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("minecraft", "overworld"), List.of());
    private static volatile FarTrainSync current = EMPTY;
    private static volatile long lastAcceptNanos;
    /** A snapshot older than this is treated as lost (server stopped/disabled). */
    public static final long SNAPSHOT_TIMEOUT_NANOS = 2_000_000_000L;

    private FarTrainState() {
    }

    public static void accept(FarTrainSync payload) {
        if (!OdditiesCommonConfig.isFarTrainRenderingEnabled()) {
            clear();
            return;
        }
        // Structure NBT is sent only with the first/changed snapshot. A later
        // pose-only snapshot for the same structure must not erase it before
        // the render thread has built the model.
        Map<Key, FarTrainSync.CarriageSnapshot> previous = new HashMap<>();
        FarTrainSync before = current;
        if (before != null && before.dimension().equals(payload.dimension())) {
            for (FarTrainSync.CarriageSnapshot old : before.carriages()) {
                previous.put(new Key(old.trainId(), old.carriageIndex()), old);
            }
        }
        List<FarTrainSync.CarriageSnapshot> merged = new ArrayList<>(payload.carriages().size());
        for (FarTrainSync.CarriageSnapshot incoming : payload.carriages()) {
            FarTrainSync.CarriageSnapshot old = previous.get(new Key(incoming.trainId(), incoming.carriageIndex()));
            FarTrainSync.CarriageSnapshot result = incoming;
            if (incoming.structure() == null && old != null
                    && old.structure() != null && old.structureHash() == incoming.structureHash()) {
                result = new FarTrainSync.CarriageSnapshot(incoming.trainId(), incoming.carriageIndex(),
                        incoming.position(), incoming.yaw(), incoming.pitch(), incoming.structureHash(),
                        old.structure(), incoming.bogeySpacing(), incoming.bogeys());
            }
            merged.add(result);
        }
        FarTrainSync resolved = new FarTrainSync(payload.dimension(), List.copyOf(merged));
        current = resolved;
        lastAcceptNanos = System.nanoTime();
    }

    public static FarTrainSync current() {
        return current;
    }

    /** Whether a snapshot was received recently enough to still be rendered. */
    public static boolean isFresh(long nowNanos) {
        return current != EMPTY && lastAcceptNanos != 0L
                && nowNanos - lastAcceptNanos <= SNAPSHOT_TIMEOUT_NANOS;
    }

    public static void expireIfStale(long nowNanos) {
        if (current != EMPTY && !isFresh(nowNanos)) {
            clear();
        }
    }

    public static void clear() {
        current = EMPTY;
        lastAcceptNanos = 0L;
    }

    private record Key(UUID trainId, int carriageIndex) {
    }
}
