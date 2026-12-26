package dev.createoddities.client;

import net.minecraft.world.phys.AABB;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/**
 * Conservative screen-space culling for the DH far-track pass.
 *
 * <p>The matrices are the exact DH matrices used by
 * {@code VertexBuffer.drawWithShader}, so there is no mismatch between the
 * culling space and the rendered geometry. Only the left/right/top/bottom
 * clip planes are tested; near/far clipping is left to DH and the existing
 * maximum-distance filter.</p>
 */
public final class FarTrackCuller {
    private static final Vector4f SCRATCH = new Vector4f();

    private FarTrackCuller() {
    }

    public static Matrix4f clipFromWorld(Matrix4f projection, Matrix4f modelView,
                                         double cameraX, double cameraY, double cameraZ) {
        return new Matrix4f(projection)
                .mul(modelView)
                .translate((float) -cameraX, (float) -cameraY, (float) -cameraZ);
    }

    public static boolean isVisible(Matrix4f clipFromWorld, AABB bounds) {
        Vector4f corner = SCRATCH;
        boolean anyInFront = false;
        boolean allLeft = true;
        boolean allRight = true;
        boolean allBottom = true;
        boolean allTop = true;
        for (int i = 0; i < 8; i++) {
            double x = (i & 1) == 0 ? bounds.minX : bounds.maxX;
            double y = (i & 2) == 0 ? bounds.minY : bounds.maxY;
            double z = (i & 4) == 0 ? bounds.minZ : bounds.maxZ;
            clipFromWorld.transform(corner.set(x, y, z, 1.0));
            if (corner.w <= 0.0f) {
                // A box touching or crossing the camera plane cannot be
                // safely rejected with the side planes alone.
                allLeft = false;
                allRight = false;
                allBottom = false;
                allTop = false;
            } else {
                anyInFront = true;
                allLeft &= corner.x < -corner.w;
                allRight &= corner.x > corner.w;
                allBottom &= corner.y < -corner.w;
                allTop &= corner.y > corner.w;
            }
        }
        if (!anyInFront) {
            return false;
        }
        return !(allLeft || allRight || allBottom || allTop);
    }
}
