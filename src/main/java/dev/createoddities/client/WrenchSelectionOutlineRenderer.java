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
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import java.util.List;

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
        List<BlockPos> blocks = snapshot.blocks();
        List<Integer> states = snapshot.blockStates();
        for (int i = 0; i < blocks.size(); i++) {
            BlockPos pos = blocks.get(i);
            BlockState state = i < states.size() ? Block.stateById(states.get(i)) : null;
            if (state != null && !state.isAir()) {
                VoxelShape shape = state.getShape(level, pos, CollisionContext.empty());
                if (!shape.isEmpty()) {
                    renderShape(ms, lines, pos, shape);
                    continue;
                }
            }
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

    private static void renderShape(PoseStack ms, VertexConsumer lines, BlockPos pos, VoxelShape shape) {
        ms.pushPose();
        ms.translate(pos.getX(), pos.getY(), pos.getZ());
        PoseStack.Pose transform = ms.last();
        shape.forAllEdges((x1, y1, z1, x2, y2, z2) -> {
            float dx = (float) (x2 - x1);
            float dy = (float) (y2 - y1);
            float dz = (float) (z2 - z1);
            float length = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (length < 1.0E-5F) {
                return;
            }
            dx /= length;
            dy /= length;
            dz /= length;
            lines.addVertex(transform, (float) x1, (float) y1, (float) z1)
                    .setColor(1.0F, 0.1F, 0.1F, 1.0F)
                    .setNormal(transform, dx, dy, dz);
            lines.addVertex(transform, (float) x2, (float) y2, (float) z2)
                    .setColor(1.0F, 0.1F, 0.1F, 1.0F)
                    .setNormal(transform, dx, dy, dz);
        });
        ms.popPose();
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (Minecraft.getInstance().level == null) {
            WrenchSelectionState.clear();
        }
    }
}
