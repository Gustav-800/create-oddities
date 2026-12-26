package dev.createoddities.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.simibubi.create.CreateClient;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.track.BezierConnection;
import com.simibubi.create.content.trains.track.TrackMaterial;
import net.createmod.catnip.data.Iterate;
import net.createmod.catnip.render.CachedBuffers;
import net.createmod.catnip.render.DefaultSuperRenderTypeBuffer;
import net.createmod.catnip.render.SuperRenderTypeBuffer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.fml.ModList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

import static com.simibubi.create.AllPartialModels.GIRDER_SEGMENT_BOTTOM;
import static com.simibubi.create.AllPartialModels.GIRDER_SEGMENT_MIDDLE;
import static com.simibubi.create.AllPartialModels.GIRDER_SEGMENT_TOP;

/**
 * Unified client renderer for placed Bezier curves, driven by the already
 * synced client track graph. Create's endpoint renderers are disabled through
 * CurveRenderVisibility while this renderer is active.
 *
 * <p>Visibility is bounded by Distant Horizons' LOD range and additionally
 * culled against the camera frustum. Segment light positions, bounds and baked
 * transforms are cached per graph version so the hot render path does not
 * rebuild them every frame. Sodium/Embeddium-compatible frustum culling is
 * used through the event's Frustum; Sodium's chunk pipeline cannot cull custom
 * geometry itself.</p>
 *
 * <p>This renderer never loads chunks.</p>
 */
public final class TrackGraphCurveRenderer {
    private static final Logger LOGGER = LoggerFactory.getLogger("Create Oddities");
    private static long createoddities$lastCullingLogMs;
    private static int createoddities$cachedVersion = Integer.MIN_VALUE;
    private static ResourceKey<Level> createoddities$cachedDimension;
    private static List<CurveData> createoddities$cachedCurves = List.of();

    private TrackGraphCurveRenderer() {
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
        if (createoddities$cachedCurves.isEmpty()) {
            return;
        }

        Camera camera = event.getCamera();
        Vec3 cameraPos = camera.getPosition();
        Frustum frustum = event.getFrustum();
        double maxDistance = getMaximumRenderDistance(mc);
        double maxDistanceSqr = maxDistance * maxDistance;

        PoseStack ms = event.getPoseStack();
        SuperRenderTypeBuffer buffer = DefaultSuperRenderTypeBuffer.getInstance();
        VertexConsumer vb = buffer.getBuffer(RenderType.cutoutMipped());
        boolean rendered = false;

        for (CurveData data : createoddities$cachedCurves) {
            if (data.bounds.distanceToSqr(cameraPos) > maxDistanceSqr) {
                continue;
            }
            if (frustum != null && !frustum.isVisible(data.bounds)) {
                continue;
            }

            BlockPos origin = data.curve.bePositions.getFirst();
            ms.pushPose();
            ms.translate(origin.getX() - cameraPos.x, origin.getY() - cameraPos.y,
                    origin.getZ() - cameraPos.z);
            int visibleSegments = renderSegmentsWithin(level, data, ms, vb, cameraPos,
                    maxDistanceSqr, frustum);
            rendered |= visibleSegments > 0;
            createoddities$logCulling(data.curve, visibleSegments);
            ms.popPose();
        }

        if (rendered) {
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            buffer.draw();
        }
    }

    public static int renderSegmentsWithin(Level level, CurveData data, PoseStack ms,
                                           VertexConsumer vb, Vec3 cameraPos,
                                           double maxDistanceSqr, Frustum frustum) {
        BezierConnection curve = data.curve;
        BlockState air = Blocks.AIR.defaultBlockState();
        TrackMaterial.TrackModelHolder modelHolder = curve.getMaterial()
                .getModelHolder();
        BezierConnection.SegmentAngles segments = data.segments;
        int visibleSegments = 0;

        for (int i = 1; i < segments.length; i++) {
            BlockPos lightPosition = data.segmentLights[i];
            if (!createoddities$visible(lightPosition, data.segmentBoxes[i], cameraPos,
                    maxDistanceSqr, frustum)) {
                continue;
            }
            int light = createoddities$light(level, lightPosition);
            CachedBuffers.partial(modelHolder.tie(), air)
                    .mulPose(segments.tieTransform[i].pose())
                    .mulNormal(segments.tieTransform[i].normal())
                    .light(light)
                    .renderInto(ms, vb);

            for (boolean first : Iterate.trueAndFalse) {
                PoseStack.Pose transform = segments.railTransforms[i].get(first);
                CachedBuffers.partial(first ? modelHolder.leftSegment() : modelHolder.rightSegment(), air)
                        .mulPose(transform.pose())
                        .mulNormal(transform.normal())
                        .light(light)
                        .renderInto(ms, vb);
            }
            visibleSegments++;
        }

        if (curve.hasGirder && data.girders != null) {
            BezierConnection.GirderAngles girders = data.girders;
            for (int i = 1; i < girders.length; i++) {
                BlockPos lightPosition = data.girderLights[i];
                if (!createoddities$visible(lightPosition, data.girderBoxes[i], cameraPos,
                        maxDistanceSqr, frustum)) {
                    continue;
                }
                int light = createoddities$light(level, lightPosition);
                for (boolean first : Iterate.trueAndFalse) {
                    PoseStack.Pose beamTransform = girders.beams[i].get(first);
                    CachedBuffers.partial(GIRDER_SEGMENT_MIDDLE, air)
                            .mulPose(beamTransform.pose())
                            .mulNormal(beamTransform.normal())
                            .light(light)
                            .renderInto(ms, vb);

                    for (boolean top : Iterate.trueAndFalse) {
                        PoseStack.Pose beamCapTransform = girders.beamCaps[i].get(top).get(first);
                        CachedBuffers.partial(top ? GIRDER_SEGMENT_TOP : GIRDER_SEGMENT_BOTTOM, air)
                                .mulPose(beamCapTransform.pose())
                                .mulNormal(beamCapTransform.normal())
                                .light(light)
                                .renderInto(ms, vb);
                    }
                }
                visibleSegments++;
            }
        }
        return visibleSegments;
    }

    private static boolean createoddities$visible(BlockPos position, AABB bounds, Vec3 cameraPos,
                                                  double maxDistanceSqr, Frustum frustum) {
        double dx = position.getX() + 0.5 - cameraPos.x;
        double dy = position.getY() + 0.5 - cameraPos.y;
        double dz = position.getZ() + 0.5 - cameraPos.z;
        if (dx * dx + dy * dy + dz * dz > maxDistanceSqr) {
            return false;
        }
        return frustum == null || frustum.isVisible(bounds);
    }

    private static int createoddities$light(Level level, BlockPos position) {
        if (level instanceof ClientLevel clientLevel
                && clientLevel.getChunkSource()
                        .getChunkNow(position.getX() >> 4, position.getZ() >> 4) == null) {
            return LightTexture.FULL_SKY;
        }
        return LevelRenderer.getLightColor(level, position);
    }

    private static void createoddities$logCulling(BezierConnection curve, int visibleSegments) {
        if (curve.getLength() < 512.0) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - createoddities$lastCullingLogMs < 5000L) {
            return;
        }
        createoddities$lastCullingLogMs = now;
        LOGGER.info("Track curve segments: length={} totalSegments={} renderedSegments={}",
                (long) curve.getLength(), curve.getSegmentCount(), visibleSegments);
    }

    private static void createoddities$refreshCache(ClientLevel level) {
        int version = CreateClient.RAILWAYS.version;
        if (version == createoddities$cachedVersion
                && level.dimension() == createoddities$cachedDimension) {
            return;
        }

        createoddities$cachedVersion = version;
        createoddities$cachedDimension = level.dimension();
        List<CurveData> curves = new ArrayList<>();
        for (TrackGraph graph : CreateClient.RAILWAYS.trackNetworks.values()) {
            graph.invalidateBounds();
            for (BezierConnection curve : graph.getBounds(level).beziers) {
                curves.add(CurveData.create(curve));
            }
        }
        createoddities$cachedCurves = curves;
    }

    /**
     * Precomputed per-curve data. The graph already owns the baked segment
     * transforms; this additionally caches world-space light positions,
     * frustum bounds and the curve bounds used by the hot render path.
     */
    public static final class CurveData {
        private final BezierConnection curve;
        private final AABB bounds;
        private final BezierConnection.SegmentAngles segments;
        private final BlockPos[] segmentLights;
        private final AABB[] segmentBoxes;
        private final BezierConnection.GirderAngles girders;
        private final BlockPos[] girderLights;
        private final AABB[] girderBoxes;

        private CurveData(BezierConnection curve, AABB bounds,
                          BezierConnection.SegmentAngles segments,
                          BlockPos[] segmentLights, AABB[] segmentBoxes,
                          BezierConnection.GirderAngles girders,
                          BlockPos[] girderLights, AABB[] girderBoxes) {
            this.curve = curve;
            this.bounds = bounds;
            this.segments = segments;
            this.segmentLights = segmentLights;
            this.segmentBoxes = segmentBoxes;
            this.girders = girders;
            this.girderLights = girderLights;
            this.girderBoxes = girderBoxes;
        }

        private static CurveData create(BezierConnection curve) {
            BlockPos origin = curve.bePositions.getFirst();
            BezierConnection.SegmentAngles segments = curve.getBakedSegments();
            BlockPos[] segmentLights = new BlockPos[segments.length];
            AABB[] segmentBoxes = new AABB[segments.length];
            for (int i = 1; i < segments.length; i++) {
                BlockPos light = segments.lightPosition[i].offset(origin);
                segmentLights[i] = light;
                segmentBoxes[i] = createoddities$box(light);
            }

            BezierConnection.GirderAngles girders = null;
            BlockPos[] girderLights = null;
            AABB[] girderBoxes = null;
            if (curve.hasGirder) {
                girders = curve.getBakedGirders();
                girderLights = new BlockPos[girders.length];
                girderBoxes = new AABB[girders.length];
                for (int i = 1; i < girders.length; i++) {
                    BlockPos light = girders.lightPosition[i].offset(origin);
                    girderLights[i] = light;
                    girderBoxes[i] = createoddities$box(light);
                }
            }
            return new CurveData(curve, curve.getBounds().inflate(2.0), segments,
                    segmentLights, segmentBoxes, girders, girderLights, girderBoxes);
        }

        private static AABB createoddities$box(BlockPos pos) {
            return new AABB(pos.getX() - 2.0, pos.getY() - 2.0, pos.getZ() - 2.0,
                    pos.getX() + 3.0, pos.getY() + 3.0, pos.getZ() + 3.0);
        }
    }
}
