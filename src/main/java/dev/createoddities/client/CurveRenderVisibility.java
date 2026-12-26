package dev.createoddities.client;

import com.simibubi.create.content.trains.track.BezierConnection;
import net.neoforged.fml.ModList;

/**
 * Delegates curve rendering to the custom far-track renderer only while the
 * Distant Horizons LOD integration is actually active. Otherwise Create's
 * normal primary-endpoint curve rendering is kept so disabling DH or the
 * module does not remove curves.
 */
public final class CurveRenderVisibility {
    private CurveRenderVisibility() {
    }

    public static boolean shouldRender(BezierConnection connection) {
        if (ModList.get().isLoaded("distanthorizons")
                && DistantHorizonsTrackLod.isFarRenderingEnabled()) {
            return false;
        }
        return connection.isPrimary();
    }
}
