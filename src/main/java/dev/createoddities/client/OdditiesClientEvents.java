package dev.createoddities.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.simibubi.create.AllTags;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackBlockOutline;
import dev.createoddities.CreateOddities;
import dev.createoddities.content.fence.FenceEncasedShaftRenderer;
import dev.createoddities.content.fence.OdditiesBlocks;
import dev.createoddities.content.track.LongTrainTrackBlock;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.Vec3;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RenderHighlightEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.event.level.ChunkEvent;

@EventBusSubscriber(modid = CreateOddities.MODID, value = Dist.CLIENT)
public final class OdditiesClientEvents {
    private OdditiesClientEvents() {
    }

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            ItemBlockRenderTypes.setRenderLayer(OdditiesBlocks.LONG_TRAIN_TRACK.get(),
                    RenderType.cutoutMipped());
            // Resolve the class referenced by TrainMapLongTrackMixin during
            // normal startup. Otherwise a jar replaced while the game is
            // running can make the first map open fail Mixin attachment with
            // ClassNotFoundException.
            try {
                Class.forName("dev.createoddities.client.TrainMapLongTrackRenderer", false,
                        OdditiesClientEvents.class.getClassLoader());
            } catch (Throwable ignored) {
                // Keep startup alive; the map mixin reports the real issue.
            }
            if (ModList.get().isLoaded("distanthorizons")) {
                DistantHorizonsTrackHook.register();
                try {
                    DistantHorizonsTrackLod.syncNativeTrackExclusion();
                } catch (Throwable ignored) {
                    // DH may not have initialised its config yet; the client tick retries this.
                }
            }
        });
    }

    @SubscribeEvent
    public static void renderLongTrackOutline(RenderHighlightEvent.Block event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return;
        }
        BlockPos pos = event.getTarget()
                .getBlockPos();
        BlockState state = mc.level.getBlockState(pos);
        if (!(state.getBlock() instanceof LongTrainTrackBlock)) {
            return;
        }

        event.setCanceled(true);
        VertexConsumer vb = event.getMultiBufferSource()
                .getBuffer(RenderType.lines());
        Vec3 camPos = event.getCamera()
                .getPosition();
        PoseStack ms = event.getPoseStack();
        boolean holdingTrack = AllTags.AllBlockTags.TRACKS.matches(mc.player.getMainHandItem());

        ms.pushPose();
        ms.translate(pos.getX() - camPos.x, pos.getY() - camPos.y, pos.getZ() - camPos.z);
        ms.translate(0.5, 0.0, 0.5);
        ms.mulPose(Axis.YP.rotation(LongTrainTrackBlock.getOutlineRotation(state)));
        ms.translate(-0.5, 0.0, -0.5);
        TrackBlockOutline.renderShape(LongTrainTrackBlock.getOutlineShape(), ms, vb,
                holdingTrack ? Boolean.TRUE : null);
        ms.popPose();
    }

    @SubscribeEvent
    public static void renderTrackGraphCurves(RenderLevelStageEvent event) {
        TrackGraphCurveRenderer.render(event);
        TrackGraphStraightRenderer.render(event);
        FarTrainRenderer.renderNear(event);
    }

    @SubscribeEvent
    public static void onModelsBaked(ModelEvent.BakingCompleted event) {
        TrackGraphCurveRenderer.invalidateGeometry();
        TrackGraphStraightRenderer.invalidateGeometry();
    }

    @SubscribeEvent
    public static void onChunkLoad(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ClientLevel)
                || !DistantHorizonsTrackLod.isFarRenderingEnabled()) {
            return;
        }
        boolean relevant = false;
        for (LevelChunkSection section : event.getChunk().getSections()) {
            if (!section.hasOnlyAir() && section.maybeHas(state ->
                    state.getBlock() instanceof TrackBlock || state.getLightEmission() > 0)) {
                relevant = true;
                break;
            }
        }
        if (relevant) {
            TrackLightingEvents.requestChunkLoadRebuild(event.getChunk().getPos());
        }
    }

    private static boolean createoddities$lastTrackSuppressionActive;
    private static Boolean createoddities$lastSentWantsSync;
    private static Object createoddities$lastSyncConnection;
    private static Object createoddities$lastClientLevel;

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        // World switch / new world / leaving the world: never reuse the previous
        // client-level's far-track geometry (same dimension + same graph version
        // can occur in a new world) and drop far-train state.
        if (mc.level != createoddities$lastClientLevel) {
            createoddities$lastClientLevel = mc.level;
            TrackGraphCurveRenderer.invalidateGeometry();
            TrackGraphStraightRenderer.invalidateGeometry();
            FarTrainRenderer.clear();
            dev.createoddities.network.FarTrainState.clear();
        }
        boolean farRenderingActive = DistantHorizonsTrackLod.isFarRenderingEnabled();
        if (farRenderingActive) {
            TrackLightingEvents.tickDelayed();
        } else {
            TrackLightingEvents.clearPending();
        }
        // Always tick restore: queued Flywheel re-adds must finish even after
        // the far-rendering system is switched off.
        FarTrainRenderer.tickVisualRestore();
        TrackRenderSuppression.setFarActive(farRenderingActive);
        if (farRenderingActive != createoddities$lastTrackSuppressionActive) {
            createoddities$lastTrackSuppressionActive = farRenderingActive;
            FarTrainRenderer.releaseSuppressedVisuals();
            if (farRenderingActive) {
                // Tracks may have been laid while this feature was disabled;
                // Create's version or chunk events are not guaranteed to make
                // our cache aware of the re-enable transition.
                TrackGraphCurveRenderer.invalidateGeometry();
                TrackGraphStraightRenderer.invalidateGeometry();
            }
            if (mc.levelRenderer != null) {
                mc.levelRenderer.allChanged();
            }
        }
        // In singleplayer the integrated server stops ticking while the game
        // is paused, so no far-train snapshots are sent. Keep the last
        // snapshot renderable during the pause (and briefly after resuming).
        long nowNanos = System.nanoTime();
        if (mc.isPaused()) {
            dev.createoddities.network.FarTrainState.holdFreshUntil(
                    nowNanos + dev.createoddities.network.FarTrainState.SNAPSHOT_TIMEOUT_NANOS);
        }
        if (!farRenderingActive || mc.level == null) {
            dev.createoddities.network.FarTrainState.clear();
        } else {
            dev.createoddities.network.FarTrainState.expireIfStale(nowNanos);
        }
        // Tell the server whether this client wants far-train snapshots. When
        // this client's switch is off the server stops sending snapshots to
        // it, while other clients keep receiving them.
        if (mc.player != null) {
            boolean wantsSync = dev.createoddities.config.OdditiesConfig.isFarTrainRenderingEnabled();
            Object connection = mc.player.connection;
            if (connection != createoddities$lastSyncConnection
                    || createoddities$lastSentWantsSync == null
                    || createoddities$lastSentWantsSync.booleanValue() != wantsSync) {
                createoddities$lastSyncConnection = connection;
                createoddities$lastSentWantsSync = Boolean.valueOf(wantsSync);
                try {
                    net.neoforged.neoforge.network.PacketDistributor.sendToServer(
                            new dev.createoddities.network.FarTrainSubscription(wantsSync));
                } catch (Throwable ignored) {
                }
            }
            if (!wantsSync) {
                dev.createoddities.network.FarTrainState.clear();
            }
        } else {
            createoddities$lastSyncConnection = null;
            createoddities$lastSentWantsSync = null;
        }
        if (ModList.get().isLoaded("distanthorizons")) {
            DistantHorizonsTrackHook.register();
            try {
                DistantHorizonsTrackLod.syncNativeTrackExclusion();
            } catch (Throwable ignored) {
                // A missing/incompatible DH API must never prevent the rest of the client from running.
            }
        }
    }

    @SubscribeEvent
    public static void registerGuiLayers(RegisterGuiLayersEvent event) {
        event.registerAbove(VanillaGuiLayers.HOTBAR,
                ResourceLocation.fromNamespaceAndPath(CreateOddities.MODID, "track_preview_info"),
                TrackPlacementInfoOverlay.INSTANCE);
    }

    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(OdditiesBlocks.FENCE_ENCASED_SHAFT_BE.get(),
                FenceEncasedShaftRenderer::new);
    }
}
