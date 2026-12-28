package dev.createoddities.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.createoddities.CreateOddities;
import dev.createoddities.network.WrenchSelectionState;
import com.simibubi.create.content.equipment.wrench.WrenchItem;
import dev.createoddities.network.CurveOutlineBox;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Red wireframe preview for the server-selected wrench removal path.
 */
@EventBusSubscriber(modid = CreateOddities.MODID, value = Dist.CLIENT)
public final class WrenchSelectionOutlineRenderer {
    private static final float HALF_THICKNESS = 0.5F / 16.0F;
    private static final float CURVE_TIE_RAISE = 3.0F / 16.0F;
    private static final float FRAME_DOWN_EXTRA = 2.5F / 16.0F;
    private static final PoseStack IDENTITY_STACK = new PoseStack();
    private static final PoseStack.Pose IDENTITY_POSE = IDENTITY_STACK.last();

    private WrenchSelectionOutlineRenderer() {
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_WEATHER) {
            return;
        }
        if (!dev.createoddities.config.OdditiesServerConfig.isWrenchBatchRemovalEnabled()) {
            WrenchSelectionState.clear();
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
            boolean selected = pos.equals(snapshot.first()) || pos.equals(snapshot.second());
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
                            true, innerX, innerZ, centerX, centerZ, selected);
                } else {
                    renderCreateTrackShape(ms, lines, state.getValue(TrackBlock.SHAPE), transverseMode,
                            innerX, innerZ, centerX, centerZ, selected);
                }
                ms.popPose();
                continue;
            }
            LevelRenderer.renderLineBox(ms, lines, new AABB(pos).inflate(0.06),
                    selected ? 0.55F : 1.0F, selected ? 0.02F : 0.12F,
                    selected ? 0.02F : 0.12F, 1.0F);
        }
        renderCurveBoxes(lines, snapshot.curveOutlines(), camera);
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

    private static void renderCurveBoxes(VertexConsumer quads, List<CurveOutlineBox> boxes, Vec3 camera) {
        // Each curve sample consists of three oriented boxes: tie, left rail
        // and right rail. In two-selection mode only the four longitudinal
        // beams of each box and matching part-to-part connectors are drawn.
        Map<Long, Vector3f[]> previousForward = new HashMap<>();
        for (CurveOutlineBox box : boxes) {
            int group = box.curveGroup();
            int part = box.part();
            long key = ((long) group << 16) | (part & 0xFFFF);
            Vector3f center = new Vector3f(
                    box.centerX() - (float) camera.x,
                    box.centerY() - (float) camera.y + CURVE_TIE_RAISE,
                    box.centerZ() - (float) camera.z);
            Vector3f ax = new Vector3f(box.axisXx(), box.axisXy(), box.axisXz());
            Vector3f ay = new Vector3f(box.axisYx(), box.axisYy(), box.axisYz());
            Vector3f az = new Vector3f(box.axisZx(), box.axisZy(), box.axisZz());
            Vector3f[] back = new Vector3f[4];
            Vector3f[] forward = new Vector3f[4];
            for (int i = 0; i < 4; i++) {
                float sx = (i & 1) == 0 ? -1.0F : 1.0F;
                float sy = (i & 2) == 0 ? -1.0F : 1.0F;
                Vector3f base = new Vector3f(center)
                        .add(sx * ax.x, sx * ax.y, sx * ax.z)
                        .add(sy * ay.x, sy * ay.y, sy * ay.z);
                if (sy < 0.0F) {
                    base.y -= FRAME_DOWN_EXTRA;
                }
                back[i] = new Vector3f(base).sub(az);
                forward[i] = new Vector3f(base).add(az);
                drawThickLine(quads, back[i], forward[i], false);
            }
            Vector3f[] prior = previousForward.get(key);
            if (prior != null) {
                for (int i = 0; i < 4; i++) {
                    drawThickLine(quads, prior[i], back[i], false);
                }
            }
            if (box.capBack()) {
                for (int i = 0; i < 4; i++) {
                    if ((i & 1) == 0) {
                        drawThickLine(quads, back[i], back[i | 1], false);
                    }
                    if ((i & 2) == 0) {
                        drawThickLine(quads, back[i], back[i | 2], false);
                    }
                }
            }
            if (box.capForward()) {
                for (int i = 0; i < 4; i++) {
                    if ((i & 1) == 0) {
                        drawThickLine(quads, forward[i], forward[i | 1], false);
                    }
                    if ((i & 2) == 0) {
                        drawThickLine(quads, forward[i], forward[i | 2], false);
                    }
                }
            }
            previousForward.put(key, forward);
        }
    }

    private static final VoxelShape LONG_CROSS = Shapes.or(
            TrackVoxelShapes.longOrthogonalZ(), TrackVoxelShapes.longOrthogonalX());
    private static final VoxelShape LONG_ORTHO = TrackVoxelShapes.longOrthogonalZ();
    private static final VoxelShape LONG_ORTHO_OFFSET = TrackVoxelShapes.longOrthogonalZOffset();

    private static void renderCreateTrackShape(PoseStack ms, VertexConsumer lines, TrackShape shape,
                                                int transverseMode, float innerX, float innerZ,
                                                double centerX, double centerZ, boolean selected) {
        float angle45 = Mth.PI / 4;
        TransformStack<?> msr = TransformStack.of(ms);
        if (shape == TrackShape.XO || shape == TrackShape.CR_NDX || shape == TrackShape.CR_PDX) {
            renderShapeLocal(ms, lines, AllShapes.TRACK_ORTHO.get(Direction.EAST), transverseMode,
                    true, innerX, innerZ, centerX, centerZ, selected);
        } else if (shape == TrackShape.ZO || shape == TrackShape.CR_NDZ || shape == TrackShape.CR_PDZ) {
            renderShapeLocal(ms, lines, AllShapes.TRACK_ORTHO.get(Direction.SOUTH), transverseMode,
                    false, innerX, innerZ, centerX, centerZ, selected);
        }
        if (shape == TrackShape.PD || shape == TrackShape.CR_PDX || shape == TrackShape.CR_PDZ) {
            msr.rotateCentered(angle45, Direction.UP);
            renderShapeLocal(ms, lines, LONG_ORTHO, transverseMode, false, innerX, innerZ, centerX, centerZ, selected);
        } else if (shape == TrackShape.ND || shape == TrackShape.CR_NDX || shape == TrackShape.CR_NDZ) {
            msr.rotateCentered((float) (-Math.PI / 4), Direction.UP);
            renderShapeLocal(ms, lines, LONG_ORTHO, transverseMode, false, innerX, innerZ, centerX, centerZ, selected);
        }
        if (shape == TrackShape.CR_O) {
            renderShapeLocal(ms, lines, AllShapes.TRACK_CROSS, 0, false, 0.0F, 0.0F, 0.0, 0.0, selected);
        } else if (shape == TrackShape.CR_D) {
            msr.rotateCentered(angle45, Direction.UP);
            renderShapeLocal(ms, lines, LONG_CROSS, 0, false, 0.0F, 0.0F, 0.0, 0.0, selected);
        }
        if (shape == TrackShape.AE || shape == TrackShape.AN || shape == TrackShape.AW || shape == TrackShape.AS) {
            msr.translate(0, 1, 0);
            msr.rotateCentered(Mth.PI - AngleHelper.rad(shape.getModelRotation()), Direction.UP);
            msr.rotateX(angle45);
            msr.translate(0, -3 / 16f, 1 / 16f);
            renderShapeLocal(ms, lines, LONG_ORTHO, transverseMode, false, innerX, innerZ, centerX, centerZ, selected);
        }
    }

    private static void renderShapeLocal(PoseStack ms, VertexConsumer quads, VoxelShape shape,
                                         int transverseMode, boolean longitudinalIsX,
                                         float innerX, float innerZ, double centerX, double centerZ,
                                         boolean selected) {
        Matrix4f transform = ms.last().pose();
        double shapeMinY = shape.bounds().minY;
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
            if (Math.abs(y1 - shapeMinY) < 1.0E-4) {
                a.y -= FRAME_DOWN_EXTRA;
            }
            if (Math.abs(y2 - shapeMinY) < 1.0E-4) {
                b.y -= FRAME_DOWN_EXTRA;
            }
            if (nonLongitudinal && transverseMode == 2) {
                float midX = (a.x + b.x) * 0.5F - (float) centerX;
                float midZ = (a.z + b.z) * 0.5F - (float) centerZ;
                if (midX * innerX + midZ * innerZ > 0.0F) {
                    return;
                }
            }
            drawThickLine(quads, a, b, selected);
        });
    }

    /**
     * Draws one outline edge as a real 3D square prism of 1/16 x 1/16 block
     * cross-section (the requested one in-world pixel). The prism is built in
     * camera-relative world space, independent of view direction, so it looks
     * the same at all angles and remains visible from both sides.
     */
    private static void drawThickLine(VertexConsumer quads, Vector3f a, Vector3f b, boolean selected) {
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
        emitQuad(quads, aPP, bPP, bPN, aPN, selected);
        emitQuad(quads, aPN, bPN, bNN, aNN, selected);
        emitQuad(quads, aNN, bNN, bNP, aNP, selected);
        emitQuad(quads, aNP, bNP, bPP, aPP, selected);
    }

    private static void emitQuad(VertexConsumer quads, Vector3f p1, Vector3f p2,
                                 Vector3f p3, Vector3f p4, boolean selected) {
        emit(quads, p1, selected);
        emit(quads, p2, selected);
        emit(quads, p3, selected);
        emit(quads, p4, selected);
    }

    private static void emit(VertexConsumer quads, Vector3f point, boolean selected) {
        quads.addVertex(IDENTITY_POSE, point.x, point.y, point.z)
                .setColor(selected ? 0.55F : 1.0F, selected ? 0.02F : 0.08F,
                        selected ? 0.02F : 0.08F, 1.0F);
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (Minecraft.getInstance().level == null
                || !dev.createoddities.config.OdditiesServerConfig.isWrenchBatchRemovalEnabled()) {
            WrenchSelectionState.clear();
        }
    }
}
