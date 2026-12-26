package dev.createoddities.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.createoddities.CreateOddities;
import dev.createoddities.network.WrenchSelectionState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/**
 * Red wireframe preview for the server-selected wrench removal path.
 */
@EventBusSubscriber(modid = CreateOddities.MODID, value = Dist.CLIENT)
public final class WrenchSelectionOutlineRenderer {
    private WrenchSelectionOutlineRenderer() {
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_WEATHER) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            return;
        }
        WrenchSelectionState.Snapshot snapshot = WrenchSelectionState.snapshot();
        if (snapshot.dimension() == null
                || !snapshot.dimension().equals(level.dimension().location())
                || (snapshot.blocks().isEmpty() && snapshot.curvePoints().isEmpty())) {
            return;
        }

        PoseStack ms = event.getPoseStack();
        Vec3 camera = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();
        VertexConsumer lines = buffer.getBuffer(RenderType.lines());

        ms.pushPose();
        ms.translate(-camera.x, -camera.y, -camera.z);
        for (var pos : snapshot.blocks()) {
            LevelRenderer.renderLineBox(ms, lines, new AABB(pos).inflate(0.06),
                    1.0F, 0.12F, 0.12F, 1.0F);
        }
        for (var pos : snapshot.curvePoints()) {
            LevelRenderer.renderLineBox(ms, lines, new AABB(pos).inflate(0.35),
                    1.0F, 0.08F, 0.08F, 1.0F);
        }
        ms.popPose();

        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        buffer.endBatch(RenderType.lines());
        RenderSystem.depthMask(true);
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (Minecraft.getInstance().level == null) {
            WrenchSelectionState.clear();
        }
    }
}
