package dev.createoddities.network;

/**
 * One oriented Create track selection shape for the wrench curve preview:
 * world-space position and the two axis rotations returned by
 * TrackRenderer.getModelAngles(normal, tangent).
 */
public record CurveOutlinePose(float x, float y, float z, float angleX, float angleY,
                               boolean keepTransverse, int curveGroup) {
}
