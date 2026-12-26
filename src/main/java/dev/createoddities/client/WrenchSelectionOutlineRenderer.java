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
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import com.simibubi.create.AllShapes;
import dev.createoddities.content.track.LongTrainTrackBlock;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackShape;
import com.simibubi.create.content.trains.track.TrackVoxelShapes;
import dev.engine_room.flywheel.lib.transform.TransformStack;
import net.createmod.catnip.math.AngleHelper;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import com.mojang.math.Axis;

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
            if (state != null && !state.isAir() && state.getBlock() instanceof TrackBlock trackBlock) {
                ms.pushPose();
                ms.translate(pos.getX(), pos.getY(), pos.getZ());
                if (trackBlock instanceof LongTrainTrackBlock) {
                    ms.translate(0.5, 0.0, 0.5);
                    ms.mulPose(Axis.YP.rotation(LongTrainTrackBlock.getOutlineRotation(state)));
                    ms.translate(-0.5, 0.0, -0.5);
                    renderShapeLocal(ms, lines, LongTrainTrackBlock.getOutlineShape());
                } else {
                    renderCreateTrackShape(ms, lines, state.getValue(TrackBlock.SHAPE));
                }
                ms.popPose();
                continue;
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

    private static final VoxelShape LONG_CROSS = Shapes.or(
            TrackVoxelShapes.longOrthogonalZ(), TrackVoxelShapes.longOrthogonalX());
    private static final VoxelShape LONG_ORTHO = TrackVoxelShapes.longOrthogonalZ();
    private static final VoxelShape LONG_ORTHO_OFFSET = TrackVoxelShapes.longOrthogonalZOffset();

    private static void renderCreateTrackShape(PoseStack ms, VertexConsumer lines, TrackShape shape) {
        float angle45 = Mth.PI / 4;
        TransformStack<?> msr = TransformStack.of(ms);
        if (shape == TrackShape.XO || shape == TrackShape.CR_NDX || shape == TrackShape.CR_PDX) {
            renderShapeLocal(ms, lines, AllShapes.TRACK_ORTHO.get(Direction.EAST));
        } else if (shape == TrackShape.ZO || shape == TrackShape.CR_NDZ || shape == TrackShape.CR_PDZ) {
            renderShapeLocal(ms, lines, AllShapes.TRACK_ORTHO.get(Direction.SOUTH));
        }
        if (shape == TrackShape.PD || shape == TrackShape.CR_PDX || shape == TrackShape.CR_PDZ) {
            msr.rotateCentered(angle45, Direction.UP);
            renderShapeLocal(ms, lines, LONG_ORTHO);
        } else if (shape == TrackShape.ND || shape == TrackShape.CR_NDX || shape == TrackShape.CR_NDZ) {
            msr.rotateCentered((float) (-Math.PI / 4), Direction.UP);
            renderShapeLocal(ms, lines, LONG_ORTHO);
        }
        if (shape == TrackShape.CR_O) {
            renderShapeLocal(ms, lines, AllShapes.TRACK_CROSS);
        } else if (shape == TrackShape.CR_D) {
            msr.rotateCentered(angle45, Direction.UP);
            renderShapeLocal(ms, lines, LONG_CROSS);
        }
        if (shape == TrackShape.AE || shape == TrackShape.AN || shape == TrackShape.AW || shape == TrackShape.AS) {
            msr.translate(0, 1, 0);
            msr.rotateCentered(Mth.PI - AngleHelper.rad(shape.getModelRotation()), Direction.UP);
            msr.rotateX(angle45);
            msr.translate(0, -3 / 16f, 1 / 16f);
            renderShapeLocal(ms, lines, LONG_ORTHO);
        }
    }

    private static void renderShapeLocal(PoseStack ms, VertexConsumer lines, VoxelShape shape) {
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
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (Minecraft.getInstance().level == null) {
            WrenchSelectionState.clear();
        }
    }
}
