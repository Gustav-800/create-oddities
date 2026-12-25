package dev.createoddities.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.simibubi.create.CreateClient;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.track.BezierConnection;
import com.simibubi.create.content.trains.track.TrackRenderer;
import net.createmod.catnip.render.DefaultSuperRenderTypeBuffer;
import net.createmod.catnip.render.SuperRenderTypeBuffer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * Renders curves from the already-synced client track graph when both endpoint
 * chunks are unloaded. Create normally creates curve visuals from a
 * TrackBlockEntity at an endpoint; a player standing in the middle of a very
 * long curve can therefore see a working train on an invisible curve.
 *
 * <p>This fallback never loads chunks. It only draws curves whose primary and
 * secondary endpoints are both outside the client's loaded chunk cache.</p>
 */
public final class TrackGraphCurveRenderer {
    private static int createoddities$cachedVersion = Integer.MIN_VALUE;
    private static ResourceKey<Level> createoddities$cachedDimension;
    private static List<BezierConnection> createoddities$cachedCurves = List.of();

    private TrackGraphCurveRenderer() {
    }

    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) {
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
        int renderDistance = mc.options.getEffectiveRenderDistance();
        double maxDistance = Math.max(64.0, renderDistance * 16.0 + 64.0);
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
            if (createoddities$hasLoadedEndpoint(level, curve)) {
                continue;
            }

            BlockPos origin = curve.bePositions.getFirst();
            ms.pushPose();
            ms.translate(origin.getX() - cameraPos.x, origin.getY() - cameraPos.y,
                    origin.getZ() - cameraPos.z);
            TrackRenderer.renderBezierTurn(level, curve, ms, vb);
            ms.popPose();
            rendered = true;
        }

        if (rendered) {
            buffer.draw();
        }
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

    private static boolean createoddities$hasLoadedEndpoint(ClientLevel level, BezierConnection curve) {
        BlockPos first = curve.bePositions.getFirst();
        BlockPos second = curve.bePositions.getSecond();
        return level.getChunkSource()
                .getChunkNow(first.getX() >> 4, first.getZ() >> 4) != null
                || level.getChunkSource()
                        .getChunkNow(second.getX() >> 4, second.getZ() >> 4) != null;
    }
}
