package dev.createoddities.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.enums.rendering.EDhApiRenderPass;
import com.seibel.distanthorizons.api.methods.events.abstractEvents.DhApiBeforeApplyShaderRenderEvent;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiCancelableEventParam;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiRenderParam;
import net.minecraft.client.Minecraft;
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
            DhApi.events.bind(DhApiBeforeApplyShaderRenderEvent.class,
                    new DhApiBeforeApplyShaderRenderEvent() {
                        @Override
                        public void beforeRender(DhApiCancelableEventParam<DhApiRenderParam> event) {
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

    public static void applyDepthStateForDh() {
        try {
            if (DhApi.Delayed.renderProxy.getDepthDirection()
                    == com.seibel.distanthorizons.api.enums.config.EDhApiDepthDirection.REVERSE_Z) {
                GL11.glDepthRange(1.0, 0.0);
                GL11.glDepthFunc(GL11.GL_GEQUAL);
            }
        } catch (Throwable ignored) {
            // Fall back to Minecraft's default forward depth state.
        }
    }

    private static void renderTracks(DhApiRenderParam parameter) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.player == null
                || !DistantHorizonsTrackLod.isFarRenderingEnabled()
                || parameter.renderPass == EDhApiRenderPass.TRANSPARENT) {
            return;
        }
        try {
            Matrix4f modelView = new Matrix4f().set(parameter.mcModelViewMatrix.getValuesAsArray()).transpose();
            Matrix4f projection = new Matrix4f().set(parameter.mcProjectionMatrix.getValuesAsArray()).transpose();
            Vec3 camera = mc.gameRenderer.getMainCamera().getPosition();
            GlStateSnapshot snapshot = GlStateSnapshot.capture();
            try {
                TrackGraphCurveRenderer.renderDeferred(modelView, projection, camera);
                TrackGraphStraightRenderer.renderDeferred(modelView, projection, camera);
            } finally {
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
