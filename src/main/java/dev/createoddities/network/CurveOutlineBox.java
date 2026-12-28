package dev.createoddities.network;

/**
 * Oriented world-space box for the wrench curve preview: center plus three
 * half-extent axis vectors. part=0 tie, 1/2 left/right rail segment.
 * capBack/capForward request the transverse end-face perimeter at the
 * near/far end of this box (used to close the highlighted path where a curve
 * terminates outside the removed block set).
 */
public record CurveOutlineBox(
        float centerX, float centerY, float centerZ,
        float axisXx, float axisXy, float axisXz,
        float axisYx, float axisYy, float axisYz,
        float axisZx, float axisZy, float axisZz,
        int curveGroup, int part, boolean capBack, boolean capForward) {
}
