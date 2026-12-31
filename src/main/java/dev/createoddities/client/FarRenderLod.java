package dev.createoddities.client;

import dev.createoddities.config.FarRenderingPreset;

/**
 * Pure LOD selection logic for far carriages.
 *
 * <p>Levels are chosen from the projected screen diameter of a carriage's
 * bounding radius instead of a fixed block distance, so a huge carriage stays
 * detailed longer than a tiny one. Once a level is active, the lower
 * thresholds for dropping or promoting a level are relaxed by a small
 * hysteresis band to avoid flicker around the boundary.</p>
 */
public final class FarRenderLod {
    public enum CarriageLod {
        FULL,
        BOX,
        DOT
    }

    private static final double HYSTERESIS = 0.85;
    private static final double DISTANCE_HYSTERESIS = 1.15;
    private static final double DOT_TARGET_PIXELS = 4.0;
    private static final double DOT_MIN_WORLD_RADIUS = 0.25;
    private static final double DOT_MAX_WORLD_RADIUS = 8.0;
    private static final double MIN_DISTANCE = 1.0E-4;

    private FarRenderLod() {
    }

    /**
     * Projected screen diameter in pixels of a sphere of {@code radius} at
     * {@code distance}, given the projection's Y scale and the screen height.
     */
    public static double projectedDiameterPixels(double radius, double distance,
                                                 double projectionYScale, double screenHeight) {
        if (!(radius > 0.0) || !(distance > 0.0) || !(projectionYScale > 0.0)
                || !(screenHeight > 0.0)) {
            return 0.0;
        }
        double clampedDistance = Math.max(MIN_DISTANCE, distance);
        return radius * projectionYScale * screenHeight / clampedDistance;
    }

    /**
     * World-space radius of a dot billboard that stays around the target
     * screen size. Clamped so dots neither vanish at extreme distance nor
     * cover the screen up close.
     */
    public static double dotWorldRadius(double distance, double projectionYScale, double screenHeight) {
        if (!(distance > 0.0) || !(projectionYScale > 0.0) || !(screenHeight > 0.0)) {
            return DOT_MIN_WORLD_RADIUS;
        }
        double radius = DOT_TARGET_PIXELS * distance / (projectionYScale * screenHeight);
        return Math.max(DOT_MIN_WORLD_RADIUS, Math.min(DOT_MAX_WORLD_RADIUS, radius));
    }

    /**
     * Chooses the LOD for a carriage. {@code current} is the previously
     * selected level (or {@code null} on first evaluation).
     */
    public static CarriageLod chooseCarriage(FarRenderingPreset preset, double pixels, double distance,
                                             CarriageLod current) {
        FarRenderingPreset p = preset == null ? FarRenderingPreset.BALANCED : preset;
        double fullPixels = p.fullPixelThreshold();
        double boxPixels = p.boxPixelThreshold();
        double fullDistance = p.fullMaxDistance();
        double boxDistance = p.boxMaxDistance();

        boolean rawFull = pixels >= fullPixels && distance <= fullDistance;
        boolean rawBox = pixels >= boxPixels && distance <= boxDistance;
        if (current == null) {
            return rawFull ? CarriageLod.FULL : rawBox ? CarriageLod.BOX : CarriageLod.DOT;
        }
        return switch (current) {
            case FULL -> {
                if (pixels >= fullPixels * HYSTERESIS && distance <= fullDistance * DISTANCE_HYSTERESIS) {
                    yield CarriageLod.FULL;
                }
                if (pixels >= boxPixels * HYSTERESIS && distance <= boxDistance * DISTANCE_HYSTERESIS) {
                    yield CarriageLod.BOX;
                }
                yield CarriageLod.DOT;
            }
            case BOX -> {
                if (rawFull) {
                    yield CarriageLod.FULL;
                }
                if (pixels >= boxPixels * HYSTERESIS && distance <= boxDistance * DISTANCE_HYSTERESIS) {
                    yield CarriageLod.BOX;
                }
                yield CarriageLod.DOT;
            }
            case DOT -> rawFull ? CarriageLod.FULL : rawBox ? CarriageLod.BOX : CarriageLod.DOT;
        };
    }
}
