package dev.createoddities.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.simibubi.create.CreateClient;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNode;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;
import com.simibubi.create.content.trains.track.TrackMaterial;
import com.simibubi.create.content.trains.track.TrackRenderer;
import dev.createoddities.config.OdditiesConfig;
import net.createmod.catnip.render.CachedBuffers;
import net.createmod.catnip.render.DefaultSuperRenderTypeBuffer;
import net.createmod.catnip.render.SuperRenderTypeBuffer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.fml.ModList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Custom far-track renderer for straight Create tracks.
 *
 * <p>Loaded chunks keep their normal block models. Unloaded straight track
 * edges are rendered from the synced client track graph using Create's own
 * tie/segment partial models, so they keep the original textures and can be
 * oriented along the track without DH's axis-aligned boxes.</p>
 */
public final class TrackGraphStraightRenderer {
    private static final Logger LOGGER = LoggerFactory.getLogger("Create Oddities");
    private static final double SEGMENT_LENGTH = 0.5;
    private static final double RAIL_OFFSET = 0.965;
    private static long createoddities$lastLogMs;

    private static int createoddities$cachedVersion = Integer.MIN_VALUE;
    private static ResourceKey<Level> createoddities$cachedDimension;
    private static List<StraightEdge> createoddities$cachedEdges = List.of();

    private TrackGraphStraightRenderer() {
    }

    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) {
            return;
        }
        if (!ModList.get().isLoaded("distanthorizons")
                || !OdditiesConfig.isDistantHorizonsTrackLodEnabled()) {
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.player == null) {
            return;
        }

        createoddities$refreshCache(level);
        if (createoddities$cachedEdges.isEmpty()) {
            return;
        }

        Camera camera = event.getCamera();
        Vec3 cameraPos = camera.getPosition();
        int renderDistance = mc.options.getEffectiveRenderDistance();
        double maxDistance = Math.max(64.0, renderDistance * 16.0 + 64.0);
        double maxDistanceSqr = maxDistance * maxDistance;

        PoseStack ms = event.getPoseStack();
        SuperRenderTypeBuffer buffer = DefaultSuperRenderTypeBuffer.getInstance();
        VertexConsumer vb = buffer.getBuffer(RenderType.cutoutMipped());
        boolean rendered = false;
        int unloadedEdges = 0;
        int inRangeEdges = 0;

        for (StraightEdge edge : createoddities$cachedEdges) {
            if (createoddities$chunkLoaded(level, edge.start) || createoddities$chunkLoaded(level, edge.end)) {
                continue;
            }
            unloadedEdges++;

            Vec3 midpoint = edge.start.add(edge.end)
                    .scale(0.5);
            if (midpoint.distanceToSqr(cameraPos) > maxDistanceSqr) {
                continue;
            }
            inRangeEdges++;

            ms.pushPose();
            ms.translate(edge.start.x - cameraPos.x, edge.start.y - cameraPos.y,
                    edge.start.z - cameraPos.z);
            createoddities$renderEdgeLocal(level, edge, ms, vb);
            ms.popPose();
            rendered = true;
        }

        long now = System.currentTimeMillis();
        if (now - createoddities$lastLogMs >= 5000L) {
            createoddities$lastLogMs = now;
            LOGGER.info("Straight far-track: cachedEdges={} unloadedEdges={} inRangeEdges={} rendered={}",
                    createoddities$cachedEdges.size(), unloadedEdges, inRangeEdges, rendered);
        }

        if (rendered) {
            buffer.draw();
        }
    }

    private static void createoddities$renderEdgeLocal(Level level, StraightEdge edge, PoseStack ms,
                                                       VertexConsumer vb) {
        Vec3 direction = edge.end.subtract(edge.start);
        double length = direction.length();
        if (length < 1.0E-4) {
            return;
        }
        // Match BezierConnection's lateral vector: faceNormal (up) cross
        // direction. The opposite sign makes getModelAngles return roll=180°
        // and flips the tie/rail models below the track.
        Vec3 lateral = new Vec3(direction.z, 0, -direction.x).normalize();
        TrackMaterial.TrackModelHolder modelHolder = edge.material
                .getModelHolder();
        BlockState air = Blocks.AIR.defaultBlockState();

        int segments = Math.max(1, (int) Math.ceil(length / SEGMENT_LENGTH));
        for (int i = 0; i < segments; i++) {
            double t0 = i / (double) segments;
            double t1 = (i + 1) / (double) segments;
            Vec3 segmentStart = direction.scale(t0);
            Vec3 segmentEnd = direction.scale(t1);
            Vec3 midpoint = direction.scale((t0 + t1) * 0.5);
            int light = LevelRenderer.getLightColor(level, BlockPos.containing(edge.start.add(midpoint)));

            // Ties use the same model orientation convention as Create's
            // curved-track SegmentAngles.
            Vec3 tieAngles = TrackRenderer.getModelAngles(lateral, direction);
            PoseStack tiePose = new PoseStack();
            tiePose.translate(midpoint.x, midpoint.y, midpoint.z);
            tiePose.mulPose(Axis.YP.rotation((float) tieAngles.y));
            tiePose.mulPose(Axis.XP.rotation((float) tieAngles.x));
            tiePose.mulPose(Axis.ZP.rotation((float) tieAngles.z));
            tiePose.translate(-0.5f, -2.0f / 16.0f - 1.0f / 256.0f, 0);
            CachedBuffers.partial(modelHolder.tie(), air)
                    .mulPose(tiePose.last().pose())
                    .mulNormal(tiePose.last().normal())
                    .light(light)
                    .renderInto(ms, vb);

            for (int side = -1; side <= 1; side += 2) {
                double offset = side * RAIL_OFFSET;
                Vec3 railStart = segmentStart.add(lateral.scale(offset));
                Vec3 railEnd = segmentEnd.add(lateral.scale(offset));
                Vec3 railDirection = railEnd.subtract(railStart);
                Vec3 railAngles = TrackRenderer.getModelAngles(lateral, railDirection);

                PoseStack railPose = new PoseStack();
                railPose.translate(railStart.x, railStart.y, railStart.z);
                railPose.mulPose(Axis.YP.rotation((float) railAngles.y));
                railPose.mulPose(Axis.XP.rotation((float) railAngles.x));
                railPose.mulPose(Axis.ZP.rotation((float) railAngles.z));
                railPose.translate(0, -2.0f / 16.0f - 1.0f / 256.0f, -1.0f / 32.0f);
                railPose.scale(1, 1, (float) railDirection.length() * 2.1f);

                CachedBuffers.partial(side < 0 ? modelHolder.leftSegment() : modelHolder.rightSegment(), air)
                        .mulPose(railPose.last().pose())
                        .mulNormal(railPose.last().normal())
                        .light(light)
                        .renderInto(ms, vb);
            }
        }
    }

    private static boolean createoddities$chunkLoaded(ClientLevel level, Vec3 position) {
        return level.getChunkSource()
                .getChunkNow((int) Math.floor(position.x) >> 4, (int) Math.floor(position.z) >> 4) != null;
    }

    private static void createoddities$refreshCache(ClientLevel level) {
        int version = CreateClient.RAILWAYS.version;
        if (version == createoddities$cachedVersion
                && level.dimension() == createoddities$cachedDimension) {
            return;
        }

        createoddities$cachedVersion = version;
        createoddities$cachedDimension = level.dimension();
        List<StraightEdge> edges = new ArrayList<>();
        for (TrackGraph graph : CreateClient.RAILWAYS.trackNetworks.values()) {
            for (TrackNodeLocation location : graph.getNodes()) {
                if (!level.dimension().equals(location.dimension)) {
                    continue;
                }
                TrackNode node = graph.locateNode(location);
                Map<TrackNode, TrackEdge> connections = graph.getConnectionsFrom(node);
                int hashCode = node.hashCode();
                for (Map.Entry<TrackNode, TrackEdge> entry : connections.entrySet()) {
                    TrackNode other = entry.getKey();
                    if (other.hashCode() > hashCode) {
                        continue;
                    }
                    TrackEdge edge = entry.getValue();
                    if (edge.getTurn() != null || edge.isInterDimensional()) {
                        continue;
                    }
                    Vec3 start = node.getLocation().getLocation();
                    Vec3 end = other.getLocation().getLocation();
                    if (start.distanceToSqr(end) > 1.0E-4) {
                        edges.add(new StraightEdge(start, end, edge.getTrackMaterial()));
                    }
                }
            }
        }
        createoddities$cachedEdges = edges;
        LOGGER.info("Straight far-track edges cached: {}", edges.size());
    }

    private record StraightEdge(Vec3 start, Vec3 end, TrackMaterial material) {
    }
}
