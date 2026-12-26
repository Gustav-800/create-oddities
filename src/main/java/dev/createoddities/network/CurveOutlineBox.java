package dev.createoddities.network;

/**
 * An oriented box for the wrench curve preview: the world-space center plus
 * three half-extent axis vectors. The eight corners are center +- ax +- ay +- az.
 */
public record CurveOutlineBox(
        float centerX, float centerY, float centerZ,
        float axisXx, float axisXy, float axisXz,
        float axisYx, float axisYy, float axisYz,
        float axisZx, float axisZy, float axisZz) {
}
