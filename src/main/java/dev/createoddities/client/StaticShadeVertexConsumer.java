package dev.createoddities.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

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
    private static final Logger LOGGER = LoggerFactory.getLogger("Create Oddities");
    private static final Map<String, AtomicInteger> DIAG_LOGGED = new ConcurrentHashMap<>();

    private final VertexConsumer delegate;
    private final String label;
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

    public StaticShadeVertexConsumer(VertexConsumer delegate, String label) {
        this.delegate = delegate;
        this.label = label;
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
        int outRed = scale(red, shade);
        int outGreen = scale(green, shade);
        int outBlue = scale(blue, shade);
        AtomicInteger count = DIAG_LOGGED.computeIfAbsent(label, key -> new AtomicInteger());
        if (count.incrementAndGet() <= 24) {
            LOGGER.info("Static shade diag: model={} in=({},{},{}) normal=({},{},{}) shade={} out=({},{},{})",
                    label, red & 0xFF, green & 0xFF, blue & 0xFF, normalX, normalY, normalZ,
                    shade, outRed, outGreen, outBlue);
        }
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
