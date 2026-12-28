package dev.createoddities.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.methods.events.abstractEvents.DhApiAfterRenderEvent;
import com.seibel.distanthorizons.api.methods.events.abstractEvents.DhApiBeforeGenericRenderCleanupEvent;
import com.seibel.distanthorizons.api.methods.events.abstractEvents.DhApiBeforeGenericRenderSetupEvent;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiEventParam;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiRenderParam;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Draws the custom track VBOs during Distant Horizons' own render pass.
 *
 * <p>DH renders LOD terrain and its depth into its own framebuffer; geometry
 * drawn later at Minecraft's AFTER_WEATHER stage therefore cannot be occluded
 * by DH buildings. Drawing from the DH generic-render setup callback keeps
 * the same DH framebuffer/depth buffer active, so the normal DH depth test
 * resolves buildings, terrain and track geometry consistently.</p>
 */
public final class DistantHorizonsTrackHook {
    private static final Logger LOGGER = LoggerFactory.getLogger("Create Oddities");
    private static final long FRAME_WINDOW_NANOS = 100_000_000L;
    private static volatile long lastRenderNanos;
    private static boolean registered;
    private static boolean loggedFailure;

    // ------------------------------------------------------------------
    // Smoke occlusion diagnostics (temporary investigation aid).
    // Records a short timeline of render callbacks (vanilla
    // RenderLevelStageEvent stages + DH callbacks) and the last DH render
    // parameters so the per-second smoke diagnostic can show what runs
    // before/after the far-smoke draw. Disable with
    // -Dcreateoddities.smoke.diag=false.
    // ------------------------------------------------------------------
    private static final boolean SMOKE_DIAG_ENABLED =
            !"false".equalsIgnoreCase(System.getProperty("createoddities.smoke.diag", "true"));
    private static final int TIMELINE_CAPACITY = 64;
    private static final String[] TIMELINE_NAMES = new String[TIMELINE_CAPACITY];
    private static final long[] TIMELINE_NANOS = new long[TIMELINE_CAPACITY];
    private static int timelineHead;
    private static int timelineCount;
    private static volatile String dhParamSummary = "(none)";
    private static volatile String dhGraphicsConfigSummary = "(not sampled)";

    public static boolean smokeDiagEnabled() {
        return SMOKE_DIAG_ENABLED;
    }

    public static void noteTimeline(String name) {
        if (!SMOKE_DIAG_ENABLED) {
            return;
        }
        long now = System.nanoTime();
        int idx = (timelineHead + timelineCount) % TIMELINE_CAPACITY;
        TIMELINE_NAMES[idx] = name;
        TIMELINE_NANOS[idx] = now;
        if (timelineCount < TIMELINE_CAPACITY) {
            timelineCount++;
        } else {
            timelineHead = (timelineHead + 1) % TIMELINE_CAPACITY;
        }
    }

    public static String timelineSummary() {
        if (timelineCount == 0) {
            return "[]";
        }
        long base = TIMELINE_NANOS[timelineHead];
        StringBuilder sb = new StringBuilder(512);
        sb.append('[');
        for (int i = 0; i < timelineCount; i++) {
            int idx = (timelineHead + i) % TIMELINE_CAPACITY;
            if (i > 0) {
                sb.append(" > ");
            }
            sb.append(TIMELINE_NAMES[idx]).append('@')
                    .append(String.format(java.util.Locale.ROOT, "%.2f", (TIMELINE_NANOS[idx] - base) / 1_000_000.0))
                    .append("ms");
        }
        sb.append(']');
        return sb.toString();
    }

    public static String dhParamSummary() {
        return dhParamSummary;
    }

    public static String dhGraphicsConfigSummary() {
        if (!"(not sampled)".equals(dhGraphicsConfigSummary)) {
            return dhGraphicsConfigSummary;
        }
        try {
            Class<?> gr = Class.forName(
                    "com.seibel.distanthorizons.core.config.Config$Client$Advanced$Graphics$GenericRendering");
            Object cloud = gr.getField("enableCloudRendering").get(null);
            Object generic = gr.getField("enableGenericRendering").get(null);
            java.lang.reflect.Method get = cloud.getClass().getMethod("get");
            dhGraphicsConfigSummary = "enableCloudRendering=" + get.invoke(cloud)
                    + " enableGenericRendering=" + get.invoke(generic);
        } catch (Throwable throwable) {
            dhGraphicsConfigSummary = "(unavailable: " + throwable + ")";
        }
        return dhGraphicsConfigSummary;
    }

    // One-per-second diagnostic for the DH generic-object renderer call
    // sequence. It answers whether the two BeforeGenericRenderSetup calls in
    // a frame really have identical RenderParams and the same FBO, and how
    // many frames do not follow that pattern (which made stamp-based dedupe
    // skip frames and flicker the far models).
    private static long dhDiagWindowNanos = System.nanoTime();
    private static long dhDiagWindowCalls;
    private static long dhSameStampAsPrev;
    private static long dhDiffStampAsPrev;
    private static long dhDiffPartialTicks;
    private static long dhDiffRenderPass;
    private static long dhDiffMatrix;
    private static long dhDiffWorldY;
    private static long dhFboChanges;
    private static long dhPrevCallNanos;
    private static int dhPrevFbo = Integer.MIN_VALUE;
    private static int dhPrevPartialBits = Integer.MIN_VALUE;
    private static int dhPrevRenderPass = Integer.MIN_VALUE;
    private static int dhPrevMatrixHash = Integer.MIN_VALUE;
    private static int dhPrevWorldY = Integer.MIN_VALUE;
    private static long dhMaxGapNanos;

    // Call-sequence based dedupe. DH always calls the generic-object renderer
    // twice per frame (first the SSAO-enabled group pass, then after SSAO the
    // ordinary group pass). partialTicks can repeat across consecutive frames,
    // so it cannot be used as a frame id; instead:
    //   * a stamp different from the previous call starts a new pair and is
    //     skipped (this is the first/SSAO-group call);
    //   * the next call with the same stamp is drawn (post-SSAO call);
    //   * a further call with the same stamp must be the first call of the
    //     next frame when partialTicks repeated across the frame boundary:
    //     reset and skip it, letting the following call draw.
    private static int lastRenderSetupStamp = Integer.MIN_VALUE;
    private static boolean renderSetupDrawnForStamp;
    private static int renderSetupStamp(DhApiRenderParam parameter) {
        int stamp = Float.floatToIntBits(parameter.partialTicks);
        stamp = 31 * stamp + (parameter.renderPass == null ? 0 : parameter.renderPass.ordinal());
        stamp = 31 * stamp + parameter.worldYOffset;
        stamp = 31 * stamp + java.util.Arrays.hashCode(parameter.dhModelViewMatrix.getValuesAsArray());
        stamp = 31 * stamp + java.util.Arrays.hashCode(parameter.dhProjectionMatrix.getValuesAsArray());
        return stamp;
    }

    private static void diagDhSetup(DhApiRenderParam parameter) {
        long now = System.nanoTime();
        dhDiagWindowCalls++;
        if (dhPrevCallNanos != 0L) {
            long gap = now - dhPrevCallNanos;
            if (gap > dhMaxGapNanos) {
                dhMaxGapNanos = gap;
            }
        }
        int fbo = Integer.MIN_VALUE;
        try {
            fbo = GL30.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
        } catch (Throwable ignored) {
        }
        int partialBits = Float.floatToIntBits(parameter.partialTicks);
        int passOrd = parameter.renderPass == null ? -1 : parameter.renderPass.ordinal();
        int matrixHash = 31 * java.util.Arrays.hashCode(parameter.dhModelViewMatrix.getValuesAsArray())
                + java.util.Arrays.hashCode(parameter.dhProjectionMatrix.getValuesAsArray());
        if (dhPrevCallNanos != 0L) {
            boolean same = partialBits == dhPrevPartialBits && passOrd == dhPrevRenderPass
                    && matrixHash == dhPrevMatrixHash && parameter.worldYOffset == dhPrevWorldY;
            if (same) {
                dhSameStampAsPrev++;
            } else {
                dhDiffStampAsPrev++;
            }
            if (partialBits != dhPrevPartialBits) dhDiffPartialTicks++;
            if (passOrd != dhPrevRenderPass) dhDiffRenderPass++;
            if (matrixHash != dhPrevMatrixHash) dhDiffMatrix++;
            if (parameter.worldYOffset != dhPrevWorldY) dhDiffWorldY++;
            if (dhPrevFbo != Integer.MIN_VALUE && fbo != dhPrevFbo) dhFboChanges++;
        }
        dhPrevCallNanos = now;
        dhPrevFbo = fbo;
        dhPrevPartialBits = partialBits;
        dhPrevRenderPass = passOrd;
        dhPrevMatrixHash = matrixHash;
        dhPrevWorldY = parameter.worldYOffset;
        if (now - dhDiagWindowNanos >= 1_000_000_000L) {
            long windowMs = Math.max(1L, (now - dhDiagWindowNanos) / 1_000_000L);
            LOGGER.info("[FarTrainDiag][dh] windowMs={} setupCalls={} sameStampAsPrev={} diffStampAsPrev={} diff[partialTicks={},renderPass={},matrix={},worldY={}] fboChanges={} maxGapMs={}",
                    windowMs, dhDiagWindowCalls, dhSameStampAsPrev, dhDiffStampAsPrev,
                    dhDiffPartialTicks, dhDiffRenderPass, dhDiffMatrix, dhDiffWorldY, dhFboChanges,
                    dhMaxGapNanos / 1_000_000.0);
            dhDiagWindowNanos = now;
            dhDiagWindowCalls = 0L;
            dhSameStampAsPrev = 0L;
            dhDiffStampAsPrev = 0L;
            dhDiffPartialTicks = 0L;
            dhDiffRenderPass = 0L;
            dhDiffMatrix = 0L;
            dhDiffWorldY = 0L;
            dhFboChanges = 0L;
            dhMaxGapNanos = 0L;
        }
    }

    private DistantHorizonsTrackHook() {
    }

    public static boolean hasRenderedThisFrame() {
        return System.nanoTime() - lastRenderNanos < FRAME_WINDOW_NANOS;
    }

    public static void register() {
        if (registered || !ModList.get().isLoaded("distanthorizons")) {
            return;
        }
        try {
            DhApi.events.bind(DhApiBeforeGenericRenderSetupEvent.class,
                    new DhApiBeforeGenericRenderSetupEvent() {
                        @Override
                        public void beforeSetup(DhApiEventParam<DhApiRenderParam> event) {
                            renderTracks(event.value);
                        }
                    });
            // Timeline-only diagnostics: these callbacks no longer draw anything.
            DhApi.events.bind(DhApiBeforeGenericRenderCleanupEvent.class,
                    new DhApiBeforeGenericRenderCleanupEvent() {
                        @Override
                        public void beforeCleanup(DhApiEventParam<DhApiRenderParam> event) {
                            noteTimeline("dh-cleanup");
                        }
                    });
            DhApi.events.bind(DhApiAfterRenderEvent.class,
                    new DhApiAfterRenderEvent() {
                        @Override
                        public void afterRender(DhApiEventParam<Void> event) {
                            noteTimeline("dh-afterRender");
                        }
                    });
            registered = true;
        } catch (Throwable throwable) {
            if (!loggedFailure) {
                loggedFailure = true;
                LOGGER.warn("Could not register Distant Horizons track render hook: {}", throwable.toString());
            }
        }
    }

    /**
     * DH renders with raw GL and changes state outside GlStateManager. Its
     * post-processing can therefore leave the GlStateManager cache stale.
     * Force the exact state cutoutMipped needs before near-track drawing.
     */
    public static void applyNearTrackGlState() {
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthFunc(GL11.GL_LEQUAL);
        GL11.glDepthMask(true);
        GL11.glEnable(GL11.GL_CULL_FACE);
        GL11.glCullFace(GL11.GL_BACK);
        GL11.glFrontFace(GL11.GL_CCW);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
        GL11.glColorMask(true, true, true, true);
        GL11.glPolygonMode(GL11.GL_FRONT_AND_BACK, GL11.GL_FILL);
    }

    public static void applyDepthStateForDh() {
        // DH's LOD depth buffer is reverse-Z (near = 1, far = 0). Testing
        // with the vanilla LEQUAL function lets geometry farther than the
        // terrain pass in front of it, which made track ties show through
        // the ground in the far pass. Force GEQUAL for this DH-only draw.
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthMask(true);
        GL11.glDepthFunc(GL11.GL_GEQUAL);
    }

    private static void renderTracks(DhApiRenderParam parameter) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.player == null
                || !DistantHorizonsTrackLod.isFarRenderingEnabled()) {
            return;
        }
        diagDhSetup(parameter);
        dhParamSummary = "partialTicks=" + parameter.partialTicks
                + " renderPass=" + parameter.renderPass
                + " worldYOffset=" + parameter.worldYOffset;
        int renderStamp = renderSetupStamp(parameter);
        if (renderStamp != lastRenderSetupStamp) {
            lastRenderSetupStamp = renderStamp;
            renderSetupDrawnForStamp = false;
            noteTimeline("dh-setup1-skip");
            return;
        }
        if (renderSetupDrawnForStamp) {
            renderSetupDrawnForStamp = false;
            noteTimeline("dh-setupC-skip");
            return;
        }
        renderSetupDrawnForStamp = true;
        noteTimeline("dh-setup2-draw");
        try {
            Matrix4f modelView = new Matrix4f().set(parameter.dhModelViewMatrix.getValuesAsArray()).transpose();
            Matrix4f projection = new Matrix4f().set(parameter.dhProjectionMatrix.getValuesAsArray()).transpose();
            Vec3 camera = mc.gameRenderer.getMainCamera().getPosition();
            // Use the exact DH matrices used by drawWithShader, expressed as
            // world->clip, for a conservative side-plane AABB test. Frustum's
            // near/far convention does not match DH's projection.
            Matrix4f clipFromWorld = FarTrackCuller.clipFromWorld(
                    projection, modelView, camera.x, camera.y, camera.z);
            GlStateSnapshot snapshot = GlStateSnapshot.capture();
            try {
                TrackGraphCurveRenderer.renderDeferred(modelView, projection, camera, clipFromWorld);
                TrackGraphStraightRenderer.renderDeferred(modelView, projection, camera, clipFromWorld);
                FarTrainRenderer.renderDeferred(modelView, projection, camera, clipFromWorld);
            } finally {
                // ShaderInstance.clear() also performs raw GL work:
                // glUseProgram(0) and unbinds every sampler texture. Run it
                // BEFORE restoring DH's raw GL snapshot, otherwise the restore
                // is immediately undone and DH's subsequent cloud/fog pass can
                // sample unbound textures and render black.
                // The RenderSystem cache resets let the next Minecraft/Create
                // setup genuinely rebind its shader instead of reusing DH's.
                ShaderInstance current = RenderSystem.getShader();
                if (current != null) {
                    current.clear();
                }
                RenderSystem.setShader(() -> null);
                for (int i = 0; i < 3; i++) {
                    RenderSystem.setShaderTexture(i, 0);
                }
                RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
                snapshot.restore();
            }
            lastRenderNanos = System.nanoTime();
        } catch (Throwable throwable) {
            if (!loggedFailure) {
                loggedFailure = true;
                LOGGER.warn("Could not draw tracks inside Distant Horizons pass: {}", throwable.toString());
            }
        }
    }
}
