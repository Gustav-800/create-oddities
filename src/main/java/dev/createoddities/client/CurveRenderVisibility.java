package dev.createoddities.client;

import com.simibubi.create.content.trains.track.BezierConnection;
import dev.createoddities.config.OdditiesConfig;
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
        // Flywheel creates TrackVisuals once; a per-tick flag can be false
        // during world load, leaving original track visuals alive forever.
        // Suppress them for the whole time the DH track module is enabled.
        if (ModList.get().isLoaded("distanthorizons")
                && OdditiesConfig.isDistantHorizonsTrackLodEnabled()) {
            return false;
        }
        return connection.isPrimary();
    }
}
