package dev.createoddities.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.CreateClient;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNode;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackMaterial;
import com.simibubi.create.content.trains.track.TrackShape;
import dev.createoddities.config.OdditiesConfig;
import dev.createoddities.content.track.LongTrainTrackBlock;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Far renderer for Create's static / aligned track models.
 *
 * <p>Straight, 45-degree diagonal, long 2:1 and slope track blocks are all
 * rendered from their real block state models. Loaded chunks keep their normal
 * chunk-baked models; unloaded track blocks are drawn from the synced client
 * track graph, which never loads chunks or creates block entities.</p>
 */
public final class TrackGraphStraightRenderer {
    private static final Logger LOGGER = LoggerFactory.getLogger("Create Oddities");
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
                || !DistantHorizonsTrackLod.isFarRenderingEnabled()) {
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
        double maxDistance = TrackGraphCurveRenderer.getMaximumRenderDistance(mc);
        double maxDistanceSqr = maxDistance * maxDistance;

        PoseStack ms = event.getPoseStack();
        MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();
        boolean rendered = false;
        int unloadedEdges = 0;
        int inRangeEdges = 0;

        for (StraightEdge edge : createoddities$cachedEdges) {
            // Only the chunk containing the track block itself decides whether
            // the normal chunk model or this far model owns the edge. Checking
            // both endpoints used to drop entire long-track blocks at chunk
            // borders and visibly truncated the line.
            if (createoddities$chunkLoaded(level, edge.position)) {
                continue;
            }
            unloadedEdges++;

            if (edge.midpoint.distanceToSqr(cameraPos) > maxDistanceSqr) {
                continue;
            }
            inRangeEdges++;

            ms.pushPose();
            ms.translate(edge.position.getX() - cameraPos.x, edge.position.getY() - cameraPos.y,
                    edge.position.getZ() - cameraPos.z);
            mc.getBlockRenderer()
                    .renderSingleBlock(edge.state, ms, buffer,
                            LightTexture.FULL_SKY, OverlayTexture.NO_OVERLAY);
            ms.popPose();
            rendered = true;
        }

        long now = System.currentTimeMillis();
        if (now - createoddities$lastLogMs >= 5000L) {
            createoddities$lastLogMs = now;
            LOGGER.info("Straight far-track: cachedEdges={} unloadedEdges={} inRangeEdges={} rendered={} maxDistance={}",
                    createoddities$cachedEdges.size(), unloadedEdges, inRangeEdges, rendered, (int) maxDistance);
        }

        if (rendered) {
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            buffer.endBatch();
        }
    }

    private static boolean createoddities$chunkLoaded(ClientLevel level, BlockPos position) {
        return level.getChunkSource()
                .getChunkNow(position.getX() >> 4, position.getZ() >> 4) != null;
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
        Map<String, Integer> stateCounts = new HashMap<>();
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
                    if (start.distanceToSqr(end) <= 1.0E-4) {
                        continue;
                    }
                    BlockState state = createoddities$stateForEdge(start, end, edge.getTrackMaterial());
                    if (state == null) {
                        continue;
                    }
                    Vec3 midpoint = start.add(end).scale(0.5);
                    BlockPos position = BlockPos.containing(midpoint);
                    if (state.getBlock() instanceof LongTrainTrackBlock) {
                        Vec3 axis = LongTrainTrackBlock.directionOf(state);
                        position = position.offset((int) Math.floor(axis.x * 0.5),
                                0, (int) Math.floor(axis.z * 0.5));
                    }
                    edges.add(new StraightEdge(midpoint, position,
                            new AABB(position).inflate(2.0), state, start, end));
                    stateCounts.merge(createoddities$stateLabel(state), 1, Integer::sum);
                }
            }
        }
        int checked = 0;
        int mismatches = 0;
        for (StraightEdge edge : edges) {
            if (createoddities$chunkLoaded(level, edge.position)) {
                checked++;
                BlockState actualState = level.getBlockState(edge.position);
                if (!createoddities$sameTrackState(actualState, edge.state)) {
                    mismatches++;
                    if (mismatches <= 8) {
                        LOGGER.info("Straight track state mismatch: pos={} expected={} actual={} start={} end={} nearLong={}",
                                edge.position, createoddities$stateLabel(edge.state),
                                createoddities$stateLabel(actualState), edge.start, edge.end,
                                createoddities$findNearbyLong(level, edge.position));
                    }
                }
            }
        }
        createoddities$cachedEdges = edges;
        LOGGER.info("Straight far-track edges cached: {} states={} loadedStateChecked={} stateMismatches={}",
                edges.size(), stateCounts, checked, mismatches);
    }

    private static String createoddities$findNearbyLong(ClientLevel level, BlockPos center) {
        for (int dy = -2; dy <= 2; dy++) {
            for (int dx = -4; dx <= 4; dx++) {
                for (int dz = -4; dz <= 4; dz++) {
                    BlockPos pos = center.offset(dx, dy, dz);
                    if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null
                            && level.getBlockState(pos).getBlock() instanceof LongTrainTrackBlock) {
                        return pos + " offset=" + dx + "," + dy + "," + dz;
                    }
                }
            }
        }
        return "none";
    }

    /**
     * Long-track graph edges land on the end-side of the physical block.
     * Their block positions are offset by half the directed 2:1 axis, so
     * canonicalize the undirected axis before selecting a direction and
     * applying the block-centre correction.
     */
    private static Vec3 createoddities$canonicalLongDirection(Vec3 direction) {
        if (direction.x < 0 || (direction.x == 0 && direction.z < 0)) {
            return direction.scale(-1);
        }
        return direction;
    }

    private static String createoddities$stateLabel(BlockState state) {
        Block block = state.getBlock();
        if (block instanceof LongTrainTrackBlock) {
            return block.builtInRegistryHolder().key().location() + "[long]";
        }
        if (state.hasProperty(TrackBlock.SHAPE)) {
            return block.builtInRegistryHolder().key().location() + "[" + state.getValue(TrackBlock.SHAPE) + "]";
        }
        return block.builtInRegistryHolder().key().location().toString();
    }

    private static boolean createoddities$sameTrackState(BlockState actual, BlockState expected) {
        if (!actual.is(expected.getBlock())) {
            return false;
        }
        if (actual.hasProperty(TrackBlock.SHAPE) && expected.hasProperty(TrackBlock.SHAPE)
                && actual.getValue(TrackBlock.SHAPE) != expected.getValue(TrackBlock.SHAPE)) {
            return false;
        }
        if (actual.hasProperty(LongTrainTrackBlock.LONG_DIRECTION)
                && expected.hasProperty(LongTrainTrackBlock.LONG_DIRECTION)
                && actual.getValue(LongTrainTrackBlock.LONG_DIRECTION)
                        != expected.getValue(LongTrainTrackBlock.LONG_DIRECTION)) {
            return false;
        }
        return true;
    }

    private static BlockState createoddities$stateForEdge(Vec3 start, Vec3 end, TrackMaterial material) {
        Vec3 direction = end.subtract(start);
        double length = direction.length();
        if (length < 1.0E-4) {
            return null;
        }
        Vec3 normalized = direction.scale(1.0 / length);
        Block block = material.getBlock();

        if (block instanceof LongTrainTrackBlock) {
            BlockState state = block.defaultBlockState();
            if (state.hasProperty(TrackBlock.SHAPE)) {
                state = state.setValue(TrackBlock.SHAPE, TrackShape.PD);
            }
            if (state.hasProperty(TrackBlock.HAS_BE)) {
                state = state.setValue(TrackBlock.HAS_BE, false);
            }
            if (state.hasProperty(TrackBlock.WATERLOGGED)) {
                state = state.setValue(TrackBlock.WATERLOGGED, false);
            }
            if (state.hasProperty(LongTrainTrackBlock.LONG_DIRECTION)) {
                state = state.setValue(LongTrainTrackBlock.LONG_DIRECTION,
                        LongTrainTrackBlock.directionIndex(createoddities$canonicalLongDirection(direction)));
            }
            return state;
        }

        if (block instanceof TrackBlock) {
            TrackShape shape = createoddities$shapeForDirection(normalized);
            if (shape == null) {
                return null;
            }
            return block.defaultBlockState()
                    .setValue(TrackBlock.SHAPE, shape)
                    .setValue(TrackBlock.HAS_BE, false)
                    .setValue(TrackBlock.WATERLOGGED, false);
        }
        return null;
    }

    /**
     * Maps a graph edge onto the static Create block state. This is the block
     * model path, not the curved segment partial-model path.
     */
    private static TrackShape createoddities$shapeForDirection(Vec3 direction) {
        double ax = Math.abs(direction.x);
        double ay = Math.abs(direction.y);
        double az = Math.abs(direction.z);

        if (ay > 0.25) {
            if (ax > az) {
                return direction.x * direction.y > 0 ? TrackShape.AE : TrackShape.AW;
            }
            return direction.z * direction.y > 0 ? TrackShape.AS : TrackShape.AN;
        }

        if (ax < 0.15 && az > 0.15) {
            return TrackShape.ZO;
        }
        if (az < 0.15 && ax > 0.15) {
            return TrackShape.XO;
        }
        if (ax > 0.15 && az > 0.15
                && Math.abs(ax - az) < 0.35 * Math.max(ax, az)) {
            return direction.x * direction.z > 0 ? TrackShape.PD : TrackShape.ND;
        }
        return null;
    }

    private record StraightEdge(Vec3 midpoint, BlockPos position, AABB bounds, BlockState state,
                                  Vec3 start, Vec3 end) {
    }
}
