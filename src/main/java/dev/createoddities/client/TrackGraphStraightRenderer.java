package dev.createoddities.client;

import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.simibubi.create.CreateClient;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNode;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;
import com.simibubi.create.content.trains.track.BezierConnection;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackMaterial;
import com.simibubi.create.content.trains.track.TrackShape;
import dev.createoddities.content.track.LongTrainTrackBlock;
import net.createmod.catnip.data.Couple;
import net.createmod.catnip.data.Iterate;
import net.createmod.catnip.render.CachedBuffers;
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
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.joml.Matrix4f;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Unified custom renderer for aligned/static Create tracks.
 *
 * <p>Curves are rendered from Create's tie/rail partial models. Aligned
 * straight runs are now rendered from synthetic straight Bezier segments
 * using exactly the same partial models, lighting and tie spacing, so curves
 * and straight tracks no longer look like two different renderers. Normal
 * chunk-rendered TrackBlock models are hidden client-side while this renderer
 * owns all aligned tracks.</p>
 *
 * <p>Long Train Tracks keep their custom 2:1 block models and are baked as
 * per-chunk blockstate meshes; all other static shapes use the partial-model
 * path.</p>
 */
public final class TrackGraphStraightRenderer {
    private static int createoddities$cachedVersion = Integer.MIN_VALUE;
    private static ResourceKey<Level> createoddities$cachedDimension;
    private static ClientLevel createoddities$cachedLevel;
    private static Map<ChunkPos, List<StraightBlock>> createoddities$longBlocksByChunk = Map.of();
    private static Map<ChunkPos, List<ChainSource>> createoddities$chainSourcesByChunk = Map.of();
    private static List<Mesh> createoddities$cachedMeshes = List.of();
    private static final List<Mesh> createoddities$visibleScratch = new ArrayList<>();
    private static final Set<ChunkPos> createoddities$readyChunks = new HashSet<>();
    private static final List<FarBatch> createoddities$farVisibleScratch = new ArrayList<>();
    private static final Map<ChunkPos, FarBatch> createoddities$farBatches = new LinkedHashMap<>();
    private static final Matrix4f createoddities$modelViewScratch = new Matrix4f();
    private static volatile boolean createoddities$geometryDirty;

    private TrackGraphStraightRenderer() {
    }

    public static void invalidateGeometry() {
        createoddities$geometryDirty = true;
    }

    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRIPWIRE_BLOCKS) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.player == null) {
            return;
        }
        boolean farActive = ModList.get().isLoaded("distanthorizons")
                && DistantHorizonsTrackLod.isFarRenderingEnabled();
        if (!farActive) {
            return;
        }
        if (createoddities$geometryDirty) {
            createoddities$closeCachedMeshes();
            createoddities$readyChunks.clear();
            createoddities$cachedVersion = Integer.MIN_VALUE;
            createoddities$geometryDirty = false;
        }
        createoddities$refreshCache(level);
        createoddities$refreshDirtyChunks(level);
        if (createoddities$cachedMeshes.isEmpty()) {
            return;
        }

        Camera camera = event.getCamera();
        Vec3 cameraPos = camera.getPosition();
        Frustum frustum = event.getFrustum();

        List<Mesh> visible = createoddities$visibleScratch;
        visible.clear();
        for (Mesh mesh : createoddities$cachedMeshes) {
            if (!createoddities$renderReady(level, mesh.chunk, mesh.bounds)) {
                createoddities$readyChunks.remove(mesh.chunk);
                continue;
            }
            if (createoddities$readyChunks.add(mesh.chunk)) {
                TrackLightingEvents.markStraightDirty(mesh.chunk);
            }
            if (frustum != null && !frustum.isVisible(mesh.bounds)) {
                continue;
            }
            visible.add(mesh);
        }
        if (visible.isEmpty()) {
            return;
        }

        RenderType type = RenderType.cutoutMipped();
        Matrix4f baseModelView = new Matrix4f(event.getModelViewMatrix());
        Matrix4f projection = event.getProjectionMatrix();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        type.setupRenderState();
        DistantHorizonsTrackHook.applyNearTrackGlState();
        ShaderInstance shader = RenderSystem.getShader();
        if (shader != null) {
            Matrix4f modelView = createoddities$modelViewScratch.set(baseModelView);
            shader.clear();
            try {
                shader.setDefaultUniforms(VertexFormat.Mode.QUADS, modelView, projection, mc.getWindow());
                shader.apply();
                for (Mesh mesh : visible) {
                    modelView.set(baseModelView);
                    modelView.translate(mesh.origin.getX() - (float) cameraPos.x,
                            mesh.origin.getY() - (float) cameraPos.y,
                            mesh.origin.getZ() - (float) cameraPos.z);
                    shader.MODEL_VIEW_MATRIX.set(modelView);
                    shader.MODEL_VIEW_MATRIX.upload();
                    mesh.buffer.bind();
                    mesh.buffer.draw();
                }
            } finally {
                VertexBuffer.unbind();
                shader.clear();
            }
        }
        type.clearRenderState();
    }

    /**
     * Draws the same VBO meshes from inside Distant Horizons' generic-object
     * render pass, while DH's framebuffer and depth buffer are bound.
     */
    public static void renderDeferred(Matrix4f baseModelView, Matrix4f projection, Vec3 cameraPos,
                                      Matrix4f clipFromWorld) {
        if (!DistantHorizonsTrackLod.isFarRenderingEnabled()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.player == null
                || !ModList.get().isLoaded("distanthorizons")) {
            return;
        }
        if (createoddities$geometryDirty) {
            createoddities$closeCachedMeshes();
            createoddities$cachedVersion = Integer.MIN_VALUE;
            createoddities$geometryDirty = false;
        }
        createoddities$refreshCache(level);
        createoddities$refreshDirtyChunks(level);
        if (createoddities$cachedMeshes.isEmpty()) {
            return;
        }
        createoddities$refreshFarBatches(level);
        if (createoddities$farBatches.isEmpty()) {
            return;
        }
        double maxDistance = TrackGraphCurveRenderer.getMaximumRenderDistance(mc);
        double maxDistanceSqr = maxDistance * maxDistance;
        List<FarBatch> visible = createoddities$farVisibleScratch;
        visible.clear();
        for (FarBatch batch : createoddities$farBatches.values()) {
            if (batch.bounds.distanceToSqr(cameraPos) <= maxDistanceSqr
                    && (clipFromWorld == null || FarTrackCuller.isVisible(clipFromWorld, batch.bounds))) {
                visible.add(batch);
            }
        }
        if (visible.isEmpty()) {
            return;
        }
        RenderType type = RenderType.cutoutMipped();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        type.setupRenderState();
        DistantHorizonsTrackHook.applyDepthStateForDh();
        ShaderInstance shader = RenderSystem.getShader();
        if (shader != null) {
            Matrix4f modelView = createoddities$modelViewScratch.set(baseModelView);
            shader.clear();
            try {
                shader.setDefaultUniforms(VertexFormat.Mode.QUADS, modelView, projection, mc.getWindow());
                shader.apply();
                for (FarBatch batch : visible) {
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
        }
        type.clearRenderState();
    }

    private static void createoddities$closeCachedMeshes() {
        for (Mesh mesh : createoddities$cachedMeshes) {
            try {
                mesh.buffer.close();
            } catch (Throwable ignored) {
                // GL context may already be gone during reload/shutdown.
            }
        }
        createoddities$cachedMeshes = List.of();
        for (FarBatch batch : createoddities$farBatches.values()) {
            try {
                batch.buffer.close();
            } catch (Throwable ignored) {
                // GL context may already be gone during reload/shutdown.
            }
        }
        createoddities$farBatches.clear();
    }

    private static void createoddities$refreshFarBatches(ClientLevel level) {
        Map<ChunkPos, List<Mesh>> unready = new LinkedHashMap<>();
        for (Mesh mesh : createoddities$cachedMeshes) {
            if (!createoddities$renderReady(level, mesh.chunk, mesh.bounds)) {
                ChunkPos region = TrackFarBatchBuilder.regionOf(mesh.chunk);
                unready.computeIfAbsent(region, key -> new ArrayList<>()).add(mesh);
            }
        }
        var iterator = createoddities$farBatches.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            if (!unready.containsKey(entry.getKey())) {
                try {
                    entry.getValue().buffer.close();
                } catch (Throwable ignored) {
                }
                iterator.remove();
            }
        }
        for (Map.Entry<ChunkPos, List<Mesh>> entry : unready.entrySet()) {
            FarBatch old = createoddities$farBatches.get(entry.getKey());
            List<Mesh> members = entry.getValue();
            if (old != null && old.members.equals(members)) {
                continue;
            }
            if (old != null) {
                try {
                    old.buffer.close();
                } catch (Throwable ignored) {
                }
                createoddities$farBatches.remove(entry.getKey());
            }
            BlockPos origin = TrackFarBatchBuilder.regionOrigin(entry.getKey());
            List<TrackFarBatchBuilder.RawMesh> raws = new ArrayList<>(members.size());
            List<BlockPos> origins = new ArrayList<>(members.size());
            double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, minZ = Double.MAX_VALUE;
            double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
            for (Mesh mesh : members) {
                raws.add(mesh.raw);
                origins.add(mesh.origin);
                minX = Math.min(minX, mesh.bounds.minX);
                minY = Math.min(minY, mesh.bounds.minY);
                minZ = Math.min(minZ, mesh.bounds.minZ);
                maxX = Math.max(maxX, mesh.bounds.maxX);
                maxY = Math.max(maxY, mesh.bounds.maxY);
                maxZ = Math.max(maxZ, mesh.bounds.maxZ);
            }
            VertexBuffer buffer = TrackFarBatchBuilder.build(raws, origins, origin);
            if (buffer != null) {
                createoddities$farBatches.put(entry.getKey(), new FarBatch(entry.getKey(),
                        List.copyOf(members), new AABB(minX, minY, minZ, maxX, maxY, maxZ),
                        origin, buffer));
            }
        }
    }

    private static boolean createoddities$chunkLoaded(ClientLevel level, BlockPos position) {
        return level.getChunkSource()
                .getChunkNow(position.getX() >> 4, position.getZ() >> 4) != null;
    }

    private static boolean createoddities$renderReady(ClientLevel level, ChunkPos chunk, AABB bounds) {
        if (level.getChunkSource().getChunkNow(chunk.x, chunk.z) == null) {
            return false;
        }
        int y = Mth.clamp((int) Math.floor(bounds.minY),
                level.getMinBuildHeight(), level.getMaxBuildHeight() - 1);
        return Minecraft.getInstance().levelRenderer
                .isSectionCompiled(new BlockPos(chunk.getMinBlockX(), y, chunk.getMinBlockZ()));
    }

    private static int createoddities$light(ClientLevel level, BlockPos position) {
        if (!createoddities$chunkLoaded(level, position)) {
            return LightTexture.FULL_SKY;
        }
        int light = LevelRenderer.getLightColor(level, position);
        return light == 0 ? LightTexture.FULL_SKY : light;
    }

    private static void createoddities$refreshDirtyChunks(ClientLevel level) {
        Set<ChunkPos> dirty = TrackLightingEvents.drainStraight();
        if (dirty.isEmpty()) {
            return;
        }
        List<Mesh> updated = new ArrayList<>(createoddities$cachedMeshes.size() + 16);
        for (Mesh mesh : createoddities$cachedMeshes) {
            if (dirty.contains(mesh.chunk)) {
                try {
                    mesh.buffer.close();
                } catch (Throwable ignored) {
                    // GL context may already be gone during shutdown/reload.
                }
            } else {
                updated.add(mesh);
            }
        }
        Set<ChainSource> sources = new LinkedHashSet<>();
        for (ChunkPos chunk : dirty) {
            sources.addAll(createoddities$chainSourcesByChunk.getOrDefault(chunk, List.of()));
        }
        for (ChainSource source : sources) {
            List<Mesh> meshes = createoddities$bakeChain(level, source, dirty, null);
            updated.addAll(meshes);
        }
        for (ChunkPos chunk : dirty) {
            List<StraightBlock> blocks = createoddities$longBlocksByChunk.get(chunk);
            if (blocks == null || blocks.isEmpty()) {
                continue;
            }
            Mesh mesh = createoddities$bakeBlockstateChunk(level, chunk, blocks);
            if (mesh != null) {
                updated.add(mesh);
            }
        }
        createoddities$cachedMeshes = updated;
    }

    private static void createoddities$refreshCache(ClientLevel level) {
        int version = CreateClient.RAILWAYS.version;
        boolean versionChanged = version != createoddities$cachedVersion;
        boolean dimensionChanged = level.dimension() != createoddities$cachedDimension;
        boolean levelChanged = level != createoddities$cachedLevel;
        if (!versionChanged && !dimensionChanged && !levelChanged) {
            return;
        }
        boolean fullRebuild = createoddities$cachedVersion == Integer.MIN_VALUE
                || dimensionChanged || levelChanged;
        if (fullRebuild) {
            createoddities$cachedLevel = level;
            createoddities$readyChunks.clear();
            createoddities$closeCachedMeshes();
            createoddities$cachedVersion = version;
            createoddities$cachedDimension = level.dimension();

            List<ChainSource> sources = new ArrayList<>();
            Map<ChunkPos, List<StraightBlock>> longBlocksByChunk = new LinkedHashMap<>();
            Map<ChunkPos, List<ChainSource>> chainSourcesByChunk = new LinkedHashMap<>();
            createoddities$collectSources(level, sources, chainSourcesByChunk, longBlocksByChunk);
            List<Mesh> meshes = new ArrayList<>();
            for (ChainSource source : sources) {
                meshes.addAll(createoddities$bakeChain(level, source, null, null));
            }
            for (Map.Entry<ChunkPos, List<StraightBlock>> entry : longBlocksByChunk.entrySet()) {
                Mesh mesh = createoddities$bakeBlockstateChunk(level, entry.getKey(), entry.getValue());
                if (mesh != null) {
                    meshes.add(mesh);
                }
            }
            createoddities$cachedMeshes = meshes;
            createoddities$longBlocksByChunk = longBlocksByChunk;
            createoddities$chainSourcesByChunk = chainSourcesByChunk;
            TrackLightingEvents.clearStraight();
            createoddities$requestSettle(chainSourcesByChunk.keySet(), longBlocksByChunk.keySet());
            return;
        }

        List<ChainSource> sources = new ArrayList<>();
        Map<ChunkPos, List<StraightBlock>> newLongBlocks = new LinkedHashMap<>();
        Map<ChunkPos, List<ChainSource>> newChainSources = new LinkedHashMap<>();
        createoddities$collectSources(level, sources, newChainSources, newLongBlocks);

        Set<ChunkPos> changed = new HashSet<>();
        for (ChunkPos chunk : createoddities$chainSourcesByChunk.keySet()) {
            if (!newChainSources.containsKey(chunk)
                    || !createoddities$sameSourceList(createoddities$chainSourcesByChunk.get(chunk),
                    newChainSources.get(chunk))) {
                changed.add(chunk);
            }
        }
        for (ChunkPos chunk : newChainSources.keySet()) {
            if (!createoddities$chainSourcesByChunk.containsKey(chunk)) {
                changed.add(chunk);
            }
        }
        for (ChunkPos chunk : createoddities$longBlocksByChunk.keySet()) {
            if (!newLongBlocks.containsKey(chunk)
                    || !Objects.equals(createoddities$longBlocksByChunk.get(chunk), newLongBlocks.get(chunk))) {
                changed.add(chunk);
            }
        }
        for (ChunkPos chunk : newLongBlocks.keySet()) {
            if (!createoddities$longBlocksByChunk.containsKey(chunk)) {
                changed.add(chunk);
            }
        }
        createoddities$cachedVersion = version;
        createoddities$cachedDimension = level.dimension();
        createoddities$longBlocksByChunk = newLongBlocks;
        createoddities$chainSourcesByChunk = newChainSources;
        if (changed.isEmpty()) {
            return;
        }

        List<Mesh> updated = new ArrayList<>();
        for (Mesh mesh : createoddities$cachedMeshes) {
            if (changed.contains(mesh.chunk)) {
                try {
                    mesh.buffer.close();
                } catch (Throwable ignored) {
                }
            } else {
                updated.add(mesh);
            }
        }
        Set<ChainSource> affected = new LinkedHashSet<>();
        for (ChunkPos chunk : changed) {
            affected.addAll(newChainSources.getOrDefault(chunk, List.of()));
        }
        for (ChainSource source : affected) {
            updated.addAll(createoddities$bakeChain(level, source, changed, null));
        }
        for (ChunkPos chunk : changed) {
            List<StraightBlock> blocks = newLongBlocks.get(chunk);
            if (blocks == null || blocks.isEmpty()) {
                continue;
            }
            Mesh mesh = createoddities$bakeBlockstateChunk(level, chunk, blocks);
            if (mesh != null) {
                updated.add(mesh);
            }
        }
        createoddities$cachedMeshes = updated;
    }

    private static void createoddities$requestSettle(Set<ChunkPos> chains, Set<ChunkPos> longBlocks) {
        for (ChunkPos chunk : chains) {
            TrackLightingEvents.requestChunkLoadRebuild(chunk);
        }
        for (ChunkPos chunk : longBlocks) {
            TrackLightingEvents.requestChunkLoadRebuild(chunk);
        }
    }

    private static void createoddities$collectSources(ClientLevel level, List<ChainSource> sources,
                                                       Map<ChunkPos, List<ChainSource>> chainSourcesByChunk,
                                                       Map<ChunkPos, List<StraightBlock>> longBlocksByChunk) {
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
                    Block materialBlock = edge.getTrackMaterial().getBlock();
                    boolean longTrack = materialBlock instanceof LongTrainTrackBlock;
                    if (!longTrack) {
                        ChainSource source = new ChainSource(start, end, edge,
                                node.getNormal(), other.getNormal());
                        sources.add(source);
                        createoddities$registerSourceChunks(source, chainSourcesByChunk);
                    }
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
                        BlockPos position = BlockPos.containing(a.add(plan.step.scale(i + 0.5)));
                        if (longTrack) {
                            longBlocksByChunk.computeIfAbsent(new ChunkPos(position), key -> new ArrayList<>())
                                    .add(new StraightBlock(position, plan.state));
                        }
                    }
                }
            }
        }
    }

    private static void createoddities$registerSourceChunks(ChainSource source,
                                                             Map<ChunkPos, List<ChainSource>> sourceMap) {
        Vec3 start = source.start;
        Vec3 end = source.end;
        Vec3 delta = end.subtract(start);
        double length = delta.length();
        if (length < 1.0E-4) {
            return;
        }
        Vec3 direction = delta.scale(1.0 / length);
        Vec3 normalA = createoddities$edgeNormal(source.startNormal, direction);
        Vec3 normalB = createoddities$edgeNormal(source.endNormal, direction.scale(-1));
        BlockPos origin = BlockPos.containing(start);
        BezierConnection connection = new BezierConnection(
                Couple.create(origin, BlockPos.containing(end)),
                Couple.create(start, end),
                Couple.create(direction, direction.scale(-1)),
                Couple.create(normalA, normalB),
                true, false, source.edge.getTrackMaterial());
        BezierConnection.SegmentAngles segments = connection.getBakedSegments();
        Set<ChunkPos> chunks = new LinkedHashSet<>();
        for (int i = 1; i < segments.length; i++) {
            BlockPos world = segments.lightPosition[i].offset(origin);
            chunks.add(new ChunkPos(world));
        }
        for (ChunkPos chunk : chunks) {
            sourceMap.computeIfAbsent(chunk, key -> new ArrayList<>()).add(source);
        }
    }

    private static boolean createoddities$sameSourceList(List<ChainSource> first, List<ChainSource> second) {
        if (first == null || second == null) {
            return first == second;
        }
        if (first.size() != second.size()) {
            return false;
        }
        for (int i = 0; i < first.size(); i++) {
            if (!createoddities$sameChainSource(first.get(i), second.get(i))) {
                return false;
            }
        }
        return true;
    }

    private static boolean createoddities$sameChainSource(ChainSource first, ChainSource second) {
        return first.start.equals(second.start) && first.end.equals(second.end)
                && first.startNormal.equals(second.startNormal) && first.endNormal.equals(second.endNormal)
                && first.edge.getTrackMaterial() == second.edge.getTrackMaterial();
    }

    /**
     * Builds a straight Bezier using the graph node endpoints and the curve
     * renderer's own partial models. The normal and tangent are chosen so the
     * generated segment is a straight track, not a curved one.
     */
    private static List<Mesh> createoddities$bakeChain(ClientLevel level, ChainSource source,
                                                         Set<ChunkPos> onlyChunks,
                                                         Map<ChunkPos, List<ChainSource>> sourceMap) {
        Vec3 start = source.start;
        Vec3 end = source.end;
        TrackEdge edge = source.edge;
        Vec3 startNormal = source.startNormal;
        Vec3 endNormal = source.endNormal;
        Vec3 delta = end.subtract(start);
        double length = delta.length();
        if (length < 1.0E-4) {
            return List.of();
        }
        Vec3 direction = delta.scale(1.0 / length);
        Vec3 normalA = createoddities$edgeNormal(startNormal, direction);
        Vec3 normalB = createoddities$edgeNormal(endNormal, direction.scale(-1));
        BlockPos origin = BlockPos.containing(start);
        BezierConnection connection = new BezierConnection(
                Couple.create(origin, BlockPos.containing(end)),
                Couple.create(start, end),
                Couple.create(direction, direction.scale(-1)),
                Couple.create(normalA, normalB),
                true, false, edge.getTrackMaterial());

        BlockState air = Blocks.AIR.defaultBlockState();
        TrackMaterial.TrackModelHolder holder = edge.getTrackMaterial().getModelHolder();
        BezierConnection.SegmentAngles segments = connection.getBakedSegments();
        Map<ChunkPos, List<Integer>> groups = new LinkedHashMap<>();
        for (int i = 1; i < segments.length; i++) {
            BlockPos world = segments.lightPosition[i].offset(origin);
            groups.computeIfAbsent(new ChunkPos(world), key -> new ArrayList<>()).add(i);
        }
        List<Mesh> meshes = new ArrayList<>();
        RenderType type = RenderType.cutoutMipped();
        for (Map.Entry<ChunkPos, List<Integer>> group : groups.entrySet()) {
            if (onlyChunks != null && !onlyChunks.contains(group.getKey())) {
                continue;
            }
            if (sourceMap != null) {
                sourceMap.computeIfAbsent(group.getKey(), key -> new ArrayList<>()).add(source);
            }
            BufferBuilder builder = Tesselator.getInstance().begin(type.mode, type.format);
            PoseStack ms = new PoseStack();
            for (int i : group.getValue()) {
                BlockPos lightPosition = segments.lightPosition[i].offset(origin);
                int light = createoddities$light(level, lightPosition);
                CachedBuffers.partial(holder.tie(), air)
                        .disableDiffuse()
                        .mulPose(segments.tieTransform[i].pose())
                        .mulNormal(segments.tieTransform[i].normal())
                        .light(light)
                        .renderInto(ms, new StaticShadeVertexConsumer(builder));
                for (boolean first : Iterate.trueAndFalse) {
                    PoseStack.Pose transform = segments.railTransforms[i].get(first);
                    CachedBuffers.partial(first ? holder.leftSegment() : holder.rightSegment(), air)
                            .disableDiffuse()
                            .mulPose(transform.pose())
                            .mulNormal(transform.normal())
                            .light(light)
                            .renderInto(ms, new StaticShadeVertexConsumer(builder));
                }
            }
            MeshData mesh = builder.build();
            if (mesh == null) {
                continue;
            }
            TrackFarBatchBuilder.RawMesh raw = TrackFarBatchBuilder.capture(mesh);
            VertexBuffer buffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
            buffer.bind();
            buffer.upload(mesh);
            VertexBuffer.unbind();
            meshes.add(new Mesh(origin,
                    createoddities$groupBounds(origin, segments.lightPosition, group.getValue()),
                    group.getKey(), false, raw, buffer));
        }
        return meshes;
    }

    private static Vec3 createoddities$edgeNormal(Vec3 candidate, Vec3 direction) {
        Vec3 normal = candidate == null ? Vec3.ZERO : candidate;
        if (normal.lengthSqr() < 1.0E-6) {
            normal = new Vec3(0, 1, 0);
        }
        if (Math.abs(normal.dot(direction)) > 0.99) {
            normal = new Vec3(0, 0, 1);
        }
        normal = normal.subtract(direction.scale(normal.dot(direction)));
        if (normal.lengthSqr() < 1.0E-6) {
            normal = new Vec3(0, 1, 0).subtract(direction.scale(direction.y));
        }
        return normal.normalize();
    }

    private static AABB createoddities$groupBounds(BlockPos origin, BlockPos[] positions, List<Integer> indices) {
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, minZ = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        for (int i : indices) {
            BlockPos p = positions[i];
            double x = origin.getX() + p.getX();
            double y = origin.getY() + p.getY();
            double z = origin.getZ() + p.getZ();
            minX = Math.min(minX, x);
            minY = Math.min(minY, y);
            minZ = Math.min(minZ, z);
            maxX = Math.max(maxX, x);
            maxY = Math.max(maxY, y);
            maxZ = Math.max(maxZ, z);
        }
        return new AABB(minX - 3.0, minY - 3.0, minZ - 3.0,
                maxX + 3.0, maxY + 3.0, maxZ + 3.0);
    }

    private static Mesh createoddities$bakeBlockstateChunk(ClientLevel level, ChunkPos chunkPos,
                                                           List<StraightBlock> blocks) {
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
        StaticShadeVertexConsumer shaped = new StaticShadeVertexConsumer(builder);
        MultiBufferSource source = renderType -> shaped;
        PoseStack ms = new PoseStack();
        TrackRenderSuppression.beginBake();
        try {
            for (StraightBlock block : blocks) {
                ms.pushPose();
                ms.translate(block.position.getX() - origin.getX(),
                        block.position.getY() - origin.getY(),
                        block.position.getZ() - origin.getZ());
                if (createoddities$chunkLoaded(level, block.position)) {
                    // renderBatched already applies Minecraft's directional
                    // shade to loaded chunks; wrapping it again double-darkened
                    // long-track sides. Only the unloaded renderSingleBlock
                    // path needs the fixed StaticShade wrapper.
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
        } finally {
            TrackRenderSuppression.endBake();
        }
        MeshData mesh = builder.build();
        if (mesh == null) {
            return null;
        }
        TrackFarBatchBuilder.RawMesh raw = TrackFarBatchBuilder.capture(mesh);
        VertexBuffer buffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
        buffer.bind();
        buffer.upload(mesh);
        VertexBuffer.unbind();
        return new Mesh(origin, bounds, chunkPos, true, raw, buffer);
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

    private record ChainPlan(BlockState state, Vec3 step) {
    }

    private record StraightBlock(BlockPos position, BlockState state) {
    }

    private record ChainSource(Vec3 start, Vec3 end, TrackEdge edge,
                               Vec3 startNormal, Vec3 endNormal) {
    }

    private record Mesh(BlockPos origin, AABB bounds, ChunkPos chunk, boolean longTrack,
                        TrackFarBatchBuilder.RawMesh raw, VertexBuffer buffer) {
    }

    private record FarBatch(ChunkPos region, List<Mesh> members, AABB bounds,
                            BlockPos origin, VertexBuffer buffer) {
    }
}
