package dev.createoddities.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.enums.config.EDhApiDepthDirection;
import com.seibel.distanthorizons.api.objects.DhApiResult;
import dev.createoddities.CreateOddities;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import org.lwjgl.opengl.GL11;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Imports Distant Horizons' depth buffer into Minecraft's current depth buffer
 * before custom track geometry is drawn. DH can render its LOD into its own
 * framebuffer; without this full-screen depth-only comparison, later custom
 * track VBOs would ignore DH buildings and appear on top of them.
 */
@EventBusSubscriber(modid = CreateOddities.MODID, value = Dist.CLIENT,
        bus = EventBusSubscriber.Bus.MOD)
public final class TrackDhDepthBridge {
    private static final Logger LOGGER = LoggerFactory.getLogger("Create Oddities");
    private static ShaderInstance shader;
    private static boolean loggedFailure;

    private TrackDhDepthBridge() {
    }

    @SubscribeEvent
    public static void registerShaders(RegisterShadersEvent event) throws java.io.IOException {
        event.registerShader(new ShaderInstance(
                event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath(CreateOddities.MODID, "depth_blit"),
                DefaultVertexFormat.POSITION), instance -> shader = instance);
    }

    public static void apply() {
        if (shader == null || !ModList.get().isLoaded("distanthorizons")
                || !DistantHorizonsTrackLod.isFarRenderingEnabled()) {
            return;
        }
        try {
            DhApiResult<Integer> result = DhApi.Delayed.renderProxy.getDhDepthTextureGlId();
            if (result == null || !result.success || result.payload == null) {
                return;
            }
            int depthTexture = result.payload;
            EDhApiDepthDirection dhDirection = DhApi.Delayed.renderProxy.getDepthDirection();
            EDhApiDepthDirection mcDirection = EDhApiDepthDirection.FORWARD_Z;
            try {
                java.lang.reflect.Method method = DhApi.Delayed.renderProxy.getClass()
                        .getMethod("getMcDepthDirection");
                Object value = method.invoke(DhApi.Delayed.renderProxy);
                if (value instanceof EDhApiDepthDirection direction) {
                    mcDirection = direction;
                }
            } catch (ReflectiveOperationException ignored) {
                // Older compile-time API lacks the accessor; MC 1.21 uses forward Z.
            }
            boolean invert = dhDirection != mcDirection;

            BufferBuilder builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
            builder.addVertex(-1.0F, -1.0F, 0.0F);
            builder.addVertex(1.0F, -1.0F, 0.0F);
            builder.addVertex(1.0F, 1.0F, 0.0F);
            builder.addVertex(-1.0F, 1.0F, 0.0F);
            MeshData mesh = builder.build();
            if (mesh == null) {
                return;
            }

            RenderSystem.setShader(() -> shader);
            RenderSystem.setShaderTexture(0, depthTexture);
            var uniform = shader.getUniform("DepthInvert");
            if (uniform != null) {
                uniform.set(invert ? 1.0F : 0.0F);
            }
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            RenderSystem.colorMask(false, false, false, false);
            RenderSystem.disableBlend();
            RenderSystem.disableCull();
            GL11.glDepthFunc(mcDirection == EDhApiDepthDirection.FORWARD_Z ? GL11.GL_LEQUAL : GL11.GL_GEQUAL);
            BufferUploader.drawWithShader(mesh);
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.depthMask(true);
            RenderSystem.enableBlend();
            RenderSystem.enableCull();
        } catch (Throwable throwable) {
            if (!loggedFailure) {
                loggedFailure = true;
                LOGGER.warn("Could not import Distant Horizons depth for custom tracks: {}", throwable.toString());
            }
        }
    }
}
