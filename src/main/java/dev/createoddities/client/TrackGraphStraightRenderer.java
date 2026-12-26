package dev.createoddities.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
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
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.util.RandomSource;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Far renderer for Create's static / aligned tracks.
 *
 * <p>Create's track graph merges straight runs into long TrackEdges. This
 * renderer expands every edge along its block axis, then bakes all resulting
 * static models into one VertexBuffer per chunk. In the hot path each visible
 * chunk costs a distance/frustum test and one VBO draw call.</p>
 *
 * <p>A chunk is handled by the far renderer when it is outside the vanilla
 * render distance OR not loaded yet. Loaded chunks inside the vanilla render
 * distance stay on Create's normal chunk renderer. This fills the old gap
 * between the loaded render distance and the DH LOD horizon.</p>
 */
public final class TrackGraphStraightRenderer {
    private static final Logger LOGGER = LoggerFactory.getLogger("Create Oddities");
    private static long createoddities$lastLogMs;

    private static int createoddities$cachedVersion = Integer.MIN_VALUE;
    private static ResourceKey<Level> createoddities$cachedDimension;
    private static List<ChunkMesh> createoddities$cachedChunks = List.of();
    private static int createoddities$cachedChains;
    private static int createoddities$cachedBlocks;
    private static volatile boolean createoddities$geometryDirty;

    private TrackGraphStraightRenderer() {
    }

    public static void invalidateGeometry() {
        createoddities$geometryDirty = true;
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

        if (createoddities$geometryDirty) {
            createoddities$closeCachedChunks();
            createoddities$cachedVersion = Integer.MIN_VALUE;
            createoddities$geometryDirty = false;
        }
        createoddities$refreshCache(level);
        if (createoddities$cachedChunks.isEmpty()) {
            return;
        }

        Camera camera = event.getCamera();
        Vec3 cameraPos = camera.getPosition();
        Frustum frustum = event.getFrustum();
        double maxDistance = TrackGraphCurveRenderer.getMaximumRenderDistance(mc);
        double maxDistanceSqr = maxDistance * maxDistance;
        int viewChunks = mc.options.getEffectiveRenderDistance();
        // Start the far overlay well inside the vanilla radius. Sodium/DH and
        // chunk culling can stop normal models before the nominal edge, so the
        // far copy must already be opaque by then to avoid a translucent gap.
        int fadeEnd = Math.max(1, viewChunks - 4);
        int fadeStart = Math.max(0, fadeEnd - 2);
        int cameraChunkX = (int) Math.floor(cameraPos.x) >> 4;
        int cameraChunkZ = (int) Math.floor(cameraPos.z) >> 4;

        List<VisibleChunk> opaque = new ArrayList<>();
        List<VisibleChunk> fading = new ArrayList<>();
        for (ChunkMesh mesh : createoddities$cachedChunks) {
            int chunkX = mesh.origin.getX() >> 4;
            int chunkZ = mesh.origin.getZ() >> 4;
            int dx = Math.abs(chunkX - cameraChunkX);
            int dz = Math.abs(chunkZ - cameraChunkZ);
            int chunkDistance = Math.max(dx, dz);
            boolean loaded = createoddities$chunkLoaded(level, mesh.origin);
            float alpha;
            if (!loaded) {
                alpha = 1.0F;
            } else if (chunkDistance <= fadeStart) {
                // Deep inside the normal render distance: Create's chunk
                // renderer owns the model.
                continue;
            } else if (chunkDistance <= fadeEnd) {
                alpha = Math.min(1.0F, (chunkDistance - fadeStart) / (float) (fadeEnd - fadeStart));
            } else {
                alpha = 1.0F;
            }
            if (mesh.bounds.distanceToSqr(cameraPos) > maxDistanceSqr) {
                continue;
            }
            if (frustum != null && !frustum.isVisible(mesh.bounds)) {
                continue;
            }
            if (alpha >= 0.999F) {
                opaque.add(new VisibleChunk(mesh, 1.0F));
            } else {
                fading.add(new VisibleChunk(mesh, alpha));
            }
        }
        if (opaque.isEmpty() && fading.isEmpty()) {
            return;
        }

        Matrix4f baseModelView = new Matrix4f(event.getModelViewMatrix());
        Matrix4f projection = event.getProjectionMatrix();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        GL11.glEnable(GL11.GL_POLYGON_OFFSET_FILL);
        GL11.glPolygonOffset(-1.0F, -1.0F);

        // Deep overlap: opaque far chunks replace normal models once they are
        // already well inside the normal radius. The remaining band blends the
        // far copy in translucent so no hard edge remains.
        if (!opaque.isEmpty()) {
            RenderType type = RenderType.cutoutMipped();
            type.setupRenderState();
            RenderSystem.depthMask(false);
            ShaderInstance shader = RenderSystem.getShader();
            if (shader != null) {
                RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
                createoddities$drawChunks(opaque, baseModelView, projection, shader, cameraPos);
            }
            type.clearRenderState();
            RenderSystem.depthMask(false);
        }
        if (!fading.isEmpty()) {
            RenderType type = RenderType.translucent();
            type.setupRenderState();
            RenderSystem.depthMask(false);
            ShaderInstance shader = RenderSystem.getShader();
            if (shader != null) {
                for (VisibleChunk visibleChunk : fading) {
                    Matrix4f modelView = new Matrix4f(baseModelView);
                    modelView.translate(visibleChunk.mesh.origin.getX() - (float) cameraPos.x,
                            visibleChunk.mesh.origin.getY() - (float) cameraPos.y,
                            visibleChunk.mesh.origin.getZ() - (float) cameraPos.z);
                    RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, visibleChunk.alpha);
                    visibleChunk.mesh.buffer.bind();
                    visibleChunk.mesh.buffer.drawWithShader(modelView, projection, shader);
                }
                VertexBuffer.unbind();
                RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            }
            type.clearRenderState();
        }
        GL11.glDisable(GL11.GL_POLYGON_OFFSET_FILL);
        RenderSystem.depthMask(true);

        long now = System.currentTimeMillis();
        if (now - createoddities$lastLogMs >= 5000L) {
            createoddities$lastLogMs = now;
            LOGGER.info("Straight far-track: chains={} blocks={} visibleChunks={} maxDistance={}",
                    createoddities$cachedChains, createoddities$cachedBlocks, opaque.size() + fading.size(), (int) maxDistance);
        }
    }

    private static void createoddities$drawChunks(List<VisibleChunk> chunks, Matrix4f baseModelView,
                                                  Matrix4f projection, ShaderInstance shader, Vec3 cameraPos) {
        for (VisibleChunk visibleChunk : chunks) {
            ChunkMesh mesh = visibleChunk.mesh;
            Matrix4f modelView = new Matrix4f(baseModelView);
            modelView.translate(mesh.origin.getX() - (float) cameraPos.x,
                    mesh.origin.getY() - (float) cameraPos.y,
                    mesh.origin.getZ() - (float) cameraPos.z);
            mesh.buffer.bind();
            mesh.buffer.drawWithShader(modelView, projection, shader);
        }
        VertexBuffer.unbind();
    }

    private static void createoddities$closeCachedChunks() {
        for (ChunkMesh mesh : createoddities$cachedChunks) {
            try {
                mesh.buffer.close();
            } catch (Throwable ignored) {
                // GL context may already be gone during reload/shutdown.
            }
        }
        createoddities$cachedChunks = List.of();
    }

    private static boolean createoddities$chunkLoaded(ClientLevel level, BlockPos position) {
        return level.getChunkSource()
                .getChunkNow(position.getX() >> 4, position.getZ() >> 4) != null;
    }

    private static int createoddities$light(ClientLevel level, BlockPos position) {
        if (level.getChunkSource().getChunkNow(position.getX() >> 4, position.getZ() >> 4) == null) {
            return LightTexture.FULL_SKY;
        }
        return LevelRenderer.getLightColor(level, position);
    }

    private static void createoddities$refreshCache(ClientLevel level) {
        int version = CreateClient.RAILWAYS.version;
        if (version == createoddities$cachedVersion
                && level.dimension() == createoddities$cachedDimension) {
            return;
        }

        createoddities$closeCachedChunks();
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
                    int count = Math.max(1, (int) Math.round(length / stepLength));
                    for (int i = 0; i < count; i++) {
                        Vec3 center = a.add(plan.step.scale(i + 0.5));
                        BlockPos position = BlockPos.containing(center);
                        uniqueBlocks.putIfAbsent(position, plan.state);
                        stateCounts.merge(createoddities$stateLabel(plan.state), 1, Integer::sum);
                    }
                }
            }
        }

        Map<ChunkPos, List<StraightBlock>> byChunk = new LinkedHashMap<>();
        for (Map.Entry<BlockPos, BlockState> entry : uniqueBlocks.entrySet()) {
            ChunkPos chunkPos = new ChunkPos(entry.getKey());
            byChunk.computeIfAbsent(chunkPos, key -> new ArrayList<>())
                    .add(new StraightBlock(entry.getKey(), entry.getValue()));
        }

        List<ChunkMesh> chunks = new ArrayList<>(byChunk.size());
        int checked = 0;
        int mismatches = 0;
        for (Map.Entry<ChunkPos, List<StraightBlock>> entry : byChunk.entrySet()) {
            ChunkMesh mesh = ChunkMesh.bake(level, entry.getKey(), entry.getValue());
            if (mesh == null) {
                continue;
            }
            chunks.add(mesh);
            for (StraightBlock block : entry.getValue()) {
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
        }

        createoddities$cachedChunks = chunks;
        createoddities$cachedChains = chains;
        createoddities$cachedBlocks = uniqueBlocks.size();
        LOGGER.info("Straight far-track chunks baked: chains={} blocks={} chunks={} states={} loadedStateChecked={} stateMismatches={}",
                chains, uniqueBlocks.size(), chunks.size(), stateCounts, checked, mismatches);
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
        return !actual.hasProperty(TrackBlock.SHAPE) || !expected.hasProperty(TrackBlock.SHAPE)
                || actual.getValue(TrackBlock.SHAPE) == expected.getValue(TrackBlock.SHAPE);
    }

    private record ChainPlan(BlockState state, Vec3 step) {
    }

    private record StraightBlock(BlockPos position, BlockState state) {
    }

    private record VisibleChunk(ChunkMesh mesh, float alpha) {
    }

    private static final class ChunkMesh {
        private final BlockPos origin;
        private final AABB bounds;
        private final VertexBuffer buffer;

        private ChunkMesh(BlockPos origin, AABB bounds, VertexBuffer buffer) {
            this.origin = origin;
            this.bounds = bounds;
            this.buffer = buffer;
        }

        private static ChunkMesh bake(ClientLevel level, ChunkPos chunkPos, List<StraightBlock> blocks) {
            int minX = chunkPos.getMinBlockX();
            int minZ = chunkPos.getMinBlockZ();
            int minY = Integer.MAX_VALUE;
            int maxY = Integer.MIN_VALUE;
            for (StraightBlock block : blocks) {
                minY = Math.min(minY, block.position.getY());
                maxY = Math.max(maxY, block.position.getY());
            }
            BlockPos origin = new BlockPos(minX, minY, minZ);
            AABB bounds = new AABB(minX - 2.0, minY - 2.0, minZ - 2.0,
                    minX + 18.0, maxY + 3.0, minZ + 18.0);
            RenderType type = RenderType.cutoutMipped();
            BufferBuilder builder = Tesselator.getInstance().begin(type.mode, type.format);
            MultiBufferSource source = renderType -> builder;
            PoseStack ms = new PoseStack();
            for (StraightBlock block : blocks) {
                ms.pushPose();
                ms.translate(block.position.getX() - origin.getX(),
                        block.position.getY() - origin.getY(),
                        block.position.getZ() - origin.getZ());
                if (createoddities$chunkLoaded(level, block.position)) {
                    // Use the real level so ambient occlusion and smooth light
                    // match Create's normal chunk-rendered track model exactly.
                    Minecraft.getInstance().getBlockRenderer().renderBatched(
                            block.state, block.position, level, ms, builder, true,
                            RandomSource.create(block.position.asLong()), ModelData.EMPTY, type);
                } else {
                    Minecraft.getInstance().getBlockRenderer()
                            .renderSingleBlock(block.state, ms, source,
                                    LightTexture.FULL_SKY, OverlayTexture.NO_OVERLAY);
                }
                ms.popPose();
            }
            MeshData mesh = builder.build();
            if (mesh == null) {
                return null;
            }
            VertexBuffer vertexBuffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
            vertexBuffer.bind();
            vertexBuffer.upload(mesh);
            VertexBuffer.unbind();
            return new ChunkMesh(origin, bounds, vertexBuffer);
        }
    }
}
