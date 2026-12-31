package dev.createoddities.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.simibubi.create.CreateClient;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNode;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;
import com.simibubi.create.content.trains.track.BezierConnection;
import com.simibubi.create.content.trains.track.TrackMaterial;
import dev.createoddities.config.OdditiesConfig;
import dev.createoddities.content.track.LongTrainTrackBlock;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import org.joml.Matrix4f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Far-distance track line LOD.
 *
 * <p>Beyond the preset's {@code trackLineDistance} the real Create track
 * models are replaced by coloured lines built from this client's own Create
 * track graph. The lines are grouped into 4x4-chunk regions and kept as
 * static VBOs, then drawn inside the DH pass with DH's reverse-Z depth so
 * terrain and buildings still occlude them. Nearer tracks keep using the
 * existing full-model renderers.</p>
 */
public final class FarTrackLineRenderer {
    private static final Logger LOGGER = LoggerFactory.getLogger("Create Oddities");
    private static final int CURVE_SAMPLES = 48;
    private static final double STRAIGHT_PIECE_LENGTH = 16.0;
    private static final float[] STEEL_COLOR = {0.62F, 0.70F, 0.78F};
    private static final float[] BRASS_COLOR = {0.78F, 0.66F, 0.38F};
    private static final Map<ChunkPos, LineBatch> BATCHES = new LinkedHashMap<>();
    private static final List<LineBatch> VISIBLE_SCRATCH = new ArrayList<>();
    private static final Matrix4f MODEL_VIEW_SCRATCH = new Matrix4f();
    private static int cachedVersion = Integer.MIN_VALUE;
    private static ResourceKey<Level> cachedDimension;
    private static volatile boolean geometryDirty;
    private static volatile boolean lineLodHealthy = true;
    private static boolean loggedFailure;

    private record LineSegment(Vec3 from, Vec3 to, float red, float green, float blue) {
    }

    private record LineBatch(ChunkPos region, BlockPos origin, AABB bounds, VertexBuffer buffer, int segments) {
    }

    private FarTrackLineRenderer() {
    }

    /** Marks cached line geometry stale (model reload, dimension/version change or re-enable). */
    public static void invalidateGeometry() {
        geometryDirty = true;
        lineLodHealthy = true;
    }

    /**
     * Upper distance limit for drawing the real track models. When line LOD
     * failed, the full models keep covering the whole range so tracks never
     * disappear.
     */
    public static double fullModelDistanceLimit(double maxDistance) {
        if (!lineLodHealthy) {
            return maxDistance;
        }
        double lineDistance = OdditiesConfig.farRenderingPreset().trackLineDistance();
        if (!(lineDistance > 0.0)) {
            return maxDistance;
        }
        return Math.min(maxDistance, lineDistance);
    }

    public static void renderDeferred(Matrix4f baseModelView, Matrix4f projection, Vec3 cameraPos,
                                      Matrix4f clipFromWorld, double maxDistance) {
        if (!DistantHorizonsTrackLod.isFarRenderingEnabled() || !lineLodHealthy || !(maxDistance > 0.0)) {
            return;
        }
        double lineDistance = OdditiesConfig.farRenderingPreset().trackLineDistance();
        if (!(lineDistance > 0.0) || maxDistance <= lineDistance) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.player == null || !ModList.get().isLoaded("distanthorizons")) {
            return;
        }
        try {
            refresh(level);
            if (BATCHES.isEmpty()) {
                return;
            }
            double nearSqr = lineDistance * lineDistance;
            double farSqr = maxDistance * maxDistance;
            List<LineBatch> visible = VISIBLE_SCRATCH;
            visible.clear();
            for (LineBatch batch : BATCHES.values()) {
                double distanceSqr = batch.bounds.distanceToSqr(cameraPos);
                if (distanceSqr <= nearSqr || distanceSqr > farSqr) {
                    continue;
                }
                if (clipFromWorld != null && !FarTrackCuller.isVisible(clipFromWorld, batch.bounds)) {
                    continue;
                }
                visible.add(batch);
            }
            if (visible.isEmpty()) {
                return;
            }
            RenderType type = RenderType.lines();
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            type.setupRenderState();
            DistantHorizonsTrackHook.applyDepthStateForDh();
            ShaderInstance shader = RenderSystem.getShader();
            if (shader == null) {
                type.clearRenderState();
                return;
            }
            Matrix4f modelView = MODEL_VIEW_SCRATCH.set(baseModelView);
            shader.clear();
            try {
                shader.setDefaultUniforms(type.mode, modelView, projection, mc.getWindow());
                shader.apply();
                for (LineBatch batch : visible) {
                    modelView.set(baseModelView);
                    modelView.translate(batch.origin.getX() - (float) cameraPos.x,
                            batch.origin.getY() - (float) cameraPos.y,
                            batch.origin.getZ() - (float) cameraPos.z);
                    shader.MODEL_VIEW_MATRIX.set(modelView);
                    shader.MODEL_VIEW_MATRIX.upload();
                    batch.buffer.bind();
                    batch.buffer.draw();
                }
            } finally {
                VertexBuffer.unbind();
                shader.clear();
            }
            type.clearRenderState();
        } catch (Throwable throwable) {
            lineLodHealthy = false;
            closeBatches();
            cachedVersion = Integer.MIN_VALUE;
            if (!loggedFailure) {
                loggedFailure = true;
                LOGGER.warn("Far track line LOD failed; real track models cover the full distance again: {}",
                        throwable.toString());
            }
        }
    }

    private static void refresh(ClientLevel level) {
        int version = CreateClient.RAILWAYS.version;
        boolean dimensionChanged = level.dimension() != cachedDimension;
        if (!geometryDirty && version == cachedVersion && !dimensionChanged) {
            return;
        }
        geometryDirty = false;
        closeBatches();
        cachedVersion = version;
        cachedDimension = level.dimension();
        rebuild(level);
    }

    private static void rebuild(ClientLevel level) {
        Map<ChunkPos, List<LineSegment>> segmentsByRegion = new LinkedHashMap<>();
        for (TrackGraph graph : CreateClient.RAILWAYS.trackNetworks.values()) {
            graph.invalidateBounds();
            for (BezierConnection curve : graph.getBounds(level).beziers) {
                collectCurveSegments(curve, segmentsByRegion);
            }
            for (TrackNodeLocation location : graph.getNodes()) {
                if (!level.dimension().equals(location.dimension)) {
                    continue;
                }
                TrackNode node = graph.locateNode(location);
                if (node == null) {
                    continue;
                }
                int hashCode = node.hashCode();
                for (Map.Entry<TrackNode, TrackEdge> entry : graph.getConnectionsFrom(node).entrySet()) {
                    TrackNode other = entry.getKey();
                    if (other.hashCode() > hashCode) {
                        continue;
                    }
                    TrackEdge edge = entry.getValue();
                    if (edge.getTurn() != null || edge.isInterDimensional()) {
                        continue;
                    }
                    if (!level.dimension().equals(other.getLocation().dimension)) {
                        continue;
                    }
                    Vec3 start = node.getLocation().getLocation();
                    Vec3 end = other.getLocation().getLocation();
                    if (start.distanceToSqr(end) <= 1.0E-4) {
                        continue;
                    }
                    collectStraightSegments(start, end, edge.getTrackMaterial(), segmentsByRegion);
                }
            }
        }
        for (Map.Entry<ChunkPos, List<LineSegment>> region : segmentsByRegion.entrySet()) {
            buildBatch(region.getKey(), region.getValue());
        }
    }

    private static void collectCurveSegments(BezierConnection curve, Map<ChunkPos, List<LineSegment>> out) {
        if (curve == null) {
            return;
        }
        float[] color = colorFor(curve.getMaterial());
        BezierConnection.SegmentAngles segments = curve.getBakedSegments();
        BlockPos[] points = segments == null ? null : segments.lightPosition;
        if (points == null || points.length < 2) {
            return;
        }
        BlockPos origin = curve.bePositions.getFirst();
        int last = points.length - 1;
        int span = last - 1;
        if (span <= 0) {
            return;
        }
        int sampleCount = Math.min(CURVE_SAMPLES, span);
        Vec3 previous = null;
        for (int k = 0; k <= sampleCount; k++) {
            int index = 1 + (int) Math.round((double) k * span / sampleCount);
            if (index > last) {
                index = last;
            }
            BlockPos point = points[index].offset(origin);
            Vec3 current = new Vec3(point.getX() + 0.5, point.getY() + 0.1, point.getZ() + 0.5);
            if (previous != null) {
                addSegment(previous, current, color, out);
            }
            previous = current;
        }
    }

    private static void collectStraightSegments(Vec3 start, Vec3 end, TrackMaterial material,
                                                Map<ChunkPos, List<LineSegment>> out) {
        float[] color = colorFor(material);
        double length = start.distanceTo(end);
        int pieces = Math.max(1, (int) Math.ceil(length / STRAIGHT_PIECE_LENGTH));
        Vec3 delta = end.subtract(start);
        Vec3 previous = start;
        for (int i = 1; i <= pieces; i++) {
            Vec3 point = i == pieces ? end : start.add(delta.scale((double) i / pieces));
            addSegment(previous, point, color, out);
            previous = point;
        }
    }

    private static void addSegment(Vec3 from, Vec3 to, float[] color, Map<ChunkPos, List<LineSegment>> out) {
        Vec3 mid = from.add(to).scale(0.5);
        ChunkPos region = TrackFarBatchBuilder.regionOf(new ChunkPos(BlockPos.containing(mid)));
        out.computeIfAbsent(region, key -> new ArrayList<>())
                .add(new LineSegment(from, to, color[0], color[1], color[2]));
    }

    private static float[] colorFor(TrackMaterial material) {
        return material != null && material.getBlock() instanceof LongTrainTrackBlock ? BRASS_COLOR : STEEL_COLOR;
    }

    private static void buildBatch(ChunkPos region, List<LineSegment> segments) {
        BlockPos origin = TrackFarBatchBuilder.regionOrigin(region);
        RenderType type = RenderType.lines();
        BufferBuilder builder = Tesselator.getInstance().begin(type.mode, type.format);
        double minX = Double.MAX_VALUE;
        double minY = Double.MAX_VALUE;
        double minZ = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double maxY = -Double.MAX_VALUE;
        double maxZ = -Double.MAX_VALUE;
        for (LineSegment segment : segments) {
            addLineVertex(builder, origin, segment.from, segment.red, segment.green, segment.blue);
            addLineVertex(builder, origin, segment.to, segment.red, segment.green, segment.blue);
            minX = Math.min(minX, Math.min(segment.from.x, segment.to.x));
            minY = Math.min(minY, Math.min(segment.from.y, segment.to.y));
            minZ = Math.min(minZ, Math.min(segment.from.z, segment.to.z));
            maxX = Math.max(maxX, Math.max(segment.from.x, segment.to.x));
            maxY = Math.max(maxY, Math.max(segment.from.y, segment.to.y));
            maxZ = Math.max(maxZ, Math.max(segment.from.z, segment.to.z));
        }
        MeshData mesh = builder.build();
        if (mesh == null) {
            return;
        }
        VertexBuffer buffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
        try {
            buffer.bind();
            buffer.upload(mesh);
        } catch (Throwable throwable) {
            buffer.close();
            throw throwable;
        } finally {
            VertexBuffer.unbind();
        }
        AABB bounds = new AABB(minX, minY, minZ, maxX, maxY, maxZ).inflate(1.0, 1.0, 1.0);
        BATCHES.put(region, new LineBatch(region, origin, bounds, buffer, segments.size()));
    }

    private static void addLineVertex(BufferBuilder builder, BlockPos origin, Vec3 position,
                                      float red, float green, float blue) {
        builder.addVertex((float) (position.x - origin.getX()),
                        (float) (position.y - origin.getY()),
                        (float) (position.z - origin.getZ()))
                .setColor(red, green, blue, 1.0F)
                .setNormal(0.0F, 1.0F, 0.0F);
    }

    private static void closeBatches() {
        for (LineBatch batch : BATCHES.values()) {
            try {
                batch.buffer.close();
            } catch (Throwable ignored) {
            }
        }
        BATCHES.clear();
    }
}
