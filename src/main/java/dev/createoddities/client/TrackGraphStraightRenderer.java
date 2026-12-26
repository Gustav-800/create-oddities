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
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Far renderer for Create's static / aligned tracks.
 *
 * <p>Create's track graph merges a run of straight blocks into one long
 * TrackEdge. Rendering one model per edge therefore leaves gaps. This class
 * expands each edge along its real block axis and renders every physical
 * block position separately, while loaded chunks keep their normal models.</p>
 */
public final class TrackGraphStraightRenderer {
    private static final Logger LOGGER = LoggerFactory.getLogger("Create Oddities");
    private static long createoddities$lastLogMs;

    private static int createoddities$cachedVersion = Integer.MIN_VALUE;
    private static ResourceKey<Level> createoddities$cachedDimension;
    private static List<StraightBlock> createoddities$cachedBlocks = List.of();
    private static int createoddities$cachedChains;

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
        if (createoddities$cachedBlocks.isEmpty()) {
            return;
        }

        Camera camera = event.getCamera();
        Vec3 cameraPos = camera.getPosition();
        double maxDistance = TrackGraphCurveRenderer.getMaximumRenderDistance(mc);
        double maxDistanceSqr = maxDistance * maxDistance;

        PoseStack ms = event.getPoseStack();
        MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();
        boolean rendered = false;
        int unloadedBlocks = 0;
        int inRangeBlocks = 0;

        for (StraightBlock block : createoddities$cachedBlocks) {
            if (createoddities$chunkLoaded(level, block.position)) {
                continue;
            }
            unloadedBlocks++;

            if (block.center().distanceToSqr(cameraPos) > maxDistanceSqr) {
                continue;
            }
            inRangeBlocks++;

            ms.pushPose();
            ms.translate(block.position.getX() - cameraPos.x, block.position.getY() - cameraPos.y,
                    block.position.getZ() - cameraPos.z);
            mc.getBlockRenderer()
                    .renderSingleBlock(block.state, ms, buffer, LightTexture.FULL_SKY,
                            OverlayTexture.NO_OVERLAY);
            ms.popPose();
            rendered = true;
        }

        long now = System.currentTimeMillis();
        if (now - createoddities$lastLogMs >= 5000L) {
            createoddities$lastLogMs = now;
            LOGGER.info("Straight far-track: chains={} blocks={} unloadedBlocks={} inRangeBlocks={} rendered={} maxDistance={}",
                    createoddities$cachedChains, createoddities$cachedBlocks.size(), unloadedBlocks,
                    inRangeBlocks, rendered, (int) maxDistance);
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
        Map<BlockPos, BlockState> uniqueBlocks = new LinkedHashMap<>();
        Map<String, Integer> stateCounts = new LinkedHashMap<>();
        int chains = 0;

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
                    ChainPlan plan = createoddities$planForEdge(start, end, edge.getTrackMaterial());
                    if (plan == null) {
                        continue;
                    }
                    chains++;

                    Vec3 a = start;
                    Vec3 b = end;
                    if (b.subtract(a).dot(plan.step) < 0) {
                        a = end;
                        b = start;
                    }
                    double length = a.distanceTo(b);
                    double stepLength = plan.step.length();
                    if (stepLength < 1.0E-6) {
                        continue;
                    }
                    int blocks = Math.max(1, (int) Math.round(length / stepLength));
                    for (int i = 0; i < blocks; i++) {
                        Vec3 center = a.add(plan.step.scale(i + 0.5));
                        BlockPos position = BlockPos.containing(center);
                        uniqueBlocks.putIfAbsent(position, plan.state);
                        stateCounts.merge(createoddities$stateLabel(plan.state), 1, Integer::sum);
                    }
                }
            }
        }

        List<StraightBlock> blocks = new ArrayList<>(uniqueBlocks.size());
        for (Map.Entry<BlockPos, BlockState> entry : uniqueBlocks.entrySet()) {
            blocks.add(new StraightBlock(entry.getKey(), entry.getValue()));
        }

        int checked = 0;
        int mismatches = 0;
        for (StraightBlock block : blocks) {
            if (createoddities$chunkLoaded(level, block.position)) {
                checked++;
                BlockState actual = level.getBlockState(block.position);
                if (!createoddities$sameTrackState(actual, block.state)) {
                    mismatches++;
                    if (mismatches <= 8) {
                        LOGGER.info("Straight track state mismatch: pos={} expected={} actual={}",
                                block.position, createoddities$stateLabel(block.state),
                                createoddities$stateLabel(actual));
                    }
                }
            }
        }

        createoddities$cachedBlocks = blocks;
        createoddities$cachedChains = chains;
        LOGGER.info("Straight far-track chains cached: chains={} blocks={} states={} loadedStateChecked={} stateMismatches={}",
                chains, blocks.size(), stateCounts, checked, mismatches);
    }

    private static ChainPlan createoddities$planForEdge(Vec3 start, Vec3 end, TrackMaterial material) {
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
            Vec3 canonical = normalized.x < 0 || (normalized.x == 0 && normalized.z < 0)
                    ? normalized.scale(-1) : normalized;
            if (state.hasProperty(LongTrainTrackBlock.LONG_DIRECTION)) {
                state = state.setValue(LongTrainTrackBlock.LONG_DIRECTION,
                        LongTrainTrackBlock.directionIndex(canonical));
            }
            return new ChainPlan(state, LongTrainTrackBlock.directionOf(state));
        }

        if (block instanceof TrackBlock) {
            TrackShape shape = createoddities$shapeForDirection(normalized);
            if (shape == null) {
                return null;
            }
            BlockState state = block.defaultBlockState()
                    .setValue(TrackBlock.SHAPE, shape)
                    .setValue(TrackBlock.HAS_BE, false)
                    .setValue(TrackBlock.WATERLOGGED, false);
            List<Vec3> axes = shape.getAxes();
            if (axes.isEmpty()) {
                return null;
            }
            return new ChainPlan(state, axes.get(0));
        }
        return null;
    }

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
        return true;
    }

    private record ChainPlan(BlockState state, Vec3 step) {
    }

    private record StraightBlock(BlockPos position, BlockState state) {
        private Vec3 center() {
            return new Vec3(position.getX() + 0.5, position.getY(), position.getZ() + 0.5);
        }
    }
}
