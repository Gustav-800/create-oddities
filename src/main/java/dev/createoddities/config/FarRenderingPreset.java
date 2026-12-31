package dev.createoddities.config;

/**
 * Quality presets for the Distant Horizons far-rendering system.
 *
 * <p>Pixel thresholds are projected screen diameters (at the current window
 * resolution) at which a carriage may keep a detailed level; maximum
 * distances are in blocks. Beyond {@link #trackLineDistance()} real track
 * models are replaced by lightweight coloured line batches in the DH pass.</p>
 */
public enum FarRenderingPreset {
    PERFORMANCE(28.0, 5.0, 256.0, 1024.0, 256.0),
    BALANCED(40.0, 7.0, 384.0, 1536.0, 384.0),
    QUALITY(56.0, 10.0, 512.0, 2048.0, 512.0);

    private final double fullPixelThreshold;
    private final double boxPixelThreshold;
    private final double fullMaxDistance;
    private final double boxMaxDistance;
    private final double trackLineDistance;

    FarRenderingPreset(double fullPixelThreshold, double boxPixelThreshold,
                       double fullMaxDistance, double boxMaxDistance, double trackLineDistance) {
        this.fullPixelThreshold = fullPixelThreshold;
        this.boxPixelThreshold = boxPixelThreshold;
        this.fullMaxDistance = fullMaxDistance;
        this.boxMaxDistance = boxMaxDistance;
        this.trackLineDistance = trackLineDistance;
    }

    /** Projected screen diameter (pixels) below which the full model is dropped. */
    public double fullPixelThreshold() {
        return fullPixelThreshold;
    }

    /** Projected screen diameter (pixels) below which the box falls back to a dot. */
    public double boxPixelThreshold() {
        return boxPixelThreshold;
    }

    /** Maximum distance (blocks) at which the full model is kept. */
    public double fullMaxDistance() {
        return fullMaxDistance;
    }

    /** Maximum distance (blocks) at which box fallback is kept. */
    public double boxMaxDistance() {
        return boxMaxDistance;
    }

    /** Distance (blocks) beyond which real track models become coloured lines. */
    public double trackLineDistance() {
        return trackLineDistance;
    }
}
