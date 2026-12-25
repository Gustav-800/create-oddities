package dev.createoddities.client;

import com.simibubi.create.content.trains.track.BezierConnection;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;

/**
 * Create only builds a curve visual from the primary (start-side) connection.
 * When the start chunk is unloaded but the target chunk is loaded, the target's
 * secondary connection must render the curve instead, otherwise the train
 * traverses an invisible curve.
 */
public final class CurveRenderVisibility {
    private CurveRenderVisibility() {
    }

    public static boolean shouldRender(BezierConnection connection) {
        if (connection.isPrimary()) {
            return true;
        }

        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            return false;
        }

        BlockPos primaryPosition = connection.bePositions.getSecond();
        return level.getChunkSource()
                .getChunkNow(primaryPosition.getX() >> 4, primaryPosition.getZ() >> 4) == null;
    }
}
