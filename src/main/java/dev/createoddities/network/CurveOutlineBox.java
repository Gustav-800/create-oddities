package dev.createoddities.network;

/**
 * Oriented world-space box for the wrench curve preview: center plus three
 * half-extent axis vectors. part=0 tie, 1/2 left/right rail segment.
 */
public record CurveOutlineBox(
        float centerX, float centerY, float centerZ,
        float axisXx, float axisXy, float axisXz,
        float axisYx, float axisYy, float axisYz,
        float axisZx, float axisZy, float axisZz,
        int curveGroup, int part, boolean keepAll) {
}
