package dev.createoddities.client;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Arrays;
import java.util.Locale;

/**
 * Lightweight per-second performance counters for the far train renderer.
 * Enabled by default; pass -Dcreateoddities.profile.disable=true to disable.
 * Logged as: [FarTrainProfiler] ms window=... name=count/avgMs/maxMs ...
 */
public final class FarTrainProfiler {
    private static final Logger LOGGER = LoggerFactory.getLogger("Create Oddities");
    private static final boolean ENABLED = !Boolean.getBoolean("createoddities.profile.disable");

    public static final int NEAR_TOTAL = 0;
    public static final int FAR_TOTAL = 1;
    public static final int SNAPSHOT = 2;
    public static final int SUPPRESSION = 3;
    public static final int SELECT = 4;
    public static final int VISIBLE_LOOP = 5;
    public static final int BODY_DRAW = 6;
    public static final int BOGEY_LOOP = 7;
    public static final int LAYER_DRAW = 8;
    public static final int WHEEL_CHECK = 9;
    public static final int WHEEL_REBUILD = 10;
    public static final int ACTORS_TOTAL = 11;
    public static final int ACTOR_CONTEXT = 12;
    public static final int ACTOR_RENDER = 13;
    public static final int SMOKE_TICK = 14;
    public static final int SMOKE_NEAR = 15;
    public static final int SMOKE_FAR = 16;
    public static final int COUPLING = 17;
    public static final int SMOKE_COLLECT = 18;
    public static final int SMOKE_BUILD = 19;
    public static final int SMOKE_DRAW = 20;
    public static final int COUNT = 21;

    private static final String[] NAMES = {
            "nearTotal", "farTotal", "snapshot", "suppression", "select", "visibleLoop",
            "bodyDraw", "bogeyLoop", "layerDraw", "wheelCheck", "wheelRebuild", "actorsTotal",
            "actorContext", "actorRender", "smokeTick", "smokeNear", "smokeFar", "coupling",
            "smokeCollect", "smokeBuild", "smokeDraw"
    };
    private static final long[] totalNanos = new long[COUNT];
    private static final long[] maxNanos = new long[COUNT];
    private static final int[] samples = new int[COUNT];
    private static long windowStartNanos = System.nanoTime();

    private FarTrainProfiler() {
    }

    public static void record(int stage, long nanos) {
        if (!ENABLED) {
            return;
        }
        if (nanos < 0L) {
            nanos = 0L;
        }
        totalNanos[stage] += nanos;
        if (nanos > maxNanos[stage]) {
            maxNanos[stage] = nanos;
        }
        samples[stage]++;
        long now = System.nanoTime();
        if (now - windowStartNanos >= 1_000_000_000L) {
            flush(now);
        }
    }

    private static void flush(long now) {
        long elapsedMs = Math.max(1L, (now - windowStartNanos) / 1_000_000L);
        StringBuilder sb = new StringBuilder(512);
        sb.append("[FarTrainProfiler] ms window=").append(elapsedMs);
        for (int i = 0; i < COUNT; i++) {
            if (samples[i] == 0) {
                continue;
            }
            double avg = totalNanos[i] / 1_000_000.0 / samples[i];
            double max = maxNanos[i] / 1_000_000.0;
            sb.append(' ').append(NAMES[i]).append('=')
                    .append(samples[i]).append('/')
                    .append(String.format(Locale.ROOT, "%.3f", avg)).append('/')
                    .append(String.format(Locale.ROOT, "%.3f", max));
        }
        LOGGER.info(sb.toString());
        Arrays.fill(totalNanos, 0L);
        Arrays.fill(maxNanos, 0L);
        Arrays.fill(samples, 0);
        windowStartNanos = now;
    }
}
