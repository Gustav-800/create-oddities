package dev.createoddities.network;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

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
    private static final Logger LOGGER = LoggerFactory.getLogger("Create Oddities");
    private static long lastLogMs;
    private static int lastLoggedCount = -1;

    private FarTrainState() {
    }

    public static void accept(FarTrainSync payload) {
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
        long now = System.currentTimeMillis();
        if (now - lastLogMs >= 2000L || payload.carriages().size() != lastLoggedCount) {
            lastLogMs = now;
            lastLoggedCount = payload.carriages().size();
            LOGGER.info("[FarTrainDiag][client] RECV dim={} count={}", resolved.dimension(), resolved.carriages().size());
            for (FarTrainSync.CarriageSnapshot c : resolved.carriages()) {
                LOGGER.info("[FarTrainDiag][client] RECV_CAR train={} idx={} pos={} yaw={} pitch={} hash={} tagBytes={} bogeys={}",
                        c.trainId(), c.carriageIndex(), c.position(), c.yaw(), c.pitch(),
                        c.structureHash(), c.structure() == null ? -1 : c.structure().size(),
                        c.bogeys().size());
            }
        }
    }

    public static FarTrainSync current() {
        return current;
    }

    public static void clear() {
        current = EMPTY;
    }

    private record Key(UUID trainId, int carriageIndex) {
    }
}
