package dev.createoddities.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.simibubi.create.CreateClient;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNode;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;
import com.simibubi.create.content.trains.track.BezierConnection;
import com.simibubi.create.content.trains.track.TrackMaterial;
import dev.createoddities.config.OdditiesConfig;
import net.createmod.catnip.data.Couple;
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
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_WEATHER) {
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

            BlockPos origin = edge.curve.bePositions.getFirst();
            ms.pushPose();
            ms.translate(origin.getX() - cameraPos.x, origin.getY() - cameraPos.y,
                    origin.getZ() - cameraPos.z);
            rendered |= TrackGraphCurveRenderer.renderVisibleSegments(
                    level, edge.curve, ms, vb, cameraPos, maxDistanceSqr) > 0;
            ms.popPose();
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
                        BezierConnection curve = createoddities$createStraightCurve(start, end,
                                edge.getTrackMaterial());
                        if (curve != null) {
                            edges.add(new StraightEdge(start, end, curve));
                        }
                    }
                }
            }
        }
        createoddities$cachedEdges = edges;
        LOGGER.info("Straight far-track edges cached: {}", edges.size());
    }

    private static BezierConnection createoddities$createStraightCurve(Vec3 start, Vec3 end,
                                                                        TrackMaterial material) {
        Vec3 direction = end.subtract(start);
        double length = direction.length();
        if (length < 1.0E-4) {
            return null;
        }
        Vec3 normalized = direction.scale(1.0 / length);
        Vec3 up = new Vec3(0, 1, 0);
        return new BezierConnection(
                Couple.create(BlockPos.containing(start), BlockPos.containing(end)),
                Couple.create(start, end),
                Couple.create(normalized, normalized.scale(-1)),
                Couple.create(up, up),
                true,
                false,
                material);
    }

    private record StraightEdge(Vec3 start, Vec3 end, BezierConnection curve) {
    }
}
