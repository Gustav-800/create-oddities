package dev.createoddities.network;

import java.util.List;

/** Neutral client-side holder for the latest far-carriage snapshot. */
public final class FarTrainState {
    public static final FarTrainSync EMPTY = new FarTrainSync(
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("minecraft", "overworld"), List.of());
    private static volatile FarTrainSync current = EMPTY;

    private FarTrainState() {
    }

    public static void accept(FarTrainSync payload) {
        current = payload;
    }

    public static FarTrainSync current() {
        return current;
    }

    public static void clear() {
        current = EMPTY;
    }
}
