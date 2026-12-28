package dev.createoddities.client;

import com.simibubi.create.content.trains.track.BezierConnection;

/**
 * Delegates curve rendering to the custom far-track renderer only while the
 * DH far-distance train rendering system is actually active. Otherwise
 * Create's normal primary-endpoint curve rendering is kept so disabling DH or
 * the module does not remove curves.
 */
public final class CurveRenderVisibility {
    private CurveRenderVisibility() {
    }

    public static boolean shouldRender(BezierConnection connection) {
        // Flywheel creates TrackVisuals once; a per-tick flag can be false
        // during world load, leaving original track visuals alive forever.
        // Suppress them for the whole time the DH far-train module is active.
        if (DistantHorizonsTrackLod.isFarRenderingEnabled()) {
            return false;
        }
        return connection.isPrimary();
    }
}
