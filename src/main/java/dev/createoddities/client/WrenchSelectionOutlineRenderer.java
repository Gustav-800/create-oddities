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

import java.util.ArrayList;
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
    private static final List<float[]> CURVE_LONGITUDINAL_EDGES = collectCurveLongitudinalEdges();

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
        // Actual world-space geometry: every outline edge is a square prism
        // with a 1/16 x 1/16 block cross-section; beams meet in shared corner cubes.
        VertexConsumer lines = buffer.getBuffer(RenderType.debugQuads());

        ms.pushPose();
        ms.translate(-camera.x, -camera.y, -camera.z);
        List<BlockPos> blocks = snapshot.blocks();
        List<Integer> states = snapshot.blockStates();
        for (int i = 0; i < blocks.size(); i++) {
            BlockPos pos = blocks.get(i);
            BlockState state = i < states.size() ? Block.stateById(states.get(i)) : null;
            List<Integer> modes = snapshot.blockOutlineModes();
            List<Float> innerXs = snapshot.blockInnerX();
            List<Float> innerZs = snapshot.blockInnerZ();
            int transverseMode = i < modes.size() ? modes.get(i) : 0;
            float innerX = i < innerXs.size() ? innerXs.get(i) : 0.0F;
            float innerZ = i < innerZs.size() ? innerZs.get(i) : 0.0F;
            double centerX = pos.getX() + 0.5 - camera.x;
            double centerZ = pos.getZ() + 0.5 - camera.z;
            if (state != null && !state.isAir() && state.getBlock() instanceof TrackBlock trackBlock) {
                ms.pushPose();
                ms.translate(pos.getX(), pos.getY() + 1.0 / 16.0, pos.getZ());
                if (trackBlock instanceof LongTrainTrackBlock) {
                    ms.translate(0.5, 0.0, 0.5);
                    ms.mulPose(Axis.YP.rotation(LongTrainTrackBlock.getOutlineRotation(state)));
                    ms.translate(-0.5, 0.0, -0.5);
                    renderShapeLocal(ms, lines, LongTrainTrackBlock.getOutlineShape(), transverseMode,
                            false, innerX, innerZ, centerX, centerZ);
                } else {
                    renderCreateTrackShape(ms, lines, state.getValue(TrackBlock.SHAPE), transverseMode,
                            innerX, innerZ, centerX, centerZ);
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
        RenderSystem.disableCull();
        buffer.endBatch(RenderType.debugQuads());
        RenderSystem.enableCull();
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

    private static List<float[]> collectCurveLongitudinalEdges() {
        List<float[]> edges = new ArrayList<>();
        CURVE_TRACK_SHAPE.forAllEdges((x1, y1, z1, x2, y2, z2) -> {
            double dx = Math.abs(x2 - x1);
            double dy = Math.abs(y2 - y1);
            double dz = Math.abs(z2 - z1);
            if (dz > 1.0E-6 && dz >= dx && dz >= dy) {
                if (z1 <= z2) {
                    edges.add(new float[]{(float) x1, (float) y1, (float) z1,
                            (float) x2, (float) y2, (float) z2});
                } else {
                    edges.add(new float[]{(float) x2, (float) y2, (float) z2,
                            (float) x1, (float) y1, (float) z1});
                }
            }
        });
        return edges;
    }

    private static void renderCurveOutlines(PoseStack ms, VertexConsumer quads,
                                            List<CurveOutlinePose> outlines) {
        // Matches Create's TrackBlockOutline.drawCurveSelection transform:
        // the black selection shape is TRACK_ORTHO rotated by the curve point's
        // model angles. Draw the same shape as a red, world-thick outline at
        // each sampled point along the curve.
        List<Vector3f> previousForward = null;
        int previousGroup = Integer.MIN_VALUE;
        for (CurveOutlinePose outline : outlines) {
            ms.pushPose();
            ms.translate(outline.x(), outline.y() + 0.125 + 1.0 / 16.0, outline.z());
            ms.mulPose(Axis.YP.rotation(outline.angleY()));
            ms.mulPose(Axis.XP.rotation(outline.angleX()));
            ms.translate(-0.5, -0.125, -0.5);
            renderShapeLocal(ms, quads, CURVE_TRACK_SHAPE, outline.keepTransverse() ? 0 : 1,
                    false, 0.0F, 0.0F, 0.0, 0.0);
            // Bridge the matching longitudinal edges of consecutive frames in
            // the same curve. Sharp bends otherwise show small breaks between
            // adjacent oriented boxes.
            Matrix4f poseMatrix = new Matrix4f(ms.last().pose());
            List<Vector3f> currentForward = new ArrayList<>(CURVE_LONGITUDINAL_EDGES.size());
            for (int i = 0; i < CURVE_LONGITUDINAL_EDGES.size(); i++) {
                float[] edge = CURVE_LONGITUDINAL_EDGES.get(i);
                Vector3f back = poseMatrix.transformPosition(edge[0], edge[1], edge[2], new Vector3f());
                Vector3f forward = poseMatrix.transformPosition(edge[3], edge[4], edge[5], new Vector3f());
                if (previousForward != null && outline.curveGroup() == previousGroup
                        && i < previousForward.size()) {
                    drawThickLine(quads, previousForward.get(i), back);
                }
                currentForward.add(forward);
            }
            previousForward = currentForward;
            previousGroup = outline.curveGroup();
            ms.popPose();
        }
    }

    private static final VoxelShape LONG_CROSS = Shapes.or(
            TrackVoxelShapes.longOrthogonalZ(), TrackVoxelShapes.longOrthogonalX());
    private static final VoxelShape LONG_ORTHO = TrackVoxelShapes.longOrthogonalZ();
    private static final VoxelShape LONG_ORTHO_OFFSET = TrackVoxelShapes.longOrthogonalZOffset();

    private static void renderCreateTrackShape(PoseStack ms, VertexConsumer lines, TrackShape shape,
                                                int transverseMode, float innerX, float innerZ,
                                                double centerX, double centerZ) {
        float angle45 = Mth.PI / 4;
        TransformStack<?> msr = TransformStack.of(ms);
        if (shape == TrackShape.XO || shape == TrackShape.CR_NDX || shape == TrackShape.CR_PDX) {
            renderShapeLocal(ms, lines, AllShapes.TRACK_ORTHO.get(Direction.EAST), transverseMode,
                    true, innerX, innerZ, centerX, centerZ);
        } else if (shape == TrackShape.ZO || shape == TrackShape.CR_NDZ || shape == TrackShape.CR_PDZ) {
            renderShapeLocal(ms, lines, AllShapes.TRACK_ORTHO.get(Direction.SOUTH), transverseMode,
                    false, innerX, innerZ, centerX, centerZ);
        }
        if (shape == TrackShape.PD || shape == TrackShape.CR_PDX || shape == TrackShape.CR_PDZ) {
            msr.rotateCentered(angle45, Direction.UP);
            renderShapeLocal(ms, lines, LONG_ORTHO, transverseMode, false, innerX, innerZ, centerX, centerZ);
        } else if (shape == TrackShape.ND || shape == TrackShape.CR_NDX || shape == TrackShape.CR_NDZ) {
            msr.rotateCentered((float) (-Math.PI / 4), Direction.UP);
            renderShapeLocal(ms, lines, LONG_ORTHO, transverseMode, false, innerX, innerZ, centerX, centerZ);
        }
        if (shape == TrackShape.CR_O) {
            renderShapeLocal(ms, lines, AllShapes.TRACK_CROSS, 0, false, 0.0F, 0.0F, 0.0, 0.0);
        } else if (shape == TrackShape.CR_D) {
            msr.rotateCentered(angle45, Direction.UP);
            renderShapeLocal(ms, lines, LONG_CROSS, 0, false, 0.0F, 0.0F, 0.0, 0.0);
        }
        if (shape == TrackShape.AE || shape == TrackShape.AN || shape == TrackShape.AW || shape == TrackShape.AS) {
            msr.translate(0, 1, 0);
            msr.rotateCentered(Mth.PI - AngleHelper.rad(shape.getModelRotation()), Direction.UP);
            msr.rotateX(angle45);
            msr.translate(0, -3 / 16f, 1 / 16f);
            renderShapeLocal(ms, lines, LONG_ORTHO, transverseMode, false, innerX, innerZ, centerX, centerZ);
        }
    }

    private static void renderShapeLocal(PoseStack ms, VertexConsumer quads, VoxelShape shape,
                                         int transverseMode, boolean longitudinalIsX,
                                         float innerX, float innerZ, double centerX, double centerZ) {
        Matrix4f transform = ms.last().pose();
        shape.forAllEdges((x1, y1, z1, x2, y2, z2) -> {
            double dx = Math.abs(x2 - x1);
            double dy = Math.abs(y2 - y1);
            double dz = Math.abs(z2 - z1);
            double along = longitudinalIsX ? dx : dz;
            double cross = longitudinalIsX ? dz : dx;
            boolean longitudinal = along > 1.0E-6 && along >= cross && along >= dy;
            boolean nonLongitudinal = !longitudinal;
            // Mode 1: interior runs drop every crossbar and vertical segment,
            // keeping only beams along the track. Mode 2: selected endpoint
            // blocks additionally drop the inner-facing crossbar/vertical
            // segments on the side toward the path interior.
            if (nonLongitudinal && transverseMode == 1) {
                return;
            }
            Vector3f a = transform.transformPosition((float) x1, (float) y1, (float) z1, new Vector3f());
            Vector3f b = transform.transformPosition((float) x2, (float) y2, (float) z2, new Vector3f());
            if (nonLongitudinal && transverseMode == 2) {
                float midX = (a.x + b.x) * 0.5F - (float) centerX;
                float midZ = (a.z + b.z) * 0.5F - (float) centerZ;
                if (midX * innerX + midZ * innerZ > 0.0F) {
                    return;
                }
            }
            drawThickLine(quads, a, b);
        });
    }

    /**
     * Draws one outline edge as a real 3D square prism of 1/16 x 1/16 block
     * cross-section (the requested one in-world pixel). The prism is built in
     * camera-relative world space, independent of view direction, so it looks
     * the same at all angles and remains visible from both sides.
     */
    private static void drawThickLine(VertexConsumer quads, Vector3f a, Vector3f b) {
        Vector3f direction = new Vector3f(b).sub(a);
        float length = direction.length();
        if (length < 1.0E-5F) {
            return;
        }
        direction.mul(1.0F / length);
        Vector3f up = Math.abs(direction.y) > 0.99F
                ? new Vector3f(1.0F, 0.0F, 0.0F) : new Vector3f(0.0F, 1.0F, 0.0F);
        Vector3f u = direction.cross(up, new Vector3f()).normalize().mul(HALF_THICKNESS);
        Vector3f v = direction.cross(u, new Vector3f()).normalize().mul(HALF_THICKNESS);
        // Extend each edge by half its thickness at both ends so the three
        // perpendicular beams at every cuboid corner occupy the same corner
        // cube. No end caps are emitted: the joints overlap completely and
        // the frame reads as one clean cuboid with only its 8 corner nodes.
        Vector3f start = new Vector3f(a).sub(new Vector3f(direction).mul(HALF_THICKNESS));
        Vector3f end = new Vector3f(b).add(new Vector3f(direction).mul(HALF_THICKNESS));
        Vector3f aPP = new Vector3f(start).add(u).add(v);
        Vector3f aPN = new Vector3f(start).add(u).sub(v);
        Vector3f aNN = new Vector3f(start).sub(u).sub(v);
        Vector3f aNP = new Vector3f(start).sub(u).add(v);
        Vector3f bPP = new Vector3f(end).add(u).add(v);
        Vector3f bPN = new Vector3f(end).add(u).sub(v);
        Vector3f bNN = new Vector3f(end).sub(u).sub(v);
        Vector3f bNP = new Vector3f(end).sub(u).add(v);
        emitQuad(quads, aPP, bPP, bPN, aPN);
        emitQuad(quads, aPN, bPN, bNN, aNN);
        emitQuad(quads, aNN, bNN, bNP, aNP);
        emitQuad(quads, aNP, bNP, bPP, aPP);
    }

    private static void emitQuad(VertexConsumer quads, Vector3f p1, Vector3f p2,
                                 Vector3f p3, Vector3f p4) {
        emit(quads, p1);
        emit(quads, p2);
        emit(quads, p3);
        emit(quads, p4);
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
