package dev.createoddities.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.createoddities.CreateOddities;
import dev.createoddities.network.WrenchSelectionState;
import com.simibubi.create.content.equipment.wrench.WrenchItem;
import dev.createoddities.network.CurveOutlinePose;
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
import net.neoforged.bus.api.EventPriority;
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
import net.neoforged.neoforge.client.event.RenderHighlightEvent;
import com.mojang.math.Axis;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.List;

/**
 * Red wireframe preview for the server-selected wrench removal path.
 */
@EventBusSubscriber(modid = CreateOddities.MODID, value = Dist.CLIENT)
public final class WrenchSelectionOutlineRenderer {
    private static final float HALF_THICKNESS = 0.5F / 16.0F;
    private static final PoseStack IDENTITY_STACK = new PoseStack();
    private static final PoseStack.Pose IDENTITY_POSE = IDENTITY_STACK.last();
    private static final VoxelShape CURVE_TRACK_SHAPE = AllShapes.TRACK_ORTHO.get(Direction.SOUTH);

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
                || (snapshot.blocks().isEmpty() && snapshot.curveOutlines().isEmpty())) {
            return;
        }

        PoseStack ms = event.getPoseStack();
        Vec3 camera = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();
        // World-space thick ribbons: each edge is drawn as a camera-facing
        // quad exactly 1/16 block wide, independent of glLineWidth limits.
        VertexConsumer lines = buffer.getBuffer(RenderType.debugQuads());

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
        renderCurveOutlines(ms, lines, snapshot.curveOutlines());
        ms.popPose();

        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        buffer.endBatch(RenderType.debugQuads());
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onBlockHighlight(RenderHighlightEvent.Block event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null
                || !(mc.player.getMainHandItem().getItem() instanceof WrenchItem)) {
            return;
        }
        WrenchSelectionState.Snapshot snapshot = WrenchSelectionState.snapshot();
        if (snapshot.dimension() != null && snapshot.first() != null
                && snapshot.dimension().equals(mc.level.dimension().location())) {
            event.setCanceled(true);
        }
    }

    private static void renderCurveOutlines(PoseStack ms, VertexConsumer quads,
                                            List<CurveOutlinePose> outlines) {
        // Matches Create's TrackBlockOutline.drawCurveSelection transform:
        // the black selection shape is TRACK_ORTHO rotated by the curve point's
        // model angles. Draw the same shape as a red, world-thick outline at
        // each sampled point along the curve.
        for (CurveOutlinePose outline : outlines) {
            ms.pushPose();
            ms.translate(outline.x(), outline.y() + 0.125, outline.z());
            ms.mulPose(Axis.YP.rotation(outline.angleY()));
            ms.mulPose(Axis.XP.rotation(outline.angleX()));
            ms.translate(-0.5, -0.125, -0.5);
            renderShapeLocal(ms, quads, CURVE_TRACK_SHAPE);
            ms.popPose();
        }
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

    private static void renderShapeLocal(PoseStack ms, VertexConsumer quads, VoxelShape shape) {
        Matrix4f transform = ms.last().pose();
        shape.forAllEdges((x1, y1, z1, x2, y2, z2) -> {
            Vector3f a = transform.transformPosition((float) x1, (float) y1, (float) z1, new Vector3f());
            Vector3f b = transform.transformPosition((float) x2, (float) y2, (float) z2, new Vector3f());
            drawThickLine(quads, a, b);
        });
    }

    /**
     * Draws a camera-facing ribbon of world-space width 1/16 block. Vertices
     * are already camera-relative because the caller translated the PoseStack
     * by -camera, so the view vector from the midpoint is simply -midpoint.
     */
    private static void drawThickLine(VertexConsumer quads, Vector3f a, Vector3f b) {
        Vector3f direction = new Vector3f(b).sub(a);
        float length = direction.length();
        if (length < 1.0E-5F) {
            return;
        }
        direction.mul(1.0F / length);
        Vector3f midpoint = new Vector3f(a).add(b).mul(0.5F);
        Vector3f toCamera = new Vector3f(-midpoint.x, -midpoint.y, -midpoint.z);
        if (toCamera.lengthSquared() < 1.0E-8F) {
            toCamera.set(0.0F, 1.0F, 0.0F);
        }
        Vector3f side = direction.cross(toCamera, new Vector3f());
        if (side.lengthSquared() < 1.0E-8F) {
            side = new Vector3f(0.0F, 1.0F, 0.0F).cross(direction, new Vector3f());
        }
        if (side.lengthSquared() < 1.0E-8F) {
            return;
        }
        side.normalize().mul(HALF_THICKNESS);
        Vector3f a1 = new Vector3f(a).add(side);
        Vector3f a2 = new Vector3f(a).sub(side);
        Vector3f b1 = new Vector3f(b).add(side);
        Vector3f b2 = new Vector3f(b).sub(side);
        emit(quads, a1);
        emit(quads, b1);
        emit(quads, b2);
        emit(quads, a2);
    }

    private static void emit(VertexConsumer quads, Vector3f point) {
        quads.addVertex(IDENTITY_POSE, point.x, point.y, point.z)
                .setColor(1.0F, 0.08F, 0.08F, 1.0F);
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (Minecraft.getInstance().level == null) {
            WrenchSelectionState.clear();
        }
    }
}
