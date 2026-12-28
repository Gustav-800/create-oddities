package dev.createoddities.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.seibel.distanthorizons.api.DhApi;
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
        int renderStamp = renderSetupStamp(parameter);
        if (renderStamp != lastRenderSetupStamp) {
            lastRenderSetupStamp = renderStamp;
            renderSetupDrawnForStamp = false;
            return;
        }
        if (renderSetupDrawnForStamp) {
            renderSetupDrawnForStamp = false;
            return;
        }
        renderSetupDrawnForStamp = true;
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
