package dev.createoddities.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.simibubi.create.AllPartialModels;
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
 * CurveRenderVisibility, so curves remain visible from any point along them
 * regardless of endpoint chunks or TrackRenderer's 192-block view distance.
 *
 * <p>Visibility is bounded by Distant Horizons' LOD range while the custom
 * renderer is active. Segments beyond that horizon are skipped; this is the
 * same horizon used by the static far-track models rather than the much
 * shorter vanilla chunk distance.</p>
 *
 * <p>This renderer never loads chunks.</p>
 */
public final class TrackGraphCurveRenderer {
    private static final Logger LOGGER = LoggerFactory.getLogger("Create Oddities");
    private static long createoddities$lastCullingLogMs;
    private static int createoddities$cachedVersion = Integer.MIN_VALUE;
    private static ResourceKey<Level> createoddities$cachedDimension;
    private static List<BezierConnection> createoddities$cachedCurves = List.of();

    private TrackGraphCurveRenderer() {
    }

    /**
     * Use DH's LOD horizon when installed so custom track geometry is not
     * truncated at the vanilla chunk render distance. A small margin keeps
     * tracks from disappearing just before DH's terrain fade.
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
        double maxDistance = getMaximumRenderDistance(mc);
        double maxDistanceSqr = maxDistance * maxDistance;

        PoseStack ms = event.getPoseStack();
        SuperRenderTypeBuffer buffer = DefaultSuperRenderTypeBuffer.getInstance();
        VertexConsumer vb = buffer.getBuffer(RenderType.cutoutMipped());
        boolean rendered = false;

        for (BezierConnection curve : createoddities$cachedCurves) {
            AABB bounds = curve.getBounds();
            if (bounds.inflate(2.0)
                    .distanceToSqr(cameraPos) > maxDistanceSqr) {
                continue;
            }

            BlockPos origin = curve.bePositions.getFirst();
            ms.pushPose();
            ms.translate(origin.getX() - cameraPos.x, origin.getY() - cameraPos.y,
                    origin.getZ() - cameraPos.z);
            int visibleSegments = renderSegmentsWithin(level, curve, ms, vb, cameraPos, maxDistanceSqr);
            rendered |= visibleSegments > 0;
            createoddities$logCulling(curve, visibleSegments);
            ms.popPose();
        }

        if (rendered) {
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            buffer.draw();
        }
    }

    public static int renderSegmentsWithin(Level level, BezierConnection curve, PoseStack ms,
                                           VertexConsumer vb, Vec3 cameraPos,
                                           double maxDistanceSqr) {
        BlockPos origin = curve.bePositions.getFirst();
        BlockState air = Blocks.AIR.defaultBlockState();
        TrackMaterial.TrackModelHolder modelHolder = curve.getMaterial()
                .getModelHolder();
        int visibleSegments = 0;

        BezierConnection.SegmentAngles segments = curve.getBakedSegments();
        for (int i = 1; i < segments.length; i++) {
            BlockPos lightPosition = segments.lightPosition[i].offset(origin);
            if (!createoddities$withinRange(lightPosition, cameraPos, maxDistanceSqr)) {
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

        if (curve.hasGirder) {
            BezierConnection.GirderAngles girders = curve.getBakedGirders();
            for (int i = 1; i < girders.length; i++) {
                BlockPos lightPosition = girders.lightPosition[i].offset(origin);
                if (!createoddities$withinRange(lightPosition, cameraPos, maxDistanceSqr)) {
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

    private static boolean createoddities$withinRange(BlockPos position, Vec3 cameraPos, double maxDistanceSqr) {
        double dx = position.getX() + 0.5 - cameraPos.x;
        double dy = position.getY() + 0.5 - cameraPos.y;
        double dz = position.getZ() + 0.5 - cameraPos.z;
        return dx * dx + dy * dy + dz * dz <= maxDistanceSqr;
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
        List<BezierConnection> curves = new ArrayList<>();
        for (TrackGraph graph : CreateClient.RAILWAYS.trackNetworks.values()) {
            graph.invalidateBounds();
            curves.addAll(graph.getBounds(level).beziers);
        }
        createoddities$cachedCurves = curves;
    }
}
