package dev.createoddities.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Applies Minecraft's block-model directional shade to vertices produced by
 * Catnip's partial-model renderer.
 *
 * <p>In 1.21 the cutout shader only multiplies the texture by vertex color and
 * the baked lightmap; it does not read the normal. Block rendering therefore
 * applies the per-face shade (up 1.0, down 0.5, north/south 0.8, east/west 0.6)
 * on the CPU. Catnip's SuperByteBuffer emits white vertex colors and only sets
 * UV2, so using it to bake a static VBO directly loses that shading and makes
 * the track look flat or shadow-inverted.</p>
 */
public final class ShadedVertexConsumer implements VertexConsumer {
    private static final Logger DEBUG_LOGGER = LoggerFactory.getLogger("Create Oddities");
    private static final AtomicInteger DEBUG_LOGGED = new AtomicInteger();

    private final VertexConsumer delegate;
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

    public ShadedVertexConsumer(VertexConsumer delegate) {
        this.delegate = delegate;
    }

    @Override
    public VertexConsumer addVertex(float x, float y, float z) {
        flushUnappliedColor();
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
        int outRed = scale(red, shade);
        int outGreen = scale(green, shade);
        int outBlue = scale(blue, shade);
        if (DEBUG_LOGGED.incrementAndGet() <= 12) {
            DEBUG_LOGGER.info("Shade diag: color=({},{},{},{}) normal=({},{},{}) shade={} out=({},{},{})",
                    red & 0xFF, green & 0xFF, blue & 0xFF, alpha & 0xFF,
                    normalX, normalY, normalZ, shade, outRed, outGreen, outBlue);
        }
        delegate.setColor(outRed, outGreen, outBlue, alpha & 0xFF);
        colorSent = true;
    }

    private void flushUnappliedColor() {
        if (colorPending && !colorSent) {
            sendShadedColor();
        }
    }

    private static int scale(int channel, float shade) {
        // DefaultSuperByteBuffer passes color channels from signed bytes. A
        // white channel (255) therefore arrives as -1; treat it as unsigned.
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
