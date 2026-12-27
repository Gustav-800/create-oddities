package dev.createoddities.network;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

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
        current = payload;
        long now = System.currentTimeMillis();
        if (now - lastLogMs >= 2000L || payload.carriages().size() != lastLoggedCount) {
            lastLogMs = now;
            lastLoggedCount = payload.carriages().size();
            LOGGER.info("[FarTrainDiag][client] RECV dim={} count={}", payload.dimension(), payload.carriages().size());
            for (FarTrainSync.CarriageSnapshot c : payload.carriages()) {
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
}
