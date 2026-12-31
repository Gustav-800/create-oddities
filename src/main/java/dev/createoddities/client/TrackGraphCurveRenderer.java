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
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.track.BezierConnection;
import com.simibubi.create.content.trains.track.TrackMaterial;
import net.createmod.catnip.data.Iterate;
import net.createmod.catnip.render.CachedBuffers;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.fml.ModList;
import org.joml.Matrix4f;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.simibubi.create.AllPartialModels.GIRDER_SEGMENT_BOTTOM;
import static com.simibubi.create.AllPartialModels.GIRDER_SEGMENT_MIDDLE;
import static com.simibubi.create.AllPartialModels.GIRDER_SEGMENT_TOP;

/**
 * Unified client renderer for placed Bezier curves, driven by the already
 * synced client track graph. Create's endpoint renderers are disabled through
 * CurveRenderVisibility while this renderer is active.
 *
 * <p>Each whole curve is baked once into a static VertexBuffer. The hot path
 * then uses only distance/frustum tests and one draw call per visible curve,
 * instead of rebuilding thousands of segment transforms every frame. The VBO
 * is rebuilt when the track graph changes or resources are reloaded.</p>
 *
 * <p>Sodium/Embeddium still render their own chunk geometry; custom geometry
 * uses the event's Frustum for matching camera culling.</p>
 */
public final class TrackGraphCurveRenderer {
    private static int createoddities$cachedVersion = Integer.MIN_VALUE;
    private static ResourceKey<Level> createoddities$cachedDimension;
    private static ClientLevel createoddities$cachedLevel;
    private static List<CurveMesh> createoddities$cachedCurves = List.of();
    private static final List<CurveMesh> createoddities$visibleScratch = new ArrayList<>();
    private static final Set<ChunkPos> createoddities$readyChunks = new HashSet<>();
    private static final List<FarBatch> createoddities$farVisibleScratch = new ArrayList<>();
    private static final Map<ChunkPos, FarBatch> createoddities$farBatches = new LinkedHashMap<>();
    private static final Matrix4f createoddities$modelViewScratch = new Matrix4f();
    private static Map<ChunkPos, Set<BezierConnection>> createoddities$curveSourcesByChunk = Map.of();
    private static volatile boolean createoddities$geometryDirty;

    private TrackGraphCurveRenderer() {
    }

    /**
     * Marks cached GPU geometry stale after a resource/model reload. The
     * buffers are closed and rebuilt on the next render-thread pass.
     */
    public static void invalidateGeometry() {
        createoddities$geometryDirty = true;
    }

    /**
     * Use DH's LOD horizon when installed so custom track geometry is not
     * truncated at the vanilla chunk render distance.
     */
    public static double getMaximumRenderDistance(Minecraft mc) {
        if (ModList.get().isLoaded("distanthorizons")
                && DistantHorizonsTrackLod.isFarRenderingEnabled()) {
            double lodDistance = DistantHorizonsTrackLod.getLodRenderDistanceBlocks();
            if (lodDistance > 0) {
                return lodDistance;
            }
        }
        int renderDistance = mc.options.getEffectiveRenderDistance();
        return Math.max(64.0, renderDistance * 16.0 + 64.0);
    }

    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRIPWIRE_BLOCKS) {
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
            createoddities$closeCachedCurves();
            createoddities$readyChunks.clear();
            createoddities$cachedVersion = Integer.MIN_VALUE;
            createoddities$geometryDirty = false;
        }
        createoddities$refreshCache(level);
        createoddities$refreshDirtyChunks(level);
        if (createoddities$cachedCurves.isEmpty()) {
            return;
        }

        Camera camera = event.getCamera();
        Vec3 cameraPos = camera.getPosition();
        Frustum frustum = event.getFrustum();

        List<CurveMesh> visible = createoddities$visibleScratch;
        visible.clear();
        for (CurveMesh mesh : createoddities$cachedCurves) {
            if (!createoddities$renderReady(level, mesh.chunk, mesh.bounds)) {
                createoddities$readyChunks.remove(mesh.chunk);
                continue;
            }
            if (createoddities$readyChunks.add(mesh.chunk)) {
                TrackLightingEvents.markCurveDirty(mesh.chunk);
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
        // VertexBuffer.drawWithShader needs the full RenderSystem view rotation;
        // the event PoseStack only carries the level-space transform used by
        // vertex writers. Using the PoseStack matrix here makes the whole VBO
        // follow the camera instead of staying in world space.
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
                for (CurveMesh mesh : visible) {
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
            createoddities$closeCachedCurves();
            createoddities$cachedVersion = Integer.MIN_VALUE;
            createoddities$geometryDirty = false;
        }
        createoddities$refreshCache(level);
        createoddities$refreshDirtyChunks(level);
        if (createoddities$cachedCurves.isEmpty()) {
            return;
        }
        createoddities$refreshFarBatches(level);
        if (createoddities$farBatches.isEmpty()) {
            return;
        }
        double maxDistance = getMaximumRenderDistance(mc);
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

    private static void createoddities$closeCachedCurves() {
        for (CurveMesh mesh : createoddities$cachedCurves) {
            try {
                mesh.buffer.close();
            } catch (Throwable ignored) {
                // GL context may already be gone during shutdown/reload.
            }
        }
        createoddities$cachedCurves = List.of();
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
        Map<ChunkPos, List<CurveMesh>> unready = new LinkedHashMap<>();
        for (CurveMesh mesh : createoddities$cachedCurves) {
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
        for (Map.Entry<ChunkPos, List<CurveMesh>> entry : unready.entrySet()) {
            FarBatch old = createoddities$farBatches.get(entry.getKey());
            List<CurveMesh> members = entry.getValue();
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
            for (CurveMesh mesh : members) {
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

    private static int createoddities$light(Level level, BlockPos position) {
        if (level instanceof ClientLevel clientLevel
                && clientLevel.getChunkSource()
                        .getChunkNow(position.getX() >> 4, position.getZ() >> 4) == null) {
            return LightTexture.FULL_SKY;
        }
        int light = LevelRenderer.getLightColor(level, position);
        return light == 0 ? LightTexture.FULL_SKY : light;
    }

    private static boolean createoddities$renderReady(Level level, ChunkPos chunk, AABB bounds) {
        if (!(level instanceof ClientLevel client)
                || client.getChunkSource().getChunkNow(chunk.x, chunk.z) == null) {
            return false;
        }
        int y = Mth.clamp((int) Math.floor(bounds.minY),
                client.getMinBuildHeight(), client.getMaxBuildHeight() - 1);
        return Minecraft.getInstance().levelRenderer
                .isSectionCompiled(new BlockPos(chunk.getMinBlockX(), y, chunk.getMinBlockZ()));
    }

    private static void createoddities$refreshDirtyChunks(ClientLevel level) {
        Set<ChunkPos> dirty = TrackLightingEvents.drainCurve();
        if (dirty.isEmpty()) {
            return;
        }
        List<CurveMesh> updated = new ArrayList<>(createoddities$cachedCurves.size() + 16);
        for (CurveMesh mesh : createoddities$cachedCurves) {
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
        Set<BezierConnection> sources = new LinkedHashSet<>();
        for (ChunkPos chunk : dirty) {
            sources.addAll(createoddities$curveSourcesByChunk.getOrDefault(chunk, Set.of()));
        }
        for (BezierConnection curve : sources) {
            List<CurveMesh> meshes = CurveMesh.bake(curve, level, dirty);
            updated.addAll(meshes);
        }
        createoddities$cachedCurves = updated;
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
            createoddities$closeCachedCurves();
            createoddities$cachedVersion = version;
            createoddities$cachedDimension = level.dimension();
            List<BezierConnection> curvesList = new ArrayList<>();
            Map<ChunkPos, Set<BezierConnection>> curveSourcesByChunk = new LinkedHashMap<>();
            for (TrackGraph graph : CreateClient.RAILWAYS.trackNetworks.values()) {
                graph.invalidateBounds();
                for (BezierConnection curve : graph.getBounds(level).beziers) {
                    curvesList.add(curve);
                    for (ChunkPos chunk : CurveMesh.collectChunks(curve)) {
                        curveSourcesByChunk.computeIfAbsent(chunk, key -> new LinkedHashSet<>()).add(curve);
                    }
                }
            }
            List<CurveMesh> curves = new ArrayList<>();
            for (BezierConnection curve : curvesList) {
                curves.addAll(CurveMesh.bake(curve, level, null));
            }
            createoddities$cachedCurves = curves;
            createoddities$curveSourcesByChunk = curveSourcesByChunk;
            TrackLightingEvents.clearCurve();
            for (ChunkPos chunk : curveSourcesByChunk.keySet()) {
                TrackLightingEvents.requestChunkLoadRebuild(chunk);
            }
            return;
        }

        List<BezierConnection> curvesList = new ArrayList<>();
        Map<ChunkPos, Set<BezierConnection>> newSources = new LinkedHashMap<>();
        for (TrackGraph graph : CreateClient.RAILWAYS.trackNetworks.values()) {
            graph.invalidateBounds();
            for (BezierConnection curve : graph.getBounds(level).beziers) {
                curvesList.add(curve);
                for (ChunkPos chunk : CurveMesh.collectChunks(curve)) {
                    newSources.computeIfAbsent(chunk, key -> new LinkedHashSet<>()).add(curve);
                }
            }
        }
        Set<ChunkPos> changed = new HashSet<>();
        for (ChunkPos chunk : createoddities$curveSourcesByChunk.keySet()) {
            if (!createoddities$sameCurveSet(createoddities$curveSourcesByChunk.get(chunk), newSources.get(chunk))) {
                changed.add(chunk);
            }
        }
        for (ChunkPos chunk : newSources.keySet()) {
            if (!createoddities$curveSourcesByChunk.containsKey(chunk)) {
                changed.add(chunk);
            }
        }
        createoddities$cachedVersion = version;
        createoddities$cachedDimension = level.dimension();
        createoddities$curveSourcesByChunk = newSources;
        if (changed.isEmpty()) {
            return;
        }
        List<CurveMesh> updated = new ArrayList<>();
        for (CurveMesh mesh : createoddities$cachedCurves) {
            if (changed.contains(mesh.chunk)) {
                try {
                    mesh.buffer.close();
                } catch (Throwable ignored) {
                }
            } else {
                updated.add(mesh);
            }
        }
        Set<BezierConnection> affected = new LinkedHashSet<>();
        for (ChunkPos chunk : changed) {
            affected.addAll(newSources.getOrDefault(chunk, Set.of()));
        }
        for (BezierConnection curve : affected) {
            updated.addAll(CurveMesh.bake(curve, level, changed));
        }
        createoddities$cachedCurves = updated;
    }

    private static boolean createoddities$sameCurveSet(Set<BezierConnection> first, Set<BezierConnection> second) {
        if (first == null || second == null) {
            return first == second;
        }
        if (first.size() != second.size()) {
            return false;
        }
        boolean[] matched = new boolean[second.size()];
        List<BezierConnection> secondList = new ArrayList<>(second);
        for (BezierConnection oldCurve : first) {
            boolean found = false;
            for (int i = 0; i < secondList.size(); i++) {
                if (matched[i]) {
                    continue;
                }
                BezierConnection newCurve = secondList.get(i);
                if (oldCurve.getMaterial() == newCurve.getMaterial()
                        && oldCurve.equalsSansMaterial(newCurve)) {
                    matched[i] = true;
                    found = true;
                    break;
                }
            }
            if (!found) {
                return false;
            }
        }
        return true;
    }

    /**
     * A whole-curve VBO. Geometry is stored relative to the curve's first
     * bePosition, so drawing only needs one translation to camera space.
     */
    private static final class CurveMesh {
        private final BlockPos origin;
        private final AABB bounds;
        private final ChunkPos chunk;
        private final TrackFarBatchBuilder.RawMesh raw;
        private final VertexBuffer buffer;

        private CurveMesh(BlockPos origin, AABB bounds, ChunkPos chunk,
                          TrackFarBatchBuilder.RawMesh raw, VertexBuffer buffer) {
            this.origin = origin;
            this.bounds = bounds;
            this.chunk = chunk;
            this.raw = raw;
            this.buffer = buffer;
        }

        private static Set<ChunkPos> collectChunks(BezierConnection curve) {
            BlockPos origin = curve.bePositions.getFirst();
            Set<ChunkPos> chunks = new LinkedHashSet<>();
            BezierConnection.SegmentAngles segments = curve.getBakedSegments();
            for (int i = 1; i < segments.length; i++) {
                chunks.add(new ChunkPos(segments.lightPosition[i].offset(origin)));
            }
            if (curve.hasGirder) {
                BezierConnection.GirderAngles girders = curve.getBakedGirders();
                for (int i = 1; i < girders.length; i++) {
                    chunks.add(new ChunkPos(girders.lightPosition[i].offset(origin)));
                }
            }
            return chunks;
        }

        private static List<CurveMesh> bake(BezierConnection curve, Level level, Set<ChunkPos> onlyChunks) {
            BlockPos origin = curve.bePositions.getFirst();
            BlockState air = Blocks.AIR.defaultBlockState();
            TrackMaterial.TrackModelHolder modelHolder = curve.getMaterial().getModelHolder();
            BezierConnection.SegmentAngles segments = curve.getBakedSegments();
            RenderType type = RenderType.cutoutMipped();
            List<CurveMesh> meshes = new ArrayList<>();

            Map<ChunkPos, List<Integer>> railGroups = new LinkedHashMap<>();
            for (int i = 1; i < segments.length; i++) {
                BlockPos world = segments.lightPosition[i].offset(origin);
                railGroups.computeIfAbsent(new ChunkPos(world), key -> new ArrayList<>()).add(i);
            }
            for (Map.Entry<ChunkPos, List<Integer>> group : railGroups.entrySet()) {
                if (onlyChunks != null && !onlyChunks.contains(group.getKey())) {
                    continue;
                }
                BufferBuilder builder = Tesselator.getInstance().begin(type.mode, type.format);
                PoseStack ms = new PoseStack();
                for (int i : group.getValue()) {
                    BlockPos lightPosition = segments.lightPosition[i].offset(origin);
                    int light = createoddities$light(level, lightPosition);
                    CachedBuffers.partial(modelHolder.tie(), air)
                            .disableDiffuse()
                            .mulPose(segments.tieTransform[i].pose())
                            .mulNormal(segments.tieTransform[i].normal())
                            .light(light)
                            .renderInto(ms, new StaticShadeVertexConsumer(builder));
                    for (boolean first : Iterate.trueAndFalse) {
                        PoseStack.Pose transform = segments.railTransforms[i].get(first);
                        CachedBuffers.partial(first ? modelHolder.leftSegment() : modelHolder.rightSegment(), air)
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
                VertexBuffer vertexBuffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
                vertexBuffer.bind();
                vertexBuffer.upload(mesh);
                VertexBuffer.unbind();
                meshes.add(new CurveMesh(origin,
                        groupBounds(origin, segments.lightPosition, group.getValue()),
                        group.getKey(), raw, vertexBuffer));
            }

            if (curve.hasGirder) {
                BezierConnection.GirderAngles girders = curve.getBakedGirders();
                Map<ChunkPos, List<Integer>> girderGroups = new LinkedHashMap<>();
                for (int i = 1; i < girders.length; i++) {
                    BlockPos world = girders.lightPosition[i].offset(origin);
                    girderGroups.computeIfAbsent(new ChunkPos(world), key -> new ArrayList<>()).add(i);
                }
                for (Map.Entry<ChunkPos, List<Integer>> group : girderGroups.entrySet()) {
                    if (onlyChunks != null && !onlyChunks.contains(group.getKey())) {
                        continue;
                    }
                    BufferBuilder builder = Tesselator.getInstance().begin(type.mode, type.format);
                    PoseStack ms = new PoseStack();
                    for (int i : group.getValue()) {
                        BlockPos lightPosition = girders.lightPosition[i].offset(origin);
                        int light = createoddities$light(level, lightPosition);
                        for (boolean first : Iterate.trueAndFalse) {
                            PoseStack.Pose beamTransform = girders.beams[i].get(first);
                            CachedBuffers.partial(GIRDER_SEGMENT_MIDDLE, air)
                                    .disableDiffuse()
                                    .mulPose(beamTransform.pose())
                                    .mulNormal(beamTransform.normal())
                                    .light(light)
                                    .renderInto(ms, new StaticShadeVertexConsumer(builder));
                            for (boolean top : Iterate.trueAndFalse) {
                                PoseStack.Pose beamCapTransform = girders.beamCaps[i].get(top).get(first);
                                CachedBuffers.partial(top ? GIRDER_SEGMENT_TOP : GIRDER_SEGMENT_BOTTOM, air)
                                        .disableDiffuse()
                                        .mulPose(beamCapTransform.pose())
                                        .mulNormal(beamCapTransform.normal())
                                        .light(light)
                                        .renderInto(ms, new StaticShadeVertexConsumer(builder));
                            }
                        }
                    }
                    MeshData mesh = builder.build();
                    if (mesh == null) {
                        continue;
                    }
                    TrackFarBatchBuilder.RawMesh raw = TrackFarBatchBuilder.capture(mesh);
                    VertexBuffer vertexBuffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
                    vertexBuffer.bind();
                    vertexBuffer.upload(mesh);
                    VertexBuffer.unbind();
                    meshes.add(new CurveMesh(origin,
                            groupBounds(origin, girders.lightPosition, group.getValue()),
                            group.getKey(), raw, vertexBuffer));
                }
            }
            return meshes;
        }

        private static AABB groupBounds(BlockPos origin, BlockPos[] positions, List<Integer> indices) {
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
    }

    private record FarBatch(ChunkPos region, List<CurveMesh> members, AABB bounds,
                            BlockPos origin, VertexBuffer buffer) {
    }
}
