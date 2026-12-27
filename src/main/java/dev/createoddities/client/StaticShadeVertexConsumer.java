package dev.createoddities.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
/**
 * Applies a camera-independent Minecraft block-model shade while baking
 * partial models into a static VBO.
 *
 * <p>Catnip's {@code ShadeSeparatingSuperByteBuffer} normally computes a fake
 * diffuse color from RenderSystem's current shader light directions. Those
 * directions depend on the camera view, so the result is only valid for the
 * frame that rendered it and cannot be baked into a long-lived VBO. We call
 * {@code disableDiffuse()} before rendering the partial and apply the fixed
 * world-space Direction shade here instead.</p>
 */
public final class StaticShadeVertexConsumer implements VertexConsumer {
    private final VertexConsumer delegate;
    private final boolean forceWhite;
    private int red;
    private int green;
    private int blue;
    private int alpha;
    private boolean colorPending;
    private boolean colorSent;
    private boolean normalSeen;
    private float normalX;
    private float normalY;
    private float normalZ;

    public StaticShadeVertexConsumer(VertexConsumer delegate) {
        this(delegate, false);
    }

    /**
     * When the source buffer has already multiplied in Catnip's camera-dependent
     * fake diffuse, its RGB values are no longer the texture color. For those
     * buffers force the base color to white and apply our own fixed world shade.
     */
    public StaticShadeVertexConsumer(VertexConsumer delegate, boolean forceWhite) {
        this.delegate = delegate;
        this.forceWhite = forceWhite;
    }

    @Override
    public VertexConsumer addVertex(float x, float y, float z) {
        if (colorPending && !colorSent) {
            sendShadedColor();
        }
        colorPending = false;
        colorSent = false;
        normalSeen = false;
        normalX = normalY = normalZ = 0.0F;
        delegate.addVertex(x, y, z);
        return this;
    }

    @Override
    public VertexConsumer setColor(int red, int green, int blue, int alpha) {
        this.red = red;
        this.green = green;
        this.blue = blue;
        this.alpha = alpha;
        this.colorPending = true;
        this.colorSent = false;
        if (normalSeen) {
            sendShadedColor();
        }
        return this;
    }

    @Override
    public VertexConsumer setUv(float u, float v) {
        delegate.setUv(u, v);
        return this;
    }

    @Override
    public VertexConsumer setUv1(int u, int v) {
        delegate.setUv1(u, v);
        return this;
    }

    @Override
    public VertexConsumer setUv2(int u, int v) {
        delegate.setUv2(u, v);
        return this;
    }

    @Override
    public VertexConsumer setNormal(float x, float y, float z) {
        normalX = x;
        normalY = y;
        normalZ = z;
        normalSeen = true;
        if (colorPending) {
            sendShadedColor();
        }
        delegate.setNormal(x, y, z);
        return this;
    }

    private void sendShadedColor() {
        if (colorSent || !colorPending) {
            return;
        }
        float shade = shadeForNormal(normalX, normalY, normalZ);
        int baseRed = forceWhite ? 255 : red;
        int baseGreen = forceWhite ? 255 : green;
        int baseBlue = forceWhite ? 255 : blue;
        int outRed = scale(baseRed, shade);
        int outGreen = scale(baseGreen, shade);
        int outBlue = scale(baseBlue, shade);
        // Catnip's buffer stores colors as signed bytes. White (255) arrives
        // as -1, so always interpret the channel as unsigned before scaling.
        delegate.setColor(outRed, outGreen, outBlue, alpha & 0xFF);
        colorSent = true;
    }

    private static int scale(int channel, float shade) {
        int unsigned = channel & 0xFF;
        return Math.max(0, Math.min(255, Math.round(unsigned * shade)));
    }

    private static float shadeForNormal(float x, float y, float z) {
        float ax = Math.abs(x);
        float ay = Math.abs(y);
        float az = Math.abs(z);
        if (ay >= ax && ay >= az) {
            return y >= 0.0F ? 1.0F : 0.5F;
        }
        if (az >= ax) {
            return 0.8F;
        }
        return 0.6F;
    }
}
