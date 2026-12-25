package dev.createoddities.client;

import com.simibubi.create.content.trains.track.BezierConnection;

/**
 * Create normally renders curves only from endpoint block entities, which are
 * unavailable when their chunks are unloaded and are culled beyond
 * TrackRenderer's view distance. Curve rendering is therefore unified in
 * TrackGraphCurveRenderer, using the client track graph for every curve.
 */
public final class CurveRenderVisibility {
    private static boolean createoddities$graphRenderActive;

    private CurveRenderVisibility() {
    }

    /**
     * Endpoint BlockEntities are no longer used for curve rendering. All curves
     * are drawn from the client track graph so a curve is visible from any
     * point along it, independent of endpoint chunks and the 192-block
     * TrackRenderer view distance.
     */
    public static boolean shouldRender(BezierConnection connection) {
        return createoddities$graphRenderActive;
    }

    public static void beginGraphRender() {
        createoddities$graphRenderActive = true;
    }

    public static void endGraphRender() {
        createoddities$graphRenderActive = false;
    }
}
