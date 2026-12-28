package dev.createoddities.network;

import dev.createoddities.config.OdditiesCommonConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/**
 * Last selection/path preview received from the server. Kept in a neutral
 * package so the payload handler can update it on either physical side; only
 * the client renderer reads it.
 */
public final class WrenchSelectionState {
    private static volatile Snapshot snapshot = Snapshot.empty();

    private WrenchSelectionState() {
    }

    public static void accept(WrenchSelectionSync payload) {
        if (!OdditiesCommonConfig.isWrenchBatchRemovalEnabled()) {
            clear();
            return;
        }
        snapshot = new Snapshot(payload.dimension(), payload.first(), payload.second(),
                payload.blocks(), payload.blockStates(), payload.blockOutlineModes(),
                payload.blockInnerX(), payload.blockInnerZ(), payload.curveOutlines());
    }

    public static void clear() {
        snapshot = Snapshot.empty();
    }

    public static Snapshot snapshot() {
        return snapshot;
    }

    public record Snapshot(ResourceLocation dimension, BlockPos first, BlockPos second,
                           List<BlockPos> blocks, List<Integer> blockStates,
                           List<Integer> blockOutlineModes,
                           List<Float> blockInnerX, List<Float> blockInnerZ,
                           List<CurveOutlineBox> curveOutlines) {
        public static Snapshot empty() {
            return new Snapshot(null, null, null, List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
        }
    }
}
