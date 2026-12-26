package dev.createoddities.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Pure diagnostic passthrough for partial-model vertices. It deliberately does
 * not alter vertex data; it only records the first few colors per partial
 * model so we can distinguish pre-shaded vertex colors from missing lightmap
 * or overlapping geometry.
 */
public final class TrackVertexDiagnostic implements VertexConsumer {
    private static final Logger LOGGER = LoggerFactory.getLogger("Create Oddities");
    private static final Map<String, AtomicInteger> COLOR_LOGS = new ConcurrentHashMap<>();
    private static final Map<String, Boolean> LIGHT_LOGGED = new ConcurrentHashMap<>();

    private final VertexConsumer delegate;
    private final String model;

    public TrackVertexDiagnostic(VertexConsumer delegate, String model) {
        this.delegate = delegate;
        this.model = model;
    }

    public static void logLightOnce(String model, int light) {
        if (LIGHT_LOGGED.putIfAbsent(model, Boolean.TRUE) == null) {
            LOGGER.info("Track light diag: model={} packedLight=0x{} sky={} block={}",
                    model, Integer.toHexString(light), (light >>> 16) & 0xF, (light >>> 4) & 0xF);
        }
    }

    @Override
    public VertexConsumer addVertex(float x, float y, float z) {
        delegate.addVertex(x, y, z);
        return this;
    }

    @Override
    public VertexConsumer setColor(int red, int green, int blue, int alpha) {
        AtomicInteger count = COLOR_LOGS.computeIfAbsent(model, key -> new AtomicInteger());
        if (count.incrementAndGet() <= 4) {
            LOGGER.info("Track vertex diag: model={} color=({},{},{},{})",
                    model, red & 0xFF, green & 0xFF, blue & 0xFF, alpha & 0xFF);
        }
        delegate.setColor(red, green, blue, alpha);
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
        delegate.setNormal(x, y, z);
        return this;
    }
}
