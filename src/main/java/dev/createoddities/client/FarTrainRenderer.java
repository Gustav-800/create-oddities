package dev.createoddities.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.seibel.distanthorizons.api.DhApi;
import com.simibubi.create.AllBogeyStyles;
import com.simibubi.create.AllPartialModels;
import com.simibubi.create.CreateClient;
import com.simibubi.create.content.trains.bogey.AbstractBogeyBlock;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.contraptions.render.ClientContraption;
import com.simibubi.create.content.contraptions.render.ContraptionEntityRenderer;
import com.simibubi.create.content.trains.bogey.BogeySizes;
import com.simibubi.create.content.trains.bogey.BogeyStyle;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageBogey;
import com.simibubi.create.content.trains.entity.CarriageContraption;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntityRenderer;
import com.simibubi.create.content.trains.entity.Train;
import dev.createoddities.network.FarTrainState;
import dev.createoddities.network.FarTrainSync;
import dev.engine_room.flywheel.api.visualization.VisualizationManager;
import net.createmod.catnip.render.CachedBuffers;
import net.createmod.catnip.render.SuperByteBuffer;
import net.createmod.catnip.animation.AnimationTickHolder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.item.DyeColor;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Prototype far-carriage renderer. It never creates a real world entity:
 * a CarriageContraptionEntity is constructed as a pure client-side model
 * carrier, and Create's own full blockstate buffer pipeline builds the mesh.
 */
public final class FarTrainRenderer {
    private static final Logger LOGGER = LoggerFactory.getLogger("Create Oddities");
    private static final Map<CarriageKey, CachedCarriage> CACHE = new HashMap<>();
    private static final Map<UUID, CarriageContraptionEntity> SUPPRESSED_VISUALS = new HashMap<>();
    private static final Map<UUID, RestorePending> RESTORE_PENDING = new HashMap<>();

    private record RestorePending(CarriageContraptionEntity entity, int remaining) {
    }
    private static boolean loggedFailure;
    private static long lastDiagMs;
    private static final Map<CarriageKey, Long> ACTOR_DIAG_LAST = new HashMap<>();
    private static final Map<CarriageKey, Long> SMOKE_DIAG_LAST = new HashMap<>();
    private static final Map<UUID, Long> REAL_SMOKE_CANCEL_DIAG_LAST = new HashMap<>();
    private static long lastSmokeRenderDiagMs;
    // Temporary occlusion-investigation switches. Default path is unchanged.
    //   -Dcreateoddities.smoke.diag.nodepth=true -> draw far smoke with depth test ALWAYS
    //   -Dcreateoddities.smoke.diag.lequal=true  -> draw far smoke with LEQUAL instead of GEQUAL
    private static final boolean SMOKE_DIAG_NODEPTH = Boolean.getBoolean("createoddities.smoke.diag.nodepth");
    private static final boolean SMOKE_DIAG_LEQUAL = Boolean.getBoolean("createoddities.smoke.diag.lequal");
    // Write a depth-only footprint for far smoke after the colour pass. DH's
    // apply/fog shaders consider a pixel "drawn" only when its depth is
    // non-zero (reverse-Z), and DH clouds / buckets depth-test against it.
    // Purely colour-blended smoke leaves the depth at the sky value (0), so
    // DH post-processing drops the smoke colour. A second depth-only pass with
    // the same billboard geometry gives the smoke a proper footprint without
    // making particles occlude each other during the colour pass.
    // Disable with -Dcreateoddities.smoke.depthfootprint=false.
    private static final boolean SMOKE_DEPTH_FOOTPRINT =
            !"false".equalsIgnoreCase(System.getProperty("createoddities.smoke.depthfootprint", "true"));
    // Reused per-frame collection buffers for smoke rendering (render thread only).
    private static final List<FarSmokePuff> NEAR_SMOKE_PUFFS = new ArrayList<>();
    private static final List<FarSmokePuff> FAR_SMOKE_PUFFS = new ArrayList<>();
    private static final ThreadLocal<Boolean> FORCING_DUMMY_ACTORS = ThreadLocal.withInitial(() -> false);
    private static final ThreadLocal<Boolean> IN_ACTOR_RENDERING = ThreadLocal.withInitial(() -> false);
    private static net.minecraft.resources.ResourceLocation activeDimension;

    private FarTrainRenderer() {
    }

    private record CarriageKey(UUID trainId, int carriageIndex) {
    }

    // Empirically measured from client diagnostics: the native carriage entity
    // is interpolated/tracked ~0.16-0.21 s behind the server anchor target.
    // Delay our snapshot-driven far pose by the same wall-clock amount so a
    // near/far takeover does not jump backwards visually.
    private static final long NATIVE_LAG_NANOS = 200_000_000L;

    private static final int READINESS_FAR = 0;
    private static final int READINESS_NEAR = 1;
    private static final int READINESS_MIXED = 2;

    private static final class CachedCarriage {
        final int structureHash;
        final CarriageModel model;
        PoseState pose;
        int readiness;
        long readinessCheckedNanos;
        final Map<BlockPos, FarSmokeEmitter> farSmokeEmitters = new HashMap<>();
        final List<FarSmokePuff> farSmokePuffs = new ArrayList<>();

        CachedCarriage(int structureHash, CarriageModel model, PoseState pose) {
            this.structureHash = structureHash;
            this.model = model;
            this.pose = pose;
        }
    }

    private static final class PoseSample {
        final Vec3 position;
        final float yaw;
        final float pitch;

        PoseSample(Vec3 position, float yaw, float pitch) {
            this.position = position;
            this.yaw = yaw;
            this.pitch = pitch;
        }
    }

    private static final class PoseState {
        private static final int MAX_SAMPLES = 32;
        private final long[] times = new long[MAX_SAMPLES];
        private final Vec3[] positions = new Vec3[MAX_SAMPLES];
        private final float[] yaws = new float[MAX_SAMPLES];
        private final float[] pitches = new float[MAX_SAMPLES];
        private int count;

        PoseState(FarTrainSync.CarriageSnapshot view, long now) {
            add(now, view.position(), view.yaw(), view.pitch());
        }

        void update(FarTrainSync.CarriageSnapshot view, long now) {
            if (count > 0) {
                int last = count - 1;
                if (view.position().distanceToSqr(positions[last]) < 1.0E-7
                        && Math.abs(Math.toRadians(Mth.wrapDegrees(view.yaw() - yaws[last]))) < 1.0E-4
                        && Math.abs(view.pitch() - pitches[last]) < 1.0E-3) {
                    return;
                }
            }
            add(now, view.position(), view.yaw(), view.pitch());
        }

        private void add(long time, Vec3 position, float yaw, float pitch) {
            if (count == MAX_SAMPLES) {
                System.arraycopy(times, 1, times, 0, MAX_SAMPLES - 1);
                System.arraycopy(positions, 1, positions, 0, MAX_SAMPLES - 1);
                System.arraycopy(yaws, 1, yaws, 0, MAX_SAMPLES - 1);
                System.arraycopy(pitches, 1, pitches, 0, MAX_SAMPLES - 1);
                count--;
            }
            times[count] = time;
            positions[count] = position;
            yaws[count] = yaw;
            pitches[count] = pitch;
            count++;
        }

        private PoseSample at(int index) {
            return new PoseSample(positions[index], yaws[index], pitches[index]);
        }

        PoseSample sample(long now) {
            if (count == 0) {
                return new PoseSample(Vec3.ZERO, 0.0F, 0.0F);
            }
            long renderTime = now - NATIVE_LAG_NANOS;
            if (count == 1 || renderTime <= times[0]) {
                return at(0);
            }
            if (renderTime >= times[count - 1]) {
                return at(count - 1);
            }
            int i = 0;
            while (i + 1 < count && times[i + 1] < renderTime) {
                i++;
            }
            long span = times[i + 1] - times[i];
            float progress = span <= 0L ? 1.0F : (float) (renderTime - times[i]) / span;
            Vec3 position = positions[i].lerp(positions[i + 1], progress);
            float yaw = Mth.wrapDegrees(yaws[i] + (float) Mth.wrapDegrees(yaws[i + 1] - yaws[i]) * progress);
            float pitch = pitches[i] + (pitches[i + 1] - pitches[i]) * progress;
            return new PoseSample(position, yaw, pitch);
        }
    }

    private record VisibleCarriage(FarTrainSync.CarriageSnapshot view, CachedCarriage cached, PoseSample pose) {
    }

    private static final class CarriageModel {
        final CarriageContraptionEntity carrier;
        final int bogeySpacing;
        final double radiusXZ;
        final double minYOffset;
        final double maxYOffset;
        final List<Layer> layers = new ArrayList<>();
        final List<BogeyModel> bogeys = new ArrayList<>();

        CarriageModel(CarriageContraptionEntity carrier, int bogeySpacing,
                      double radiusXZ, double minYOffset, double maxYOffset) {
            this.carrier = carrier;
            this.bogeySpacing = bogeySpacing;
            this.radiusXZ = radiusXZ;
            this.minYOffset = minYOffset;
            this.maxYOffset = maxYOffset;
        }

        void close() {
            closeLayers(layers);
            for (BogeyModel bogey : bogeys) {
                closeLayers(bogey.layers);
            }
            bogeys.clear();
        }
    }

    private static final class BogeyModel {
        private static final int MAX_SAMPLES = 32;
        final CarriageBogey bogey;
        final int index;
        final List<Layer> layers;
        private final long[] times = new long[MAX_SAMPLES];
        private final float[] yaws = new float[MAX_SAMPLES];
        private final float[] pitches = new float[MAX_SAMPLES];
        private final float[] wheels = new float[MAX_SAMPLES];
        private int count;
        private float bakedWheelAngle = 0.0F;
        private float currentWheelAngle = 0.0F;
        // Far bogey wheel VBO rebuilds are throttled to the 20 Hz server angle
        // sample rate. At 160+ blocks the 0.05-degree rebuild threshold was
        // re-baking the entire bogey mesh (multiple draw layers + GL buffers)
        // on almost every render pass, including both duplicate DH passes.
        // Rendering the same geometry at up to 20 Hz removes that churn while
        // remaining identical to the angle sample cadence the far pose uses.
        private long lastWheelRebuildNanos;

        BogeyModel(CarriageBogey bogey, int index, FarTrainSync.BogeySnapshot state, List<Layer> layers, long now) {
            this.bogey = bogey;
            this.index = index;
            this.layers = layers;
            add(now, state.yaw(), state.pitch(), state.wheelAngle());
            this.currentWheelAngle = state.wheelAngle();
        }

        void update(FarTrainSync.BogeySnapshot state, long now) {
            if (count > 0) {
                int last = count - 1;
                if (Math.abs(Math.toRadians(Mth.wrapDegrees(state.yaw() - yaws[last]))) < 1.0E-4
                        && Math.abs(state.pitch() - pitches[last]) < 1.0E-3
                        && Math.abs(Mth.wrapDegrees(state.wheelAngle() - wheels[last])) < 0.01F) {
                    return;
                }
            }
            add(now, state.yaw(), state.pitch(), state.wheelAngle());
        }

        private void add(long time, float yaw, float pitch, float wheel) {
            if (count == MAX_SAMPLES) {
                System.arraycopy(times, 1, times, 0, MAX_SAMPLES - 1);
                System.arraycopy(yaws, 1, yaws, 0, MAX_SAMPLES - 1);
                System.arraycopy(pitches, 1, pitches, 0, MAX_SAMPLES - 1);
                System.arraycopy(wheels, 1, wheels, 0, MAX_SAMPLES - 1);
                count--;
            }
            times[count] = time;
            yaws[count] = yaw;
            pitches[count] = pitch;
            wheels[count] = wheel;
            count++;
        }

        void applyAngles(long now) {
            if (count == 0) {
                return;
            }
            long renderTime = now - NATIVE_LAG_NANOS;
            float yaw;
            float pitch;
            float wheel;
            if (count == 1 || renderTime <= times[0]) {
                yaw = yaws[0]; pitch = pitches[0]; wheel = wheels[0];
            } else if (renderTime >= times[count - 1]) {
                int last = count - 1;
                yaw = yaws[last]; pitch = pitches[last]; wheel = wheels[last];
            } else {
                int i = 0;
                while (i + 1 < count && times[i + 1] < renderTime) {
                    i++;
                }
                long span = times[i + 1] - times[i];
                float progress = span <= 0L ? 1.0F : (float) (renderTime - times[i]) / span;
                yaw = Mth.wrapDegrees(yaws[i] + (float) Mth.wrapDegrees(yaws[i + 1] - yaws[i]) * progress);
                pitch = pitches[i] + (pitches[i + 1] - pitches[i]) * progress;
                wheel = Mth.wrapDegrees(wheels[i] + Mth.wrapDegrees(wheels[i + 1] - wheels[i]) * progress);
            }
            currentWheelAngle = wheel;
            if (bogey instanceof BogeyAngles angles) {
                angles.createoddities$getYaw().setValue(yaw);
                angles.createoddities$getPitch().setValue(pitch);
                angles.createoddities$getWheelAngle().setValue(wheel);
            }
        }

        void rebuildWheelLayersIfNeeded(ClientLevel level, FarTrainSync.CarriageSnapshot view, int light) {
            long profStart = System.nanoTime();
            if (Math.abs(Mth.wrapDegrees(currentWheelAngle - bakedWheelAngle)) < 0.05F) {
                FarTrainProfiler.record(FarTrainProfiler.WHEEL_CHECK, System.nanoTime() - profStart);
                return;
            }
            long wheelNow = System.nanoTime();
            if (wheelNow - lastWheelRebuildNanos < 50_000_000L) {
                FarTrainProfiler.record(FarTrainProfiler.WHEEL_CHECK, System.nanoTime() - profStart);
                return;
            }
            lastWheelRebuildNanos = wheelNow;
            try {
                CaptureSource capture = new CaptureSource();
                PoseStack poseStack = new PoseStack();
                bogey.getStyle().render(bogey.getSize(), 1.0F, poseStack, capture, light,
                        OverlayTexture.NO_OVERLAY, currentWheelAngle, bogey.bogeyData, bogey.isUpsideDown());
                List<Layer> fresh = capture.finish();
                if (!fresh.isEmpty()) {
                    closeLayers(layers);
                    layers.addAll(fresh);
                    bakedWheelAngle = currentWheelAngle;
                } else {
                    closeLayers(fresh);
                }
            } catch (Throwable throwable) {
                if (!loggedFailure) {
                    loggedFailure = true;
                    LOGGER.warn("Could not rebuild far carriage bogey wheel layers: {}", throwable.toString());
                }
            }
            FarTrainProfiler.record(FarTrainProfiler.WHEEL_REBUILD, System.nanoTime() - profStart);
        }
    }

    private static void closeLayers(List<Layer> layers) {
        for (Layer layer : layers) {
            try {
                layer.buffer.close();
            } catch (Throwable ignored) {
            }
        }
        layers.clear();
    }

    private record Layer(RenderType type, VertexBuffer buffer) {
    }

    public static void clear() {
        for (CachedCarriage cached : CACHE.values()) {
            cached.model.close();
        }
        CACHE.clear();
        activeDimension = null;
        releaseSuppressedVisuals();
    }

    public static boolean isLiveEntitySuppressed(CarriageContraptionEntity entity) {
        return SUPPRESSED_VISUALS.containsKey(entity.getUUID());
    }

    public static boolean shouldCancelNativeRenderer(CarriageContraptionEntity entity) {
        // Whenever our far model owns a carriage, the native entity renderer is
        // canceled completely. Its actors are rendered separately on the far
        // model's dummy carrier at the delayed far pose, so they work even when
        // the real client entity has frozen far outside tracked range.
        return isLiveEntitySuppressed(entity);
    }

    public static void releaseSuppressedVisuals() {
        if (!SUPPRESSED_VISUALS.isEmpty()) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level != null) {
                for (CarriageContraptionEntity entity : SUPPRESSED_VISUALS.values()) {
                    addFlywheelVisual(mc.level, entity);
                    RESTORE_PENDING.put(entity.getUUID(), new RestorePending(entity, 80));
                    LOGGER.info("[FarTrainDiag][visual] release-restore uuid={} {}", entity.getUUID(), flywheelState(mc.level, entity));
                }
            }
            SUPPRESSED_VISUALS.clear();
        }
    }

    /** Retry Flywheel re-adds after queued removals have drained. Called every client tick. */
    public static void tickVisualRestore() {
        if (RESTORE_PENDING.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            RESTORE_PENDING.clear();
            return;
        }
        Iterator<Map.Entry<UUID, RestorePending>> iterator = RESTORE_PENDING.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, RestorePending> entry = iterator.next();
            RestorePending pending = entry.getValue();
            CarriageContraptionEntity entity = pending.entity();
            if (entity.isRemoved() || pending.remaining() <= 0) {
                iterator.remove();
                continue;
            }
            if (pending.remaining() == 80 || pending.remaining() % 10 == 0) {
                LOGGER.info("[FarTrainDiag][visual] retry-before uuid={} remaining={} {}", entry.getKey(),
                        pending.remaining(), flywheelState(mc.level, entity));
            }
            addFlywheelVisual(mc.level, entity);
            entry.setValue(new RestorePending(entity, pending.remaining() - 1));
            if (pending.remaining() == 80 || pending.remaining() % 10 == 0) {
                LOGGER.info("[FarTrainDiag][visual] retry-after uuid={} remaining={} {}", entry.getKey(),
                        pending.remaining(), flywheelState(mc.level, entity));
            }
        }
    }

    private static String flywheelState(ClientLevel level, CarriageContraptionEntity entity) {
        try {
            Object manager = VisualizationManager.get(level).entities();
            Object storage = manager.getClass().getMethod("getStorage").invoke(manager);
            java.lang.reflect.Field visualsField = storage.getClass().getSuperclass().getDeclaredField("visuals");
            visualsField.setAccessible(true);
            Object visuals = visualsField.get(storage);
            if (visuals instanceof Map<?, ?> map) {
                return "stored=" + map.containsKey(entity) + " total=" + map.size()
                        + " alive=" + entity.isAlive() + " removed=" + entity.isRemoved()
                        + " level=" + (entity.level() != null);
            }
        } catch (Throwable throwable) {
            return "stateError=" + throwable;
        }
        return "stateUnknown";
    }

    private static void addFlywheelVisual(ClientLevel level, CarriageContraptionEntity entity) {
        try {
            if (VisualizationManager.supportsVisualization(level)) {
                VisualizationManager.get(level).entities().queueAdd(entity);
            }
        } catch (Throwable throwable) {
            if (!loggedFailure) {
                loggedFailure = true;
                LOGGER.warn("[FarTrainDiag][visual] queueAdd failed", throwable);
            }
        }
    }

    private static void removeFlywheelVisual(ClientLevel level, CarriageContraptionEntity entity) {
        try {
            if (VisualizationManager.supportsVisualization(level)) {
                VisualizationManager.get(level).entities().queueRemove(entity);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void updateLiveSuppression(ClientLevel level, FarTrainSync snapshot,
                                              Vec3 cameraPos, double maxDistanceSqr,
                                              double takeoverDistanceSqr, boolean farPass) {
        Set<UUID> wanted = new HashSet<>();
        for (FarTrainSync.CarriageSnapshot view : snapshot.carriages()) {
            CarriageContraptionEntity entity = liveEntity(view);
            if (entity == null) {
                continue;
            }
            CarriageKey key = new CarriageKey(view.trainId(), view.carriageIndex());
            CachedCarriage cached = CACHE.get(key);
            double distanceSqr = view.position().distanceToSqr(cameraPos);
            // Only suppress the native visual when the far VBO owns this
            // carriage and is inside the takeover distance.
            if (cached != null && distanceSqr >= takeoverDistanceSqr && distanceSqr <= maxDistanceSqr) {
                wanted.add(entity.getUUID());
            }
        }
        if (!SUPPRESSED_VISUALS.isEmpty()) {
            Iterator<Map.Entry<UUID, CarriageContraptionEntity>> iterator = SUPPRESSED_VISUALS.entrySet().iterator();
            while (iterator.hasNext()) {
                Map.Entry<UUID, CarriageContraptionEntity> entry = iterator.next();
                if (!wanted.contains(entry.getKey())) {
                    addFlywheelVisual(level, entry.getValue());
                    RESTORE_PENDING.put(entry.getKey(), new RestorePending(entry.getValue(), 80));
                    LOGGER.info("[FarTrainDiag][visual] schedule-restore uuid={} {}", entry.getKey(), flywheelState(level, entry.getValue()));
                    iterator.remove();
                }
            }
        }
        if (!wanted.isEmpty()) {
            for (FarTrainSync.CarriageSnapshot view : snapshot.carriages()) {
                CarriageContraptionEntity entity = liveEntity(view);
                if (entity != null && wanted.contains(entity.getUUID())) {
                    if (RESTORE_PENDING.remove(entity.getUUID()) != null) {
                        LOGGER.info("[FarTrainDiag][visual] re-suppress uuid={} {}", entity.getUUID(), flywheelState(level, entity));
                    }
                    // Re-issue the removal every frame. Flywheel processes the
                    // transaction asynchronously, and it may create/recreate a
                    // CarriageContraptionVisual after our first removal (for
                    // example while crossing chunk/entity load boundaries).
                    // A one-shot removal can silently miss that visual and let
                    // the native model reappear beside the far model.
                    CarriageContraptionEntity previous = SUPPRESSED_VISUALS.put(entity.getUUID(), entity);
                    boolean firstSuppress = previous == null;
                    removeFlywheelVisual(level, entity);
                    if (firstSuppress) {
                        LOGGER.info("[FarTrainDiag][visual] suppress uuid={} {}", entity.getUUID(), flywheelState(level, entity));
                    }
                }
            }
        }
    }

    private static CarriageContraptionEntity liveEntity(FarTrainSync.CarriageSnapshot view) {
        try {
            Train train = CreateClient.RAILWAYS.trains.get(view.trainId());
            if (train == null || view.carriageIndex() >= train.carriages.size()) {
                return null;
            }
            Carriage carriage = train.carriages.get(view.carriageIndex());
            return carriage.anyAvailableEntity();
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static void renderDeferred(Matrix4f baseModelView, Matrix4f projection,
                                      Vec3 cameraPos, Matrix4f clipFromWorld) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.player == null) {
            return;
        }
        long profStart = System.nanoTime();
        renderCommon(mc, level, baseModelView, projection, cameraPos, clipFromWorld, true);
        FarTrainProfiler.record(FarTrainProfiler.FAR_TOTAL, System.nanoTime() - profStart);
    }

    public static void renderNear(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRIPWIRE_BLOCKS) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.player == null) {
            return;
        }
        long profStart = System.nanoTime();
        Matrix4f baseModelView = new Matrix4f(event.getModelViewMatrix());
        Matrix4f projection = event.getProjectionMatrix();
        Vec3 cameraPos = event.getCamera().getPosition();
        Matrix4f clipFromWorld = FarTrackCuller.clipFromWorld(projection, baseModelView,
                cameraPos.x, cameraPos.y, cameraPos.z);
        renderCommon(mc, level, baseModelView, projection, cameraPos, clipFromWorld, false);
        FarTrainProfiler.record(FarTrainProfiler.NEAR_TOTAL, System.nanoTime() - profStart);
    }


    private static void renderCommon(Minecraft mc, ClientLevel level, Matrix4f baseModelView,
                                     Matrix4f projection, Vec3 cameraPos, Matrix4f clipFromWorld,
                                     boolean farPass) {
        if (!net.neoforged.fml.ModList.get().isLoaded("distanthorizons")
                || !DistantHorizonsTrackLod.isFarRenderingEnabled()) {
            releaseSuppressedVisuals();
            return;
        }
        FarTrainSync snapshot = FarTrainState.current();
        if (snapshot == null || !snapshot.dimension().equals(level.dimension().location())) {
            if (!CACHE.isEmpty()) {
                clear();
            }
            return;
        }
        if (!snapshot.dimension().equals(activeDimension)) {
            clear();
            activeDimension = snapshot.dimension();
        }

        long now = System.nanoTime();
        long diagNowMs = System.currentTimeMillis();
        boolean diag = diagNowMs - lastDiagMs >= 1000L;
        if (diag) {
            lastDiagMs = diagNowMs;
        }
        long profSnapshot = System.nanoTime();
        Set<CarriageKey> present = new HashSet<>();
        for (FarTrainSync.CarriageSnapshot view : snapshot.carriages()) {
            CarriageKey key = new CarriageKey(view.trainId(), view.carriageIndex());
            present.add(key);
            CachedCarriage cached = CACHE.get(key);
            if (cached == null || cached.structureHash != view.structureHash()) {
                if (cached != null) {
                    cached.model.close();
                }
                try {
                    CarriageModel model = buildModel(level, view);
                    if (model == null) {
                        CACHE.remove(key);
                        continue;
                    }
                    cached = new CachedCarriage(view.structureHash(), model, new PoseState(view, now));
                    CACHE.put(key, cached);
                } catch (Throwable throwable) {
                    if (!loggedFailure) {
                        loggedFailure = true;
                        LOGGER.warn("Could not build far carriage prototype model: {}", throwable.toString());
                    }
                    CACHE.remove(key);
                    continue;
                }
            }
            cached.pose.update(view, now);
            for (BogeyModel modelBogey : cached.model.bogeys) {
                if (modelBogey.index < view.bogeys().size()) {
                    modelBogey.update(view.bogeys().get(modelBogey.index), now);
                }
            }
            if (cached.readinessCheckedNanos == 0L
                    || now - cached.readinessCheckedNanos >= 100_000_000L) {
                PoseSample readinessPose = cached.pose.sample(now);
                cached.readiness = computeReadiness(mc, level, readinessPose.position, cached.model.radiusXZ);
                cached.readinessCheckedNanos = now;
            }
        }
        FarTrainProfiler.record(FarTrainProfiler.SNAPSHOT, System.nanoTime() - profSnapshot);
        if (!present.isEmpty()) {
            Iterator<Map.Entry<CarriageKey, CachedCarriage>> iterator = CACHE.entrySet().iterator();
            while (iterator.hasNext()) {
                Map.Entry<CarriageKey, CachedCarriage> entry = iterator.next();
                if (!present.contains(entry.getKey())) {
                    entry.getValue().model.close();
                    iterator.remove();
                }
            }
        } else if (!CACHE.isEmpty()) {
            clear();
        }
        if (CACHE.isEmpty() || snapshot.carriages().isEmpty()) {
            return;
        }

        double maxDistance = TrackGraphCurveRenderer.getMaximumRenderDistance(mc);
        double maxDistanceSqr = maxDistance * maxDistance;
        double renderDistance = mc.options.getEffectiveRenderDistance() * 16.0;
        double takeoverDistanceSqr = Math.pow(renderDistance * 0.85, 2);
        long profSuppression = System.nanoTime();
        updateLiveSuppression(level, snapshot, cameraPos, maxDistanceSqr, takeoverDistanceSqr, farPass);
        FarTrainProfiler.record(FarTrainProfiler.SUPPRESSION, System.nanoTime() - profSuppression);
        long profSelect = System.nanoTime();
        List<VisibleCarriage> visible = new ArrayList<>();
        for (FarTrainSync.CarriageSnapshot view : snapshot.carriages()) {
            CarriageKey key = new CarriageKey(view.trainId(), view.carriageIndex());
            CachedCarriage cached = CACHE.get(key);
            if (cached == null) {
                continue;
            }
            boolean nearReady = cached.readiness == READINESS_NEAR;
            if (farPass == nearReady) {
                continue;
            }
            double distanceSqr = view.position().distanceToSqr(cameraPos);
            if (distanceSqr > maxDistanceSqr) {
                continue;
            }
            if (liveCarriageExists(view) && distanceSqr < takeoverDistanceSqr) {
                continue;
            }
            AABB bounds = new AABB(view.position().x - cached.model.radiusXZ,
                    view.position().y + cached.model.minYOffset,
                    view.position().z - cached.model.radiusXZ,
                    view.position().x + cached.model.radiusXZ,
                    view.position().y + cached.model.maxYOffset,
                    view.position().z + cached.model.radiusXZ);
            if (clipFromWorld != null
                    && !FarTrackCuller.isVisible(clipFromWorld, bounds.inflate(1.0, 8.0, 1.0))) {
                continue;
            }
            PoseSample sampled = cached.pose.sample(now);
            CarriageContraptionEntity live = liveEntity(view);
            if (diag) {
                Vec3 livePos = live == null ? null : live.position();
                Vec3 delta = livePos == null ? null : sampled.position.subtract(livePos);
                Vec3 targetDelta = livePos == null ? null : view.position().subtract(livePos);
                LOGGER.info("[FarTrainDiag][client] pass={} train={} idx={} view.pos={} sample.pos={} live.pos={} sampleMinusLive={} targetMinusLive={} viewYaw={} sampleYaw={} liveYaw={} viewPitch={} samplePitch={} livePitch={} dist={} nearReady={} live={} camera={}",
                        farPass ? "far" : "near", view.trainId(), view.carriageIndex(),
                        view.position(), sampled.position, livePos, delta, targetDelta,
                        view.yaw(), sampled.yaw, live == null ? null : live.yaw,
                        view.pitch(), sampled.pitch, live == null ? null : live.pitch,
                        Math.sqrt(distanceSqr), nearReady, live != null, cameraPos);
            }
            visible.add(new VisibleCarriage(view, cached, sampled));
        }
        FarTrainProfiler.record(FarTrainProfiler.SELECT, System.nanoTime() - profSelect);
        long profVisible = System.nanoTime();
        for (VisibleCarriage render : visible) {
            FarTrainSync.CarriageSnapshot view = render.view();
            CachedCarriage cached = render.cached();
            PoseSample pose = render.pose();
            PoseStack localTransform = localTransform(cached.model.carrier, pose);
            Matrix4f modelView = new Matrix4f(baseModelView);
            modelView.translate((float) (pose.position.x - cameraPos.x),
                    (float) (pose.position.y - cameraPos.y),
                    (float) (pose.position.z - cameraPos.z));
            modelView.mul(localTransform.last().pose());
            long profBody = System.nanoTime();
            for (Layer layer : cached.model.layers) {
                drawLayer(mc, layer, modelView, projection, farPass);
            }
            FarTrainProfiler.record(FarTrainProfiler.BODY_DRAW, System.nanoTime() - profBody);
            int bogeyLight = farLight(level, view.position());
            long profBogey = System.nanoTime();
            for (BogeyModel bogey : cached.model.bogeys) {
                bogey.applyAngles(now);
                bogey.rebuildWheelLayersIfNeeded(level, view, bogeyLight);
                PoseStack bogeyPose = new PoseStack();
                CarriageContraptionEntityRenderer.translateBogey(bogeyPose, bogey.bogey,
                        cached.model.bogeySpacing, cached.model.carrier.getViewYRot(1.0F),
                        cached.model.carrier.getViewXRot(1.0F), 1.0F);
                Matrix4f bogeyView = new Matrix4f(baseModelView);
                bogeyView.translate((float) (pose.position.x - cameraPos.x),
                        (float) (pose.position.y - cameraPos.y),
                        (float) (pose.position.z - cameraPos.z));
                bogeyView.mul(bogeyPose.last().pose());
                for (Layer layer : bogey.layers) {
                    drawLayer(mc, layer, bogeyView, projection, farPass);
                }
            }
            FarTrainProfiler.record(FarTrainProfiler.BOGEY_LOOP, System.nanoTime() - profBogey);
        }
        FarTrainProfiler.record(FarTrainProfiler.VISIBLE_LOOP, System.nanoTime() - profVisible);
        long profActors = System.nanoTime();
        renderFarActors(mc, level, snapshot, visible, baseModelView, projection, cameraPos, now,
                maxDistanceSqr, clipFromWorld, farPass);
        FarTrainProfiler.record(FarTrainProfiler.ACTORS_TOTAL, System.nanoTime() - profActors);
        if (diag) {
            int[] vp = new int[4];
            GL11.glGetIntegerv(GL11.GL_VIEWPORT, vp);
            LOGGER.info("[FarTrainDiag][smoke] stage pass={} fbo={} viewport=[{}]{}",
                    farPass ? "far-setup" : "near", GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING),
                    vp[0] + "," + vp[1] + "," + vp[2] + "," + vp[3],
                    farPass ? "" : " (near smoke rendered later)");
        }
        // Smoke takeover must match the custom carriage takeover, not chunk
        // readiness or the Near/Far pass selection. Collect smoke from every
        // carriage owned by the custom renderer (same distance/live threshold
        // as updateLiveSuppression) and always submit it through the proven DH
        // cleanup path. This keeps medium-distance custom carriages and their
        // smoke on one rendering/compositing chain; native Railways smoke stays
        // active only before custom takeover.
        if (farPass) {
        List<VisibleCarriage> dhSmokeCarriages = new ArrayList<>();
        for (FarTrainSync.CarriageSnapshot view : snapshot.carriages()) {
            CarriageKey smokeKey = new CarriageKey(view.trainId(), view.carriageIndex());
            CachedCarriage smokeCached = CACHE.get(smokeKey);
            if (smokeCached == null) {
                continue;
            }
            // Near-owned carriages draw their smoke in the near main pass after
            // their own body/bogeys/actors and tracks; only Far-owned smoke is
            // submitted to the earlier DH cleanup FBO pass.
            if (smokeCached.readiness == READINESS_NEAR) {
                continue;
            }
            double smokeDistanceSqr = view.position().distanceToSqr(cameraPos);
            if (smokeDistanceSqr > maxDistanceSqr) {
                continue;
            }
            if (liveCarriageExists(view) && smokeDistanceSqr < takeoverDistanceSqr) {
                continue;
            }
            AABB smokeBounds = new AABB(view.position().x - smokeCached.model.radiusXZ - 2.0,
                    view.position().y + smokeCached.model.minYOffset - 2.0,
                    view.position().z - smokeCached.model.radiusXZ - 2.0,
                    view.position().x + smokeCached.model.radiusXZ + 2.0,
                    view.position().y + smokeCached.model.maxYOffset + 12.0,
                    view.position().z + smokeCached.model.radiusXZ + 2.0);
            if (clipFromWorld != null && !FarTrackCuller.isVisible(clipFromWorld, smokeBounds)) {
                continue;
            }
            dhSmokeCarriages.add(new VisibleCarriage(view, smokeCached, smokeCached.pose.sample(now)));
        }
            // Draw far smoke now, inside the post-SSAO setup callback and BEFORE
            // DH renders its own generic box groups (clouds, beacons, ...). DH
            // clouds write depth; drawing in the cleanup callback (after them)
            // let cloud geometry depth-clip the smoke into horizontal bands. The
            // DH terrain depth is already present at this point, so reverse-Z
            // occlusion against the horizon is still resolved by the shared
            // depth buffer; translucent clouds composite over the smoke later.
            if (!dhSmokeCarriages.isEmpty()) {
                try {
                    long profSmoke = System.nanoTime();
                    renderFarSmoke(mc, level, dhSmokeCarriages, baseModelView, projection, cameraPos, now, true);
                    FarTrainProfiler.record(FarTrainProfiler.SMOKE_FAR, System.nanoTime() - profSmoke);
                } catch (Throwable throwable) {
                    if (!loggedFailure) {
                        loggedFailure = true;
                        LOGGER.warn("Could not render far Railways smoke before DH clouds: {}", throwable.toString());
                    }
                }
            }
        }
        if (!farPass && !visible.isEmpty()) {
            try {
                long profSmoke = System.nanoTime();
                renderNearSmokeExplicit(mc, level, visible, baseModelView, projection, cameraPos, now);
                FarTrainProfiler.record(FarTrainProfiler.SMOKE_NEAR, System.nanoTime() - profSmoke);
            } catch (Throwable throwable) {
                if (!loggedFailure) {
                    loggedFailure = true;
                    LOGGER.warn("Could not render near main-pass Railways smoke: {}", throwable.toString());
                }
            }
        }
    }

    public static boolean isForcingDummyActors() {
        return FORCING_DUMMY_ACTORS.get();
    }

    public static void enterActorRendering() {
        if (FORCING_DUMMY_ACTORS.get()) {
            IN_ACTOR_RENDERING.set(true);
        }
    }

    public static void exitActorRendering() {
        IN_ACTOR_RENDERING.set(false);
    }

    public static boolean shouldForceStaticActors() {
        return FORCING_DUMMY_ACTORS.get() && IN_ACTOR_RENDERING.get();
    }

    private static final class CountingBufferSource implements MultiBufferSource {
        final MultiBufferSource delegate;
        int requests;
        int vertices;

        CountingBufferSource(MultiBufferSource delegate) {
            this.delegate = delegate;
        }

        @Override
        public VertexConsumer getBuffer(RenderType type) {
            requests++;
            VertexConsumer consumer = delegate.getBuffer(type);
            return new VertexConsumer() {
                @Override
                public VertexConsumer addVertex(float x, float y, float z) {
                    vertices++;
                    return consumer.addVertex(x, y, z);
                }

                @Override
                public VertexConsumer setColor(int red, int green, int blue, int alpha) {
                    return consumer.setColor(red, green, blue, alpha);
                }

                @Override
                public VertexConsumer setUv(float u, float v) {
                    return consumer.setUv(u, v);
                }

                @Override
                public VertexConsumer setUv1(int u, int v) {
                    return consumer.setUv1(u, v);
                }

                @Override
                public VertexConsumer setUv2(int u, int v) {
                    return consumer.setUv2(u, v);
                }

                @Override
                public VertexConsumer setNormal(float x, float y, float z) {
                    return consumer.setNormal(x, y, z);
                }
            };
        }
    }

    private static void refreshActorContexts(CarriageContraptionEntity carrier, ClientLevel level,
                                                Vec3 motion, boolean tickOnce) {
        var contraption = carrier.getContraption();
        if (contraption == null) {
            return;
        }
        for (var actorEntry : contraption.getActors()) {
            var context = actorEntry.getRight();
            if (context == null) {
                continue;
            }
            var state = actorEntry.getLeft().state();
            var behaviour = com.simibubi.create.api.behaviour.movement.MovementBehaviour.REGISTRY.get(state);
            if (behaviour == null) {
                continue;
            }
            try {
                context.world = level;
                context.motion = motion;
                context.relativeMotion = carrier.reverseRotation(motion, 1.0F);
                context.rotation = vector -> carrier.toGlobalVector(vector, 1.0F);
                Vec3 local = net.createmod.catnip.math.VecHelper.getCenterOf(actorEntry.getLeft().pos())
                        .add(behaviour.getActiveAreaOffset(context));
                context.position = carrier.toGlobalVector(local, 1.0F);
                if (context.localPos == null) {
                    context.localPos = actorEntry.getLeft().pos();
                }
                if (context.state == null) {
                    context.state = state;
                }
                if (context.contraption == null) {
                    context.contraption = contraption;
                }
                if (tickOnce && !(behaviour instanceof com.simibubi.create.content.contraptions.behaviour.CampfireMovementBehaviour)
                        && !isRailwaysSmokeBehaviour(behaviour)) {
                    // CampfireMovementBehaviour.tick emits always-visible smoke
                    // particles; the dummy is only a render holder and must not
                    // emit particles at the far pose.
                    behaviour.tick(context);
                }
            } catch (Throwable throwable) {
                if (!loggedFailure) {
                    loggedFailure = true;
                    LOGGER.warn("Could not initialize far carriage actor {}: {}", state, throwable.toString());
                }
            }
        }
    }

    private static final String RAILWAYS_SMOKE_BEHAVIOUR =
            "com.railwayteam.railways.content.smokestack.SmokeStackMovementBehaviour";
    private static final long FAR_SMOKE_TICK_NANOS = 50_000_000L;

    private static boolean isRailwaysSmokeBehaviour(com.simibubi.create.api.behaviour.movement.MovementBehaviour behaviour) {
        return behaviour != null && RAILWAYS_SMOKE_BEHAVIOUR.equals(behaviour.getClass().getName());
    }

    private static final long FAR_SMOKE_LIFETIME_NANOS = 6_500_000_000L;
    private static final int FAR_SMOKE_MAX_PUFFS = 4096;
    private static final int FAR_SMOKE_MAX_PUFFS_PER_STACK = 768;
    private static final int FAR_SMOKE_MAX_NEW_PER_TICK = 4;
    private static final ResourceLocation FAR_SMOKE_TEXTURE =
            ResourceLocation.fromNamespaceAndPath("railways", "textures/particle/mediumpuff.png");
    private static final ResourceLocation FAR_SMOKE_TEXTURE_SMALL =
            ResourceLocation.fromNamespaceAndPath("railways", "textures/particle/smallpuff.png");
    private static final ResourceLocation FAR_SMOKE_TEXTURE_SOUL =
            ResourceLocation.fromNamespaceAndPath("railways", "textures/particle/mediumpuff_soul.png");
    private static final ResourceLocation FAR_SMOKE_TEXTURE_PUSH =
            ResourceLocation.fromNamespaceAndPath("railways", "textures/particle/chimneypush_medium.png");
    // Railways' dyed particles use the dyeable base textures, tinted by the
    // DyeColor text color (SmokeEmissionParams.makeParticles computes the RGB
    // from DyeColor.getTextColor()). The pre-coloured dyed_smoke/ variants
    // have very dark palettes and read as black at distance, so tint the
    // neutral dyeable atlas instead.
    private static final ResourceLocation FAR_SMOKE_TEXTURE_DYEABLE =
            ResourceLocation.fromNamespaceAndPath("railways", "textures/particle/mediumpuff_dyeable.png");
    private static final ResourceLocation FAR_SMOKE_TEXTURE_SMALL_DYEABLE =
            ResourceLocation.fromNamespaceAndPath("railways", "textures/particle/smallpuff_dyeable.png");
    private static final ResourceLocation FAR_SMOKE_TEXTURE_PUSH_DYEABLE =
            ResourceLocation.fromNamespaceAndPath("railways", "textures/particle/chimneypush_medium_dyeable.png");
    private static final ResourceLocation FAR_SMOKE_TEXTURE_PUSH_SMALL =
            ResourceLocation.fromNamespaceAndPath("railways", "textures/particle/chimneypush_small.png");
    private static final ResourceLocation FAR_SMOKE_TEXTURE_PUSH_SMALL_DYEABLE =
            ResourceLocation.fromNamespaceAndPath("railways", "textures/particle/chimneypush_small_dyeable.png");

    private static final class FarSmokePuff {
        Vec3 origin;
        final Vec3 velocity;
        final long birthNanos;
        final long lifetimeNanos;
        final float startSize;
        final float endSize;
        final float seed;
        final float alpha;
        final float red;
        final float green;
        final float blue;
        final ResourceLocation texture;
        final int frameCount;
        final boolean tracked;
        final Vec3 localOffset;
        final FarSmokeEmitter emitter;
        final float aspect;

        // Per-frame sort key (far-to-near). Filled once per smoke render pass so
        // the comparator does not recompute distanceToSqr on every comparison.
        double renderSortKey;

        // Lightmap value cached by the block position of the billboard center.
        // Most puffs drift slowly, so the sampled block rarely changes and the
        // light query (chunk lookup + brightness) is skipped on most frames.
        long lightBlockKey = Long.MIN_VALUE;
        int cachedLight;

        FarSmokePuff(Vec3 origin, Vec3 velocity, long birthNanos, long lifetimeNanos,
                     float startSize, float endSize, float seed, float alpha,
                     float red, float green, float blue, ResourceLocation texture, int frameCount,
                     boolean tracked, Vec3 localOffset, FarSmokeEmitter emitter, float aspect) {
            this.origin = origin;
            this.velocity = velocity;
            this.birthNanos = birthNanos;
            this.lifetimeNanos = lifetimeNanos;
            this.startSize = startSize;
            this.endSize = endSize;
            this.seed = seed;
            this.alpha = alpha;
            this.red = red;
            this.green = green;
            this.blue = blue;
            this.texture = texture;
            this.frameCount = frameCount;
            this.tracked = tracked;
            this.localOffset = localOffset;
            this.emitter = emitter;
            this.aspect = aspect;
        }
    }

    private record RailwaysSmokeParams(Vec3 offset, Vec3 delta, double spawnChance,
                                       int minParticles, int maxParticles) {
    }

    private static final class FarSmokeEmitter {
        long lastTickNanos;
        float chanceTarget;
        float chanceChaser;
        float speedMultiplier = 5.0F;
        int movementTicks;
        long movementStartGameTime;
        boolean wasMoving;
        float lastAnimationSpeed;
        float lastChanceValue;
        float lastSpeedMultiplier;
        int lastExtra;
        int lastExtra2;
        int lastCount;
        boolean lastFast;
        boolean lastSoul;
        DyeColor lastDye;
        String lastSmokeType = "?";
        double lastSpawnChance;
        boolean lastSpawnExtraSmoke;
        int nextSmallPuffOffset;
        long lastPushGameTime = -1000L;
        int lastBurstCount;
        int lastPushCount;
        int puffCount;
        boolean lastSpawnFasterPuffs;
        boolean lastSpawnSteam;
        boolean dyedLeadEmitted;
        boolean dyedBurstEmitted;

        FarSmokeEmitter(long initialTickNanos) {
            this.lastTickNanos = initialTickNanos;
        }
    }

    private record RailwaysFieldKey(Class<?> type, String name) {
    }

    private record RailwaysMethodKey(Class<?> type, String name) {
    }

    private static final Map<RailwaysFieldKey, java.lang.reflect.Field> RAILWAYS_FIELD_CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<RailwaysMethodKey, java.lang.reflect.Method> RAILWAYS_METHOD_CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static Class<?> railwaysConfigsClass;
    private static java.lang.reflect.Method railwaysClientConfigMethod;

    private static Object railwaysField(Object target, Class<?> type, String name) {
        RailwaysFieldKey key = new RailwaysFieldKey(type, name);
        java.lang.reflect.Field field = RAILWAYS_FIELD_CACHE.get(key);
        if (field == null) {
            try {
                field = type.getDeclaredField(name);
            } catch (Throwable ignored) {
                try {
                    field = type.getField(name);
                } catch (Throwable ignored2) {
                    return null;
                }
            }
            try {
                field.setAccessible(true);
            } catch (Throwable ignored) {
            }
            RAILWAYS_FIELD_CACHE.put(key, field);
        }
        try {
            return field.get(target);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Object railwaysConfigClient() throws Exception {
        if (railwaysConfigsClass == null) {
            Class<?> configs = Class.forName("com.railwayteam.railways.config.CRConfigs");
            railwaysClientConfigMethod = configs.getMethod("client");
            railwaysConfigsClass = configs;
        }
        return railwaysClientConfigMethod.invoke(null);
    }

    private static Object railwaysConfigValue(Object config) throws Exception {
        return railwaysInvoke(config.getClass(), config, "get");
    }

    private static Object railwaysInvoke(Class<?> type, Object target, String method) throws Exception {
        RailwaysMethodKey key = new RailwaysMethodKey(type, method);
        java.lang.reflect.Method invoker = RAILWAYS_METHOD_CACHE.get(key);
        if (invoker == null) {
            for (java.lang.reflect.Method candidate : type.getMethods()) {
                if (candidate.getName().equals(method) && candidate.getParameterCount() == 0) {
                    invoker = candidate;
                    break;
                }
            }
            if (invoker == null) {
                throw new NoSuchMethodException(method);
            }
            RAILWAYS_METHOD_CACHE.put(key, invoker);
        }
        return invoker.invoke(target);
    }

    private static Vec3 railwaysSmokeSpawnOffset(BlockState state) {
        return railwaysSmokeParams(state).offset();
    }

    private static RailwaysSmokeParams railwaysSmokeParams(BlockState state) {
        try {
            Object params = railwaysField(state.getBlock(), state.getBlock().getClass(), "emissionParams");
            if (params == null) {
                throw new NoSuchFieldException("emissionParams");
            }
            Class<?> type = params.getClass();
            Vec3 offset = (Vec3) railwaysInvoke(type, params, "particleSpawnOffset");
            Vec3 delta = (Vec3) railwaysInvoke(type, params, "particleSpawnDelta");
            double chance = ((Number) railwaysInvoke(type, params, "particleSpawnChance")).doubleValue();
            int min = ((Number) railwaysInvoke(type, params, "minParticles")).intValue();
            int max = ((Number) railwaysInvoke(type, params, "maxParticles")).intValue();
            return new RailwaysSmokeParams(offset, delta, chance, min, max);
        } catch (Throwable ignored) {
            return new RailwaysSmokeParams(new Vec3(0.5, 0.45, 0.5), new Vec3(0.05, 0.05, 0.05), 1.0, 1, 2);
        }
    }

    private static String railwaysSmokeType() {
        try {
            Object client = railwaysConfigClient();
            Object configEnum = railwaysField(client, client.getClass(), "smokeType");
            if (configEnum != null) {
                Object value = configEnum.getClass().getMethod("get").invoke(configEnum);
                if (value != null) {
                    return String.valueOf(value);
                }
            }
        } catch (Throwable ignored) {
        }
        return "CARTOON";
    }

    private static double railwaysSmokePercentage() {
        try {
            Object client = railwaysConfigClient();
            Object configFloat = railwaysField(client, client.getClass(), "smokePercentage");
            if (configFloat != null) {
                Object value = railwaysConfigValue(configFloat);
                if (value instanceof Number number) {
                    return number.doubleValue();
                }
            }
        } catch (Throwable ignored) {
        }
        return 1.0;
    }

    private static boolean railwaysConfigBool(String name, boolean fallback) {
        try {
            Object client = railwaysConfigClient();
            Object configBool = railwaysField(client, client.getClass(), name);
            if (configBool != null) {
                Object value = railwaysConfigValue(configBool);
                if (value instanceof Boolean bool) {
                    return bool;
                }
            }
        } catch (Throwable ignored) {
        }
        return fallback;
    }

    private static boolean railwaysBehaviourFlag(Object behaviour, String name, boolean fallback) {
        if (behaviour == null) {
            return fallback;
        }
        Object value = railwaysField(behaviour, behaviour.getClass(), name);
        return value instanceof Boolean bool ? bool : fallback;
    }

    private static float approachLinear(float current, float target, float step) {
        if (current < target) {
            return Math.min(target, current + step);
        }
        if (current > target) {
            return Math.max(target, current - step);
        }
        return current;
    }

    private static ResourceLocation railwaysDyedTexture(DyeColor dye, boolean small, boolean push) {
        String color = dye.name().toLowerCase(java.util.Locale.ROOT);
        String file = push ? (small ? "chimneypush_small_dyeable.png" : "chimneypush_medium_dyeable.png")
                : small ? "smallpuff_dyeable.png" : "mediumpuff_dyeable.png";
        return ResourceLocation.fromNamespaceAndPath("railways",
                "textures/particle/dyed_smoke/" + color + "/" + file);
    }

    private static void addFarSmokePuff(CachedCarriage cached, ClientLevel level, Vec3 motion,
                                         Vec3 basePosition, RailwaysSmokeParams params, DyeColor dye,
                                         boolean soul, boolean fast, boolean push, boolean cartoon,
                                         float upwardScale, long now, FarSmokeEmitter emitter,
                                         boolean pushSmall) {
        var random = level.getRandom();
        Vec3 delta = params.delta();
        Vec3 spawn;
        Vec3 localOffset = Vec3.ZERO;
        boolean tracked = push;
        if (push) {
            // Railways ChimneyPushParticle is tracked: TemporaryData.moveParticles
            // resets its position to the chimney every render frame. Do not add
            // random jitter or free velocity here; updateFarRailwaysSmoke keeps
            // puff.origin pinned to the live delayed far chimney base.
            spawn = basePosition;
        } else {
            double jx = (random.nextBoolean() ? 1.0 : -1.0) * random.nextDouble() * delta.x;
            double jy = random.nextDouble() * delta.y;
            double jz = (random.nextBoolean() ? 1.0 : -1.0) * random.nextDouble() * delta.z;
            spawn = basePosition.add(jx, jy, jz).add(0.0, 0.60, 0.0);
        }
        ResourceLocation texture;
        int frameCount;
        float startSize;
        float endSize;
        long lifetime;
        float alpha;
        float upward;
        float aspect = 1.0F;
        if (push) {
            if (pushSmall) {
                // Railways ChimneyPushParticle.small: chimneypush_small.png
                // (dyed_smoke/<color>/chimneypush_small_dyeable.png when
                // dyed, including WHITE/BLACK) with frameHeightFactor() == 2
                // -> 9 frames (16x32 each) and billboard scale (1, 2, 1).
                texture = dye != null
                        ? railwaysDyedTexture(dye, true, true) : FAR_SMOKE_TEXTURE_PUSH_SMALL;
                frameCount = 9;
                startSize = 0.50F;
                endSize = 1.75F;
                aspect = 2.0F;
            } else {
                texture = dye != null
                        ? railwaysDyedTexture(dye, false, true) : FAR_SMOKE_TEXTURE_PUSH;
                frameCount = 13;
                startSize = 0.80F;
                endSize = 3.05F;
            }
            // Railways ChimneyPushParticle: random 15..25 ticks * animation
            // factor (leadOnly=false -> animationFactor=1).
            lifetime = (15 + random.nextInt(11)) * 50_000_000L;
            alpha = 0.96F;
            upward = 0.36F + random.nextFloat() * 0.12F;
        } else if (soul) {
            texture = FAR_SMOKE_TEXTURE_SOUL;
            frameCount = 7;
            startSize = fast ? 0.55F + random.nextFloat() * 0.25F : 1.05F + random.nextFloat() * 0.45F;
            endSize = fast ? 1.60F + random.nextFloat() * 0.50F : 3.35F + random.nextFloat() * 1.20F;
            lifetime = (long) ((fast ? 1.45F + random.nextFloat() * 0.75F : 4.9F + random.nextFloat() * 1.7F) * 1.0E9F);
            alpha = 0.96F * (0.93F + random.nextFloat() * 0.07F);
            upward = (fast ? 0.95F : 0.72F) + random.nextFloat() * 0.20F;
        } else if (fast) {
            texture = dye != null
                    ? railwaysDyedTexture(dye, true, false) : FAR_SMOKE_TEXTURE_SMALL;
            frameCount = 7;
            startSize = 0.50F + random.nextFloat() * 0.22F;
            endSize = 1.50F + random.nextFloat() * 0.60F;
            lifetime = (long) ((1.45F + random.nextFloat() * 0.75F) * (cartoon ? 1.0F : 0.90F) * 1.0E9F);
            alpha = 0.96F * (0.93F + random.nextFloat() * 0.07F);
            upward = 0.95F + random.nextFloat() * 0.22F;
        } else {
            texture = dye != null
                    ? railwaysDyedTexture(dye, false, false) : FAR_SMOKE_TEXTURE;
            frameCount = 6;
            startSize = 1.05F + random.nextFloat() * 0.45F;
            endSize = 3.35F + random.nextFloat() * 1.20F;
            lifetime = (long) ((4.9F + random.nextFloat() * 1.7F) * (cartoon ? 1.0F : 0.88F) * 1.0E9F);
            alpha = 0.96F * (0.93F + random.nextFloat() * 0.07F);
            upward = 0.72F + random.nextFloat() * 0.20F;
        }
        // Railways CARTOON puffs select their colours by palette sprite:
        //   dyed (color != null, WHITE included) -> dyed_smoke/<color>/*_dyeable.png
        //   soul                                 -> mediumpuff_soul.png
        //   undyed (color == null)               -> mediumpuff/smallpuff.png
        // The dyed atlases already carry the final palette, so the vertex
        // colour must stay pure white. Do NOT multiply by getTextColor() or
        // apply a global gamma lift: that turned BLACK pure black and pushed
        // blues/reds far past Railways' palette.
        float red = 1.0F;
        float green = 1.0F;
        float blue = 1.0F;
        double lateral = 0.12 + (push ? 0.04 : 0.16);
        Vec3 velocity = new Vec3(
                motion.x * (push ? 1.5 : 2.4) + (random.nextDouble() - 0.5) * lateral,
                upwardScale * upward + random.nextDouble() * 0.22,
                motion.z * (push ? 1.5 : 2.4) + (random.nextDouble() - 0.5) * lateral);
        if (emitter.puffCount >= FAR_SMOKE_MAX_PUFFS_PER_STACK) {
            for (Iterator<FarSmokePuff> it = cached.farSmokePuffs.iterator(); it.hasNext(); ) {
                FarSmokePuff existing = it.next();
                if (existing.emitter == emitter) {
                    it.remove();
                    emitter.puffCount--;
                    break;
                }
            }
        }
        if (cached.farSmokePuffs.size() >= FAR_SMOKE_MAX_PUFFS) {
            FarSmokePuff removed = cached.farSmokePuffs.remove(0);
            if (removed != null) {
                removed.emitter.puffCount--;
            }
        }
        cached.farSmokePuffs.add(new FarSmokePuff(spawn, velocity, now, lifetime,
                startSize, endSize, random.nextFloat() * 6.2831855F, alpha, red, green, blue,
                texture, frameCount, tracked, localOffset, emitter, aspect));
        emitter.puffCount++;
    }

    private static int tickFarRailwaysSmokeEmitter(CachedCarriage cached, ClientLevel level,
                                                    com.simibubi.create.content.contraptions.behaviour.MovementContext context,
                                                    BlockState state, Object behaviour, FarSmokeEmitter emitter,
                                                    Vec3 motion, long now) {
        var random = level.getRandom();
        float animationSpeed = context.getAnimationSpeed();
        float f = (Math.abs(animationSpeed) + 100.0F) / 800.0F;
        float chanceTarget = f * f;
        float chaseDelta = chanceTarget > emitter.chanceTarget ? 0.1F : 0.01F;
        emitter.chanceTarget = chanceTarget;
        emitter.chanceChaser = approachLinear(emitter.chanceChaser, chanceTarget, chaseDelta);

        boolean createsSmoke = railwaysBehaviourFlag(behaviour, "createsSmoke", true);
        boolean spawnExtraSmoke = railwaysBehaviourFlag(behaviour, "spawnExtraSmoke", false);
        emitter.lastSpawnExtraSmoke = spawnExtraSmoke;
        if (!createsSmoke) {
            emitter.lastAnimationSpeed = animationSpeed;
            emitter.lastChanceValue = emitter.chanceChaser;
            emitter.lastCount = 0;
            return 0;
        }
        float chanceValue = emitter.chanceChaser * (spawnExtraSmoke ? 1.0F : 0.5F);
        int extra = 0;
        int extra2 = 0;
        if (chanceValue > 2.0F) {
            extra += (int) (chanceValue + 0.5F) - 1;
            if (chanceValue > 3.0F) {
                extra2 = (int) (chanceValue + 0.5F) - 2;
            } else {
                extra2 = 1;
            }
        } else if (chanceValue > 1.0F) {
            extra += 1;
        }
        String smokeType = railwaysSmokeType();
        boolean cartoon = "CARTOON".equalsIgnoreCase(smokeType);
        if (cartoon) {
            extra += 2;
        } else {
            extra2 += 5;
            extra += 15;
        }
        float speedTarget = 5.0F * (0.5F + (float) extra);
        emitter.speedMultiplier = approachLinear(emitter.speedMultiplier, speedTarget, 0.4F);

        // Railways TemporaryData.getMovementTicks() = gameTime - movementStartTick.
        // startMoving() resets movementStartTick; there is no modulo 15.
        long gameTime = level.getGameTime();
        boolean moving = Math.abs(animationSpeed) > 0.001F;
        if (moving) {
            if (!emitter.wasMoving) {
                emitter.wasMoving = true;
                emitter.movementStartGameTime = gameTime;
                emitter.dyedLeadEmitted = false;
                emitter.dyedBurstEmitted = false;
            }
            emitter.movementTicks = (int) Math.max(0L, gameTime - emitter.movementStartGameTime);
        } else {
            emitter.wasMoving = false;
            emitter.movementTicks = 0;
            emitter.movementStartGameTime = gameTime;
            emitter.dyedLeadEmitted = false;
            emitter.dyedBurstEmitted = false;
        }

        DyeColor dye = null;
        boolean soul = false;
        if (context.blockEntityData != null) {
            if (context.blockEntityData.contains("color", 3)) {
                int colorId = context.blockEntityData.getInt("color");
                if (colorId >= 0 && colorId < DyeColor.values().length) {
                    dye = DyeColor.byId(colorId);
                }
            }
            soul = context.blockEntityData.getBoolean("isSoul");
        }
        RailwaysSmokeParams params = railwaysSmokeParams(state);
        double smokePercentage = railwaysSmokePercentage();
        emitter.lastAnimationSpeed = animationSpeed;
        emitter.lastChanceValue = chanceValue;
        emitter.lastExtra = extra;
        emitter.lastExtra2 = extra2;
        emitter.lastSpeedMultiplier = emitter.speedMultiplier;
        emitter.lastDye = dye;
        emitter.lastSoul = soul;
        emitter.lastSmokeType = smokeType;
        emitter.lastSpawnChance = params.spawnChance();
        emitter.lastBurstCount = 0;
        emitter.lastPushCount = 0;

        int emitted = 0;
        Vec3 basePosition = context.position.subtract(0.5, 0.0, 0.5).add(params.offset());
        float velocityScale = Mth.clamp(emitter.speedMultiplier / 35.0F, 0.45F, 2.2F);

        // Local copy: Railways subtracts 15 from movementTicks for the
        // non-white CARTOON path once movement has lasted at least 15 ticks.
        long effectiveMovementTicks = emitter.movementTicks;
        boolean dyedCartoon = cartoon && dye != null && dye != DyeColor.WHITE;

        // Railways: CARTOON with a non-white dye has a 15-tick start-up
        // schedule: one tracked ChimneyPushParticle at movementTicks 0 (small
        // chosen at random, leadOnly=false), three small PuffSmoke particles at
        // movementTicks 8, and a plain return() for the rest of ticks 1..14
        // (nothing else is emitted in those ticks).
        if (dyedCartoon && moving) {
            if (!emitter.dyedLeadEmitted) {
                emitter.dyedLeadEmitted = true;
                boolean smallPush = random.nextBoolean();
                addFarSmokePuff(cached, level, motion, basePosition, params, dye, soul,
                        false, true, cartoon, 1.0F, now, emitter, smallPush);
                emitter.lastPushCount++;
                emitted++;
            } else if (!emitter.dyedBurstEmitted && emitter.movementTicks >= 8) {
                emitter.dyedBurstEmitted = true;
                for (int i = 0; i < 3; i++) {
                    addFarSmokePuff(cached, level, motion, basePosition, params, dye, soul,
                            true, false, cartoon, 1.45F, now, emitter, false);
                    emitter.lastBurstCount++;
                    emitted++;
                }
            } else if (emitter.movementTicks < 15) {
                emitter.lastCount = 0;
                return emitted;
            }
            if (emitter.movementTicks >= 15) {
                effectiveMovementTicks = emitter.movementTicks - 15L;
            }
        }

        boolean fast = effectiveMovementTicks < 50L;
        if (!fast) {
            double threshold = 0.33;
            if (effectiveMovementTicks < 100L) {
                threshold = Mth.lerp((effectiveMovementTicks - 50L) / 50.0, 1.0, 0.33);
            }
            double speedFactor = 0.3 + 0.7 * Mth.clamp(chanceValue / 2.0F, 0.0F, 1.0F);
            fast = random.nextDouble() * speedFactor < threshold;
        }
        emitter.lastFast = fast;

        int lo = params.minParticles() + extra2;
        int hi = params.maxParticles() + extra;
        int range = hi - lo;

        // Railways: CARTOON with color == WHITE skips the ordinary
        // probability-based PuffSmoke emission and only runs the periodic
        // fast-puff and steam-push schedules below. Non-CARTOON and un-dyed
        // (color == null) stacks still use the standard path.
        boolean skipStandard = cartoon && dye == DyeColor.WHITE;
        if (!skipStandard) {
            if (random.nextFloat() < params.spawnChance() * chanceValue * smokePercentage) {
                int count = range > 0 ? lo + random.nextInt(range) : Math.max(0, lo);
                count = Math.min(count, FAR_SMOKE_MAX_NEW_PER_TICK);
                count = Math.max(0, count);
                emitter.lastCount = count;
                for (int i = 0; i < count; i++) {
                    addFarSmokePuff(cached, level, motion, basePosition, params, dye, soul, fast, false,
                            cartoon, velocityScale, now, emitter, false);
                    emitted++;
                }
            } else {
                emitter.lastCount = 0;
            }
        } else {
            emitter.lastCount = 0;
        }

        // The rest of Railways' tick() only runs for CARTOON (it also checks
        // the contraption type here; the far dummy is rendered as a carriage).
        if (!cartoon) {
            return emitted;
        }

        boolean spawnFasterPuffs = railwaysConfigBool("spawnFasterPuffs", true);
        emitter.lastSpawnFasterPuffs = spawnFasterPuffs;
        if (chanceValue >= 0.25F && spawnFasterPuffs) {
            int smallInterval = Mth.clamp((int) (21.25 / chanceValue), 15, 85);
            int phase = (int) Math.floorMod(gameTime - emitter.nextSmallPuffOffset, (long) smallInterval);
            if (phase >= 0 && phase <= 2) {
                int count = range > 0 ? lo + random.nextInt(range) : Math.max(0, lo);
                count = Math.min(count, FAR_SMOKE_MAX_NEW_PER_TICK);
                for (int i = 0; i < count; i++) {
                    addFarSmokePuff(cached, level, motion, basePosition, params, dye, soul,
                            true, false, cartoon, 1.45F, now, emitter, false);
                    emitter.lastBurstCount++;
                    emitted++;
                }
            }
            if (phase == 3) {
                emitter.nextSmallPuffOffset = random.nextInt(smallInterval / 2 + 1);
            }
        }

        boolean spawnSteam = railwaysConfigBool("spawnSteam", false);
        emitter.lastSpawnSteam = spawnSteam;
        if (spawnSteam || dye == DyeColor.WHITE) {
            int steamInterval = Mth.clamp((int) (6.25 / Math.max(chanceValue, 0.001F)), 13, 50);
            int phase = (int) Math.floorMod(gameTime, (long) steamInterval);
            if (phase >= 0 && phase <= 3) {
                boolean hasActivePush = false;
                for (FarSmokePuff existing : cached.farSmokePuffs) {
                    if (existing.emitter == emitter && existing.tracked
                            && now - existing.birthNanos < existing.lifetimeNanos) {
                        hasActivePush = true;
                        break;
                    }
                }
                DyeColor pushDye = soul ? DyeColor.RED : DyeColor.WHITE;
                if (!hasActivePush) {
                    addFarSmokePuff(cached, level, motion, basePosition, params, pushDye, soul,
                            false, true, cartoon, 1.0F, now, emitter, false);
                    emitter.lastPushCount++;
                    emitted++;
                }
                // Steam window also unconditionally emits steam-coloured
                // PuffSmoke each tick of the window (not probability gated).
                int count = range > 0 ? lo + random.nextInt(range) : Math.max(0, lo);
                count = Math.min(count, FAR_SMOKE_MAX_NEW_PER_TICK);
                for (int i = 0; i < count; i++) {
                    addFarSmokePuff(cached, level, motion, basePosition, params, pushDye, soul,
                            fast, false, cartoon, 1.0F, now, emitter, false);
                    emitted++;
                }
            }
        }
        return emitted;
    }

    /**
     * The far carriage is a client-only dummy and its Railways smoke stack is
     * not driven by the world particle engine. Keep an independent list of
     * camera-facing puffs using Railways' mediumpuff texture, so distance
     * particle culling (vanilla/Sodium/other mods) cannot remove the far
     * chimney smoke. Emission follows the delayed far pose and reimplements
     * the Railways speed/state driven chaser + emission probability/count
     * state machine (20 ticks/s) instead of emitting at a fixed interval.
     */
    private static void updateFarRailwaysSmoke(CachedCarriage cached, ClientLevel level,
                                                PoseSample pose, Vec3 motion, long now, CarriageKey key) {
        var contraption = cached.model.carrier.getContraption();
        if (contraption == null) {
            long diagMs = System.currentTimeMillis();
            if (diagMs - SMOKE_DIAG_LAST.getOrDefault(key, 0L) >= 1000L) {
                SMOKE_DIAG_LAST.put(key, diagMs);
                LOGGER.info("[FarTrainDiag][smoke] emit train={} idx={} contraption=null puffs={}",
                        key.trainId(), key.carriageIndex(), cached.farSmokePuffs.size());
            }
            return;
        }
        Iterator<FarSmokePuff> iterator = cached.farSmokePuffs.iterator();
        while (iterator.hasNext()) {
            FarSmokePuff puff = iterator.next();
            if (now - puff.birthNanos >= puff.lifetimeNanos) {
                iterator.remove();
                puff.emitter.puffCount--;
            }
        }
        long diagMs = System.currentTimeMillis();
        boolean smokeDiag = diagMs - SMOKE_DIAG_LAST.getOrDefault(key, 0L) >= 1000L;
        if (smokeDiag) {
            SMOKE_DIAG_LAST.put(key, diagMs);
        }
        int actorCount = 0;
        int railwaysCount = 0;
        int nullContexts = 0;
        int emittedThisFrame = 0;
        int ticksRun = 0;
        StringBuilder smokeDetail = new StringBuilder();
        for (var actorEntry : contraption.getActors()) {
            actorCount++;
            var state = actorEntry.getLeft().state();
            var behaviour = com.simibubi.create.api.behaviour.movement.MovementBehaviour.REGISTRY.get(state);
            if (!isRailwaysSmokeBehaviour(behaviour)) {
                continue;
            }
            railwaysCount++;
            var context = actorEntry.getRight();
            if (context == null || context.position == null) {
                nullContexts++;
                continue;
            }
            BlockPos localPos = actorEntry.getLeft().pos();
            FarSmokeEmitter emitter = cached.farSmokeEmitters.get(localPos);
            if (emitter == null) {
                emitter = new FarSmokeEmitter(now - FAR_SMOKE_TICK_NANOS);
                cached.farSmokeEmitters.put(localPos, emitter);
            }
            {
                RailwaysSmokeParams liveParams = railwaysSmokeParams(state);
                Vec3 liveBase = context.position.subtract(0.5, 0.0, 0.5).add(liveParams.offset());
                for (FarSmokePuff puff : cached.farSmokePuffs) {
                    if (puff.tracked && puff.emitter == emitter) {
                        puff.origin = liveBase.add(puff.localOffset);
                    }
                }
            }
            int steps = 0;
            String error = null;
            try {
                while (now - emitter.lastTickNanos >= FAR_SMOKE_TICK_NANOS && steps < 4) {
                    emitter.lastTickNanos += FAR_SMOKE_TICK_NANOS;
                    steps++;
                    ticksRun++;
                    emittedThisFrame += tickFarRailwaysSmokeEmitter(cached, level, context, state,
                            behaviour, emitter, motion, now);
                }
                if (steps == 4) {
                    emitter.lastTickNanos = now;
                }
            } catch (Throwable throwable) {
                error = throwable.toString();
                if (!loggedFailure) {
                    loggedFailure = true;
                    LOGGER.warn("Could not tick far Railways smoke for {}: {}", state, throwable.toString());
                }
            }
            if (smokeDiag) {
                smokeDetail.append("[state=").append(state)
                        .append(",ctxPos=").append(context.position)
                        .append(",localPos=").append(localPos)
                        .append(",steps=").append(steps)
                        .append(",animSpeed=").append(emitter.lastAnimationSpeed)
                        .append(",chanceTarget=").append(emitter.chanceTarget)
                        .append(",chanceChaser=").append(emitter.chanceChaser)
                        .append(",smokeChance=").append(emitter.lastChanceValue)
                        .append(",extra=").append(emitter.lastExtra)
                        .append(",extra2=").append(emitter.lastExtra2)
                        .append(",speedMult=").append(emitter.lastSpeedMultiplier)
                        .append(",moveTicks=").append(emitter.movementTicks)
                        .append(",fast=").append(emitter.lastFast)
                        .append(",smokeType=").append(emitter.lastSmokeType)
                        .append(",spawnChance=").append(emitter.lastSpawnChance)
                        .append(",lastCount=").append(emitter.lastCount)
                        .append(",burst=").append(emitter.lastBurstCount)
                        .append(",push=").append(emitter.lastPushCount)
                        .append(",spawnFaster=").append(emitter.lastSpawnFasterPuffs)
                        .append(",spawnSteam=").append(emitter.lastSpawnSteam)
                        .append(",dye=").append(emitter.lastDye)
                        .append(",soul=").append(emitter.lastSoul)
                        .append(",error=").append(error)
                        .append("]");
            }
        }
        if (smokeDiag) {
            LOGGER.info("[FarTrainDiag][smoke] emit train={} idx={} actorCount={} railwaysCount={} emitted={} ticksRun={} nullContexts={} puffs={} motion={} detail={}",
                    key.trainId(), key.carriageIndex(), actorCount, railwaysCount, emittedThisFrame,
                    ticksRun, nullContexts, cached.farSmokePuffs.size(), motion, smokeDetail);
        }
    }

    public static void onRealRailwaysSmokeCancelled(CarriageContraptionEntity entity) {
        long now = System.currentTimeMillis();
        UUID uuid = entity.getUUID();
        Long last = REAL_SMOKE_CANCEL_DIAG_LAST.get(uuid);
        if (last == null || now - last >= 1000L) {
            REAL_SMOKE_CANCEL_DIAG_LAST.put(uuid, now);
            LOGGER.info("[FarTrainDiag][smoke] real-cancel uuid={} pos={} suppressed={}",
                    uuid, entity.position(), isLiveEntitySuppressed(entity));
        }
    }

    /**
     * Near-ready custom carriages keep their body/track rendering in the main
     * framebuffer at AFTER_TRIPWIRE_BLOCKS. Their smoke must use the same
     * framebuffer and be submitted after those opaque layers (and after DH
     * fade), otherwise it is faded by DH's LOD fade or overwritten by the
     * near body/tracks. Use an explicit VertexBuffer with the same shader /
     * uniform / VertexBuffer.draw pattern as drawLayer (proven visible in the
     * near main pass); BufferUploader particle draws proved invisible here.
     */
    private static MeshData buildSmokeMeshForGroup(List<FarSmokePuff> puffs, ClientLevel level,
                                                    Vector3f left, Vector3f up, Vec3 cameraPos,
                                                    long now, boolean particleFormat) {
        BufferBuilder builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS,
                particleFormat ? DefaultVertexFormat.PARTICLE : DefaultVertexFormat.POSITION_TEX_COLOR);
        for (FarSmokePuff puff : puffs) {
            float age = (float) (now - puff.birthNanos) / (float) puff.lifetimeNanos;
            age = Mth.clamp(age, 0.0F, 1.0F);
            float size = Mth.lerp((float) Math.sqrt(age), puff.startSize, puff.endSize) * 0.5F;
            float hSize = size * puff.aspect;
            float alpha = puff.alpha * (1.0F - age * age);
            int frames = Math.max(1, puff.frameCount);
            int frame = Mth.clamp((int) (age * frames), 0, frames - 1);
            float v0 = frame / (float) frames;
            float v1 = (frame + 1.0F) / frames;
            double time = (now - puff.birthNanos) * 1.0E-9;
            // Compute the billboard center with scalars: this runs for every
            // puff every frame, so avoid allocating intermediate Vec3s.
            double centerX;
            double centerY;
            double centerZ;
            if (puff.tracked) {
                // Railways TemporaryData.moveParticles() pins tracked
                // ChimneyPushParticle position to the chimney; no free drift.
                centerX = puff.origin.x;
                centerY = puff.origin.y;
                centerZ = puff.origin.z;
            } else {
                double bob = Math.sin(puff.seed + time * 0.7) * 0.08;
                centerX = puff.origin.x + puff.velocity.x * time + left.x * bob;
                centerY = puff.origin.y + puff.velocity.y * time + left.y * bob;
                centerZ = puff.origin.z + puff.velocity.z * time + left.z * bob;
            }
            int light = 0;
            if (particleFormat) {
                long lightKey = BlockPos.asLong(Mth.floor(centerX), Mth.floor(centerY), Mth.floor(centerZ));
                if (puff.lightBlockKey != lightKey) {
                    puff.lightBlockKey = lightKey;
                    puff.cachedLight = farLight(level, centerX, centerY, centerZ);
                }
                light = puff.cachedLight;
            }
            float cx = (float) (centerX - cameraPos.x);
            float cy = (float) (centerY - cameraPos.y);
            float cz = (float) (centerZ - cameraPos.z);
            if (particleFormat) {
                addSmokeVertex(builder, cx - left.x * size - up.x * hSize, cy - left.y * size - up.y * hSize,
                        cz - left.z * size - up.z * hSize, 0.0F, v1, alpha, puff.red, puff.green, puff.blue, light);
                addSmokeVertex(builder, cx + left.x * size - up.x * hSize, cy + left.y * size - up.y * hSize,
                        cz + left.z * size - up.z * hSize, 1.0F, v1, alpha, puff.red, puff.green, puff.blue, light);
                addSmokeVertex(builder, cx + left.x * size + up.x * hSize, cy + left.y * size + up.y * hSize,
                        cz + left.z * size + up.z * hSize, 1.0F, v0, alpha, puff.red, puff.green, puff.blue, light);
                addSmokeVertex(builder, cx - left.x * size + up.x * hSize, cy - left.y * size + up.y * hSize,
                        cz - left.z * size + up.z * hSize, 0.0F, v0, alpha, puff.red, puff.green, puff.blue, light);
            } else {
                addNearSmokeVertex(builder, cx - left.x * size - up.x * hSize, cy - left.y * size - up.y * hSize,
                        cz - left.z * size - up.z * hSize, 0.0F, v1, alpha, puff.red, puff.green, puff.blue);
                addNearSmokeVertex(builder, cx + left.x * size - up.x * hSize, cy + left.y * size - up.y * hSize,
                        cz + left.z * size - up.z * hSize, 1.0F, v1, alpha, puff.red, puff.green, puff.blue);
                addNearSmokeVertex(builder, cx + left.x * size + up.x * hSize, cy + left.y * size + up.y * hSize,
                        cz + left.z * size + up.z * hSize, 1.0F, v0, alpha, puff.red, puff.green, puff.blue);
                addNearSmokeVertex(builder, cx - left.x * size + up.x * hSize, cy - left.y * size + up.y * hSize,
                        cz - left.z * size + up.z * hSize, 0.0F, v0, alpha, puff.red, puff.green, puff.blue);
            }
        }
        return builder.build();
    }

    private static void renderNearSmokeExplicit(Minecraft mc, ClientLevel level, List<VisibleCarriage> visible,
                                                 Matrix4f baseModelView, Matrix4f projection,
                                                 Vec3 cameraPos, long now) {
        List<FarSmokePuff> puffs = NEAR_SMOKE_PUFFS;
        puffs.clear();
        for (VisibleCarriage render : visible) {
            for (FarSmokePuff puff : render.cached().farSmokePuffs) {
                if (now - puff.birthNanos < puff.lifetimeNanos) {
                    puffs.add(puff);
                }
            }
        }
        if (puffs.isEmpty()) {
            long diagMs = System.currentTimeMillis();
            if (diagMs - lastSmokeRenderDiagMs >= 1000L) {
                lastSmokeRenderDiagMs = diagMs;
                LOGGER.info("[FarTrainDiag][smoke] render pass=near-main-vertexbuffer visible={} puffs=0",
                        visible.size());
            }
            return;
        }
        for (FarSmokePuff puff : puffs) {
            puff.renderSortKey = puff.origin.distanceToSqr(cameraPos);
        }
        puffs.sort((a, b) -> Double.compare(b.renderSortKey, a.renderSortKey));
        Vector3f left = mc.gameRenderer.getMainCamera().getLeftVector();
        Vector3f up = mc.gameRenderer.getMainCamera().getUpVector();
        LinkedHashMap<ResourceLocation, List<FarSmokePuff>> groups = new LinkedHashMap<>();
        for (FarSmokePuff puff : puffs) {
            groups.computeIfAbsent(puff.texture, key -> new ArrayList<>()).add(puff);
        }
        long diagMs = System.currentTimeMillis();
        boolean diag = diagMs - lastSmokeRenderDiagMs >= 1000L;
        if (diag) {
            lastSmokeRenderDiagMs = diagMs;
        }
        int glBefore = diag ? GL11.glGetError() : -1;
        float savedFogStart = RenderSystem.getShaderFogStart();
        float savedFogEnd = RenderSystem.getShaderFogEnd();
        Matrix4f savedModelView = new Matrix4f(RenderSystem.getModelViewMatrix());
        Matrix4f savedProjection = new Matrix4f(RenderSystem.getProjectionMatrix());
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.setShaderFogStart(100000000.0F);
        RenderSystem.setShaderFogEnd(200000000.0F);
        RenderSystem.getModelViewMatrix().set(baseModelView);
        RenderSystem.getProjectionMatrix().set(projection);
        GL11.glColorMask(true, true, true, true);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthFunc(GL11.GL_LEQUAL);
        GL11.glDepthMask(false);
        ShaderInstance shader = null;
        VertexBuffer vertexBuffer = new VertexBuffer(VertexBuffer.Usage.DYNAMIC);
        boolean drawn = false;
        int glAfter = -1;
        int totalVertices = 0;
        try {
            RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
            shader = RenderSystem.getShader();
            if (shader != null) {
                shader.clear();
                shader.setDefaultUniforms(VertexFormat.Mode.QUADS, baseModelView, projection, mc.getWindow());
                shader.apply();
                vertexBuffer.bind();
                for (var groupEntry : groups.entrySet()) {
                    MeshData groupMesh = buildSmokeMeshForGroup(groupEntry.getValue(), level, left, up, cameraPos, now, false);
                    if (groupMesh == null) {
                        continue;
                    }
                    RenderSystem.setShaderTexture(0, groupEntry.getKey());
                    int groupVertices = groupMesh.drawState().vertexCount();
                    vertexBuffer.upload(groupMesh);
                    vertexBuffer.draw();
                    totalVertices += groupVertices;
                    drawn = true;
                }
            }
            if (diag) {
                glAfter = GL11.glGetError();
            }
        } finally {
            VertexBuffer.unbind();
            vertexBuffer.close();
            if (shader != null) {
                shader.clear();
            }
            RenderSystem.getModelViewMatrix().set(savedModelView);
            RenderSystem.getProjectionMatrix().set(savedProjection);
            RenderSystem.setShaderFogStart(savedFogStart);
            RenderSystem.setShaderFogEnd(savedFogEnd);
            GL11.glDepthMask(true);
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glEnable(GL11.GL_CULL_FACE);
            RenderSystem.depthMask(true);
            RenderSystem.enableDepthTest();
            RenderSystem.disableBlend();
            RenderSystem.enableCull();
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        }
        if (diag) {
            int[] vp = new int[4];
            GL11.glGetIntegerv(GL11.GL_VIEWPORT, vp);
            int fbo = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
            LOGGER.info("[FarTrainDiag][smoke] render pass=near-main-vertexbuffer visible={} puffs={} vertices={} drawn={} shader={} glBefore={} glAfter={} fbo={} viewport=[{}] depthFunc={} depthMask={} blend={}",
                    visible.size(), puffs.size(), totalVertices, drawn,
                    shader == null ? "null" : shader.getName(), glBefore, glAfter, fbo,
                    vp[0] + "," + vp[1] + "," + vp[2] + "," + vp[3],
                    GL11.glGetInteger(GL11.GL_DEPTH_FUNC), GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK),
                    GL11.glIsEnabled(GL11.GL_BLEND));
        }
    }

    private static void renderFarSmoke(Minecraft mc, ClientLevel level, List<VisibleCarriage> visible,
                                       Matrix4f baseModelView, Matrix4f projection, Vec3 cameraPos,
                                       long now, boolean farPass) {
        long profCollect = System.nanoTime();
        long diagMs = System.currentTimeMillis();
        boolean smokeDiag = diagMs - lastSmokeRenderDiagMs >= 1000L;
        if (smokeDiag) {
            lastSmokeRenderDiagMs = diagMs;
        }
        List<FarSmokePuff> puffs = FAR_SMOKE_PUFFS;
        puffs.clear();
        StringBuilder carriagePuffs = smokeDiag ? new StringBuilder() : null;
        for (VisibleCarriage render : visible) {
            if (smokeDiag) {
                carriagePuffs.append("[train=").append(render.view().trainId())
                        .append(",idx=").append(render.view().carriageIndex())
                        .append(",puffs=").append(render.cached().farSmokePuffs.size()).append("]");
            }
            for (FarSmokePuff puff : render.cached().farSmokePuffs) {
                if (now - puff.birthNanos < puff.lifetimeNanos) {
                    puffs.add(puff);
                }
            }
        }
        if (puffs.isEmpty()) {
            if (smokeDiag) {
                LOGGER.info("[FarTrainDiag][smoke] render pass={} visible={} puffs=0 carriagePuffs={} camera={}",
                        farPass ? "far" : "near", visible.size(), carriagePuffs, cameraPos);
            }
            return;
        }
        for (FarSmokePuff puff : puffs) {
            puff.renderSortKey = puff.origin.distanceToSqr(cameraPos);
        }
        puffs.sort((a, b) -> Double.compare(b.renderSortKey, a.renderSortKey));
        Vector3f left = mc.gameRenderer.getMainCamera().getLeftVector();
        Vector3f up = mc.gameRenderer.getMainCamera().getUpVector();
        LinkedHashMap<ResourceLocation, List<FarSmokePuff>> groups = new LinkedHashMap<>();
        for (FarSmokePuff puff : puffs) {
            groups.computeIfAbsent(puff.texture, key -> new ArrayList<>()).add(puff);
        }
        FarTrainProfiler.record(FarTrainProfiler.SMOKE_COLLECT, System.nanoTime() - profCollect);
        int glBefore = smokeDiag ? GL11.glGetError() : -1;
        int[] vpBefore = new int[4];
        int fboBefore = -1;
        if (smokeDiag) {
            GL11.glGetIntegerv(GL11.GL_VIEWPORT, vpBefore);
            fboBefore = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
        }
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        if (farPass) {
            // Inside DH's own pass its raw GL state and the GlStateManager cache
            // are out of sync; force the exact state needed by the smoke draw.
            GL11.glColorMask(true, true, true, true);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glDepthFunc(SMOKE_DIAG_NODEPTH ? GL11.GL_ALWAYS
                    : (SMOKE_DIAG_LEQUAL ? GL11.GL_LEQUAL : GL11.GL_GEQUAL));
            GL11.glDepthMask(false);
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
        } else {
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableCull();
            RenderSystem.enableDepthTest();
            DistantHorizonsTrackHook.applyNearTrackGlState();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.depthMask(false);
        }
        // BufferUploader.drawWithShader() re-reads RenderSystem's cached
        // model-view/projection matrices and VertexBuffer.drawWithShader()
        // re-applies them, overwriting any uniforms set directly on the
        // ShaderInstance. Temporarily install the matrices of THIS pass (DH
        // reverse-Z matrices in the Far pass, main matrices in the Near pass).
        Matrix4f savedModelView = new Matrix4f(RenderSystem.getModelViewMatrix());
        Matrix4f savedProjection = new Matrix4f(RenderSystem.getProjectionMatrix());
        RenderSystem.getModelViewMatrix().set(baseModelView);
        RenderSystem.getProjectionMatrix().set(projection);
        LightTexture lightTexture = mc.gameRenderer.lightTexture();
        ShaderInstance shader = null;
        boolean drawn = false;
        int glAfter = -1;
        int totalVertices = 0;
        try {
            lightTexture.turnOnLightLayer();
            RenderSystem.setShader(GameRenderer::getParticleShader);
            shader = RenderSystem.getShader();
            if (shader != null) {
                for (var groupEntry : groups.entrySet()) {
                    long profBuild = System.nanoTime();
                    MeshData groupMesh = buildSmokeMeshForGroup(groupEntry.getValue(), level, left, up, cameraPos, now, true);
                    FarTrainProfiler.record(FarTrainProfiler.SMOKE_BUILD, System.nanoTime() - profBuild);
                    if (groupMesh == null) {
                        continue;
                    }
                    RenderSystem.setShaderTexture(0, groupEntry.getKey());
                    int groupVertices = groupMesh.drawState().vertexCount();
                    long profDraw = System.nanoTime();
                    BufferUploader.drawWithShader(groupMesh);
                    FarTrainProfiler.record(FarTrainProfiler.SMOKE_DRAW, System.nanoTime() - profDraw);
                    totalVertices += groupVertices;
                    drawn = true;
                }
            }
            if (farPass && SMOKE_DEPTH_FOOTPRINT && shader != null && drawn) {
                // Depth-only footprint pass: write the nearest smoke depth so
                // DH's later cloud/transparent/fog/apply passes see the smoke
                // pixels as real drawn geometry. Colour is masked off, so this
                // pass is invisible. The mesh is rebuilt because
                // BufferUploader.drawWithShader() releases the MeshData buffer
                // it was handed (reusing it throws "Buffer is no longer valid").
                long profFootprint = System.nanoTime();
                GL11.glColorMask(false, false, false, false);
                GL11.glDepthMask(true);
                GL11.glDepthFunc(GL11.GL_GEQUAL);
                GL11.glEnable(GL11.GL_DEPTH_TEST);
                for (var groupEntry : groups.entrySet()) {
                    RenderSystem.setShaderTexture(0, groupEntry.getKey());
                    MeshData footprintMesh = buildSmokeMeshForGroup(groupEntry.getValue(), level, left, up, cameraPos, now, true);
                    if (footprintMesh == null) {
                        continue;
                    }
                    FarTrainProfiler.record(FarTrainProfiler.SMOKE_BUILD, System.nanoTime() - profFootprint);
                    profFootprint = System.nanoTime();
                    BufferUploader.drawWithShader(footprintMesh);
                    FarTrainProfiler.record(FarTrainProfiler.SMOKE_DRAW, System.nanoTime() - profFootprint);
                    profFootprint = System.nanoTime();
                }
                GL11.glColorMask(true, true, true, true);
                GL11.glDepthMask(false);
                GL11.glDepthFunc(GL11.GL_GEQUAL);
            }
            if (smokeDiag) {
                glAfter = GL11.glGetError();
                FarSmokePuff diagPuff = puffs.get(0);
                float diagAlpha = -1.0F;
                float minAlpha = Float.MAX_VALUE;
                float maxAlpha = 0.0F;
                float minAge = 1.0F;
                float maxAge = 0.0F;
                for (FarSmokePuff candidate : puffs) {
                    float ca = Math.min(1.0F, Math.max(0.0F, (float) (now - candidate.birthNanos) / (float) candidate.lifetimeNanos));
                    float a = candidate.alpha * (1.0F - ca * ca);
                    minAlpha = Math.min(minAlpha, a);
                    maxAlpha = Math.max(maxAlpha, a);
                    minAge = Math.min(minAge, ca);
                    maxAge = Math.max(maxAge, ca);
                    if (a > diagAlpha) {
                        diagAlpha = a;
                        diagPuff = candidate;
                    }
                }
                FarSmokePuff first = diagPuff;
                float age = (float) (now - first.birthNanos) / (float) first.lifetimeNanos;
                age = Math.min(1.0F, Math.max(0.0F, age));
                float size = Mth.lerp((float) Math.sqrt(age), first.startSize, first.endSize) * 0.5F;
                float alpha = first.alpha * (1.0F - age * age);
                double time = (now - first.birthNanos) * 1.0E-9;
                Vec3 firstCenter = first.origin.add(first.velocity.scale(time));
                float rcx = (float) (firstCenter.x - cameraPos.x);
                float rcy = (float) (firstCenter.y - cameraPos.y);
                float rcz = (float) (firstCenter.z - cameraPos.z);
                Vector4f clip = new Vector4f(rcx, rcy, rcz, 1.0F);
                clip.mul(baseModelView);
                clip.mul(projection);
                float ndcX = clip.w != 0.0F ? clip.x / clip.w : Float.NaN;
                float ndcY = clip.w != 0.0F ? clip.y / clip.w : Float.NaN;
                float ndcZ = clip.w != 0.0F ? clip.z / clip.w : Float.NaN;
                int fbW = mc.getWindow().getWidth();
                int fbH = mc.getWindow().getHeight();
                float screenX = (ndcX * 0.5F + 0.5F) * fbW;
                float screenY = (ndcY * 0.5F + 0.5F) * fbH;
                int[] vpAfter = new int[4];
                GL11.glGetIntegerv(GL11.GL_VIEWPORT, vpAfter);
                LOGGER.info("[FarTrainDiag][smoke] render pass={} visible={} puffs={} vertices={} drawn={} shader={} shaderNull={} texture={} textureOk={} glBefore={} glAfter={} fboBefore={} fboAfter={} viewportBefore=[{}] viewportAfter=[{}] depthFunc={} depthMask={} blend={} program={} window=[{},{}] ageRange=[{},{}] alphaRange=[{},{}] carriagePuffs={} clearestPuff[origin={},center={},dist={},age={},size={},alpha={},velocity={},frame={},rel=({},{},{}),clip=({},{},{},{}),ndc=({},{},{}),screen=({},{})]",
                        farPass ? "far-before-clouds" : "near", visible.size(), puffs.size(),
                        totalVertices, drawn,
                        shader == null ? "null" : shader.getName(), shader == null,
                        FAR_SMOKE_TEXTURE, mc.getTextureManager().getTexture(FAR_SMOKE_TEXTURE) != null,
                        glBefore, glAfter, fboBefore, GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING),
                        vpBefore[0] + "," + vpBefore[1] + "," + vpBefore[2] + "," + vpBefore[3],
                        vpAfter[0] + "," + vpAfter[1] + "," + vpAfter[2] + "," + vpAfter[3],
                        GL11.glGetInteger(GL11.GL_DEPTH_FUNC), GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK),
                        GL11.glIsEnabled(GL11.GL_BLEND), GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM), fbW, fbH,
                        minAge, maxAge, minAlpha, maxAlpha, carriagePuffs, first.origin, firstCenter,
                        firstCenter.distanceTo(cameraPos), age, size, alpha, first.velocity,
                        (int) (Math.min(1.0F, Math.max(0.0F, age)) * 6.0F),
                        rcx, rcy, rcz, clip.x, clip.y, clip.z, clip.w,
                        ndcX, ndcY, ndcZ, screenX, screenY);
                // ---- smoke occlusion diagnostics (1Hz) ----
                int[] scissorBox = new int[4];
                GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, scissorBox);
                int[] viewportOccl = new int[4];
                GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewportOccl);
                float[] depthRange = new float[2];
                GL11.glGetFloatv(GL11.GL_DEPTH_RANGE, depthRange);
                LOGGER.info("[FarTrainDiag][smoke-occlusion] pass={} fbo={} viewport=[{}] scissorEnabled={} scissor=[{}] depthTest={} depthFunc={} depthMask={} depthRange=[{},{}] blend={} blendSrc={} blendDst={} cull={} cullMode={} frontFace={} polyOffsetFill={} program={} shader={} diagNoDepth={} diagLequal={} depthFootprint={} dh[{}] dhConfig={} samples={} timeline={}",
                        farPass ? "far-before-clouds" : "near",
                        GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING),
                        viewportOccl[0] + "," + viewportOccl[1] + "," + viewportOccl[2] + "," + viewportOccl[3],
                        GL11.glIsEnabled(GL11.GL_SCISSOR_TEST),
                        scissorBox[0] + "," + scissorBox[1] + "," + scissorBox[2] + "," + scissorBox[3],
                        GL11.glIsEnabled(GL11.GL_DEPTH_TEST),
                        GL11.glGetInteger(GL11.GL_DEPTH_FUNC),
                        GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK),
                        depthRange[0], depthRange[1],
                        GL11.glIsEnabled(GL11.GL_BLEND),
                        GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB),
                        GL11.glGetInteger(GL14.GL_BLEND_DST_RGB),
                        GL11.glIsEnabled(GL11.GL_CULL_FACE),
                        GL11.glGetInteger(GL11.GL_CULL_FACE_MODE),
                        GL11.glGetInteger(GL11.GL_FRONT_FACE),
                        GL11.glIsEnabled(GL11.GL_POLYGON_OFFSET_FILL),
                        GL20.glGetInteger(GL20.GL_CURRENT_PROGRAM),
                        shader == null ? "null" : shader.getName(),
                        SMOKE_DIAG_NODEPTH, SMOKE_DIAG_LEQUAL, SMOKE_DEPTH_FOOTPRINT,
                        DistantHorizonsTrackHook.dhParamSummary(),
                        DistantHorizonsTrackHook.dhGraphicsConfigSummary(),
                        smokeSampleSummary(puffs, cameraPos, baseModelView, projection, now),
                        DistantHorizonsTrackHook.timelineSummary());
            }
        } finally {
            lightTexture.turnOffLightLayer();
            RenderSystem.getModelViewMatrix().set(savedModelView);
            RenderSystem.getProjectionMatrix().set(savedProjection);
            if (shader != null) {
                shader.clear();
            }
            RenderSystem.depthMask(true);
            RenderSystem.disableBlend();
            RenderSystem.enableCull();
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        }
    }

    private static String smokeSampleSummary(List<FarSmokePuff> puffs, Vec3 cameraPos,
                                             Matrix4f baseModelView, Matrix4f projection, long now) {
        if (puffs.isEmpty()) {
            return "[]";
        }
        // puffs is sorted far -> near at this point.
        FarSmokePuff farthest = puffs.get(0);
        FarSmokePuff nearest = puffs.get(puffs.size() - 1);
        FarSmokePuff brightest = farthest;
        float bestAlpha = -1.0F;
        for (FarSmokePuff puff : puffs) {
            float age = Math.min(1.0F, Math.max(0.0F, (now - puff.birthNanos) / (float) puff.lifetimeNanos));
            float alpha = puff.alpha * (1.0F - age * age);
            if (alpha > bestAlpha) {
                bestAlpha = alpha;
                brightest = puff;
            }
        }
        return "farthest=" + smokeSample(farthest, cameraPos, baseModelView, projection, now)
                + " nearest=" + smokeSample(nearest, cameraPos, baseModelView, projection, now)
                + " brightest=" + smokeSample(brightest, cameraPos, baseModelView, projection, now);
    }

    private static String smokeSample(FarSmokePuff puff, Vec3 cameraPos,
                                      Matrix4f baseModelView, Matrix4f projection, long now) {
        double time = (now - puff.birthNanos) * 1.0E-9;
        double cx = puff.origin.x;
        double cy = puff.origin.y;
        double cz = puff.origin.z;
        if (!puff.tracked) {
            cx += puff.velocity.x * time;
            cy += puff.velocity.y * time;
            cz += puff.velocity.z * time;
        }
        float rx = (float) (cx - cameraPos.x);
        float ry = (float) (cy - cameraPos.y);
        float rz = (float) (cz - cameraPos.z);
        Vector4f clip = new Vector4f(rx, ry, rz, 1.0F);
        clip.mul(baseModelView);
        clip.mul(projection);
        float ndcX = clip.w != 0.0F ? clip.x / clip.w : Float.NaN;
        float ndcY = clip.w != 0.0F ? clip.y / clip.w : Float.NaN;
        float ndcZ = clip.w != 0.0F ? clip.z / clip.w : Float.NaN;
        float windowZ = ndcZ * 0.5F + 0.5F;
        return "[tex=" + puff.texture.getPath()
                + " world=(" + occlFmt(cx) + "," + occlFmt(cy) + "," + occlFmt(cz) + ")"
                + " rel=(" + occlFmt(rx) + "," + occlFmt(ry) + "," + occlFmt(rz) + ")"
                + " clip=(" + occlFmt(clip.x) + "," + occlFmt(clip.y) + "," + occlFmt(clip.z) + "," + occlFmt(clip.w) + ")"
                + " ndc=(" + occlFmt(ndcX) + "," + occlFmt(ndcY) + "," + occlFmt(ndcZ) + ")"
                + " windowZ=" + occlFmt(windowZ) + "]";
    }

    private static String occlFmt(double value) {
        return String.format(java.util.Locale.ROOT, "%.4f", value);
    }

    private static void addNearSmokeVertex(BufferBuilder builder, float x, float y, float z,
                                           float u, float v, float alpha, float red, float green, float blue) {
        builder.addVertex(x, y, z).setUv(u, v).setColor(red, green, blue, alpha);
    }

    private static void addSmokeVertex(BufferBuilder builder, float x, float y, float z,
                                       float u, float v, float alpha, float red, float green, float blue, int light) {
        builder.addVertex(x, y, z).setUv(u, v).setColor(red, green, blue, alpha).setLight(light);
    }

    private static void renderFarActors(Minecraft mc, ClientLevel level, FarTrainSync snapshot,
                                        List<VisibleCarriage> visible,
                                        Matrix4f baseModelView, Matrix4f projection, Vec3 cameraPos, long now,
                                        double maxDistanceSqr, Matrix4f clipFromWorld, boolean farPass) {
        if (!VisualizationManager.supportsVisualization(level)) {
            return;
        }
        boolean renderedAny = false;
        MultiBufferSource.BufferSource source = mc.renderBuffers().bufferSource();
        // Actors bake their vertices with ContraptionMatrices.getViewProjection(),
        // which already contains the camera-relative pose. BufferSource.endBatch
        // would otherwise apply RenderSystem's world model-view a second time and
        // move the actors off-screen. Flush with identity model-view and the same
        // projection/depth buffer as the carriage body, then restore.
        Matrix4f savedModelView = new Matrix4f(RenderSystem.getModelViewMatrix());
        Matrix4f savedProjection = new Matrix4f(RenderSystem.getProjectionMatrix());
        RenderSystem.getModelViewMatrix().identity();
        RenderSystem.getProjectionMatrix().set(projection);
        try {
        // The per-pass visible list has already been filtered by readiness,
        // distance, live takeover and the view frustum. Using it here avoids
        // rendering actors for off-screen or out-of-range carriages.
        for (VisibleCarriage visibleEntry : visible) {
            FarTrainSync.CarriageSnapshot view = visibleEntry.view();
            CachedCarriage cached = visibleEntry.cached();
            PoseSample pose = visibleEntry.pose();
            double distanceSqr = view.position().distanceToSqr(cameraPos);
            try {
                CarriageContraptionEntity carrier = cached.model.carrier;
                carrier.validForRender = true;
                carrier.firstPositionUpdate = false;
                carrier.setPos(pose.position);
                carrier.xo = pose.position.x;
                carrier.yo = pose.position.y;
                carrier.zo = pose.position.z;
                carrier.yaw = pose.yaw;
                carrier.pitch = pose.pitch;
                carrier.prevYaw = pose.yaw;
                carrier.prevPitch = pose.pitch;
                carrier.setYRot(pose.yaw);
                carrier.setXRot(pose.pitch);
                carrier.setOldPosAndRot();
                Vec3 previousPosition = cached.pose.sample(now - 50_000_000L).position;
                Vec3 motion = pose.position.subtract(previousPosition);
                long profContext = System.nanoTime();
                refreshActorContexts(carrier, level, motion, false);
                FarTrainProfiler.record(FarTrainProfiler.ACTOR_CONTEXT, System.nanoTime() - profContext);
                CarriageKey actorDiagKey = new CarriageKey(view.trainId(), view.carriageIndex());
                long profTick = System.nanoTime();
                updateFarRailwaysSmoke(cached, level, pose, motion, now, actorDiagKey);
                FarTrainProfiler.record(FarTrainProfiler.SMOKE_TICK, System.nanoTime() - profTick);
                var renderer = mc.getEntityRenderDispatcher().getRenderer(carrier);
                long actorNow = System.currentTimeMillis();
                boolean diagActors = actorNow - ACTOR_DIAG_LAST.getOrDefault(actorDiagKey, 0L) >= 1000L;
                if (diagActors) {
                    ACTOR_DIAG_LAST.put(actorDiagKey, actorNow);
                    int actorCount = 0;
                    int worldCount = 0;
                    int nonNullContext = 0;
                    StringBuilder actorDetail = new StringBuilder();
                    if (carrier.getContraption() != null) {
                        for (var entry : carrier.getContraption().getActors()) {
                            actorCount++;
                            if (entry.getRight() != null) {
                                nonNullContext++;
                                if (entry.getRight().world != null) {
                                    worldCount++;
                                }
                                var behaviour = com.simibubi.create.api.behaviour.movement.MovementBehaviour.REGISTRY.get(entry.getLeft().state());
                                actorDetail.append("[state=").append(entry.getLeft().state().getBlock())
                                        .append(",behaviour=").append(behaviour == null ? "null" : behaviour.getClass().getSimpleName())
                                        .append(",world=").append(entry.getRight().world != null)
                                        .append(",pos=").append(entry.getRight().position)
                                        .append(",blockEntity=").append(entry.getRight().blockEntityData != null)
                                        .append(",tempData=").append(entry.getRight().temporaryData == null ? "null" : entry.getRight().temporaryData.getClass().getSimpleName())
                                        .append(",hidden=").append(carrier.getContraption().isHiddenInPortal(entry.getLeft().pos()))
                                        .append("]");
                            }
                        }
                    }
                    LOGGER.info("[FarTrainDiag][actors] BEFORE train={} idx={} contraption={} actors={} contexts={} withWorld={} valid={} first={} removed={} renderer={} farPass={} dist={} detail={}",
                            view.trainId(), view.carriageIndex(), carrier.getContraption() != null,
                            actorCount, nonNullContext, worldCount, carrier.validForRender,
                            carrier.firstPositionUpdate, carrier.isRemoved(),
                            renderer == null ? "null" : renderer.getClass().getName(), farPass, Math.sqrt(distanceSqr), actorDetail);
                }
                if (!(renderer instanceof CarriageContraptionEntityRenderer carriageRenderer)) {
                    if (diagActors) {
                        LOGGER.info("[FarTrainDiag][actors] SKIP train={} idx={} reason=renderer-type",
                                view.trainId(), view.carriageIndex());
                    }
                    continue;
                }
                PoseStack actorPose = new PoseStack();
                Matrix4f viewMatrix = new Matrix4f(baseModelView);
                viewMatrix.translate((float) (pose.position.x - cameraPos.x),
                        (float) (pose.position.y - cameraPos.y),
                        (float) (pose.position.z - cameraPos.z));
                actorPose.mulPose(viewMatrix);
                CountingBufferSource counting = new CountingBufferSource(source);
                FORCING_DUMMY_ACTORS.set(true);
                long profRender = System.nanoTime();
                try {
                    carriageRenderer.render(carrier, 0.0F, 1.0F, actorPose, counting,
                            farLight(level, pose.position));
                } finally {
                    FORCING_DUMMY_ACTORS.set(false);
                    IN_ACTOR_RENDERING.set(false);
                    FarTrainProfiler.record(FarTrainProfiler.ACTOR_RENDER, System.nanoTime() - profRender);
                }
                if (diagActors) {
                    LOGGER.info("[FarTrainDiag][actors] AFTER train={} idx={} called=true bufferRequests={} vertices={}",
                            view.trainId(), view.carriageIndex(), counting.requests, counting.vertices);
                }
                renderedAny = true;
            } catch (Throwable throwable) {
                LOGGER.warn("[FarTrainDiag][actors] EXCEPTION train={} idx={}", view.trainId(),
                        view.carriageIndex(), throwable);
                if (!loggedFailure) {
                    loggedFailure = true;
                }
            }
        }
        long profCoupling = System.nanoTime();
        boolean couplingsRendered = renderFarCouplings(level, snapshot, baseModelView, cameraPos,
                source, now, maxDistanceSqr, clipFromWorld, farPass);
        FarTrainProfiler.record(FarTrainProfiler.COUPLING, System.nanoTime() - profCoupling);
        if (renderedAny || couplingsRendered) {
            if (farPass) {
                // Couplings (and the far actors flushed through the same
                // BufferSource) use RenderType.solid()/vanilla shaders which
                // sample the lightmap at the vertices' UV2 light coordinates.
                // Inside the DH generic pass the vanilla lightmap is not
                // bound, so .light(...) on the SuperByteBuffer had no effect.
                // Bind it for the far flush and restore it afterwards.
                LightTexture lightTexture = mc.gameRenderer.lightTexture();
                lightTexture.turnOnLightLayer();
                try {
                    source.endBatch();
                } finally {
                    lightTexture.turnOffLightLayer();
                }
            } else {
                source.endBatch();
            }
        }
        } finally {
            RenderSystem.getModelViewMatrix().set(savedModelView);
            RenderSystem.getProjectionMatrix().set(savedProjection);
        }
    }

    /**
     * Create's native CarriageCouplingRenderer only draws couplings whose anchor is
     * within 64 blocks of the camera, and it reads live carriage entities that are
     * outside tracking range once the far renderer takes over. Draw the couplings
     * for our delayed-pose carriages here instead, reusing Create's coupling head
     * and cable models. Called while renderFarActors has RenderSystem's model-view
     * identity and projection set to this pass, so vertices baked from
     * baseModelView are not transformed twice.
     */
    private static boolean renderFarCouplings(ClientLevel level, FarTrainSync snapshot, Matrix4f baseModelView,
                                              Vec3 cameraPos, MultiBufferSource.BufferSource source, long now,
                                              double maxDistanceSqr, Matrix4f clipFromWorld, boolean farPass) {
        Map<CarriageKey, VisibleCarriage> mine = new HashMap<>();
        for (FarTrainSync.CarriageSnapshot view : snapshot.carriages()) {
            CarriageKey key = new CarriageKey(view.trainId(), view.carriageIndex());
            CachedCarriage cached = CACHE.get(key);
            if (cached == null) {
                continue;
            }
            boolean actorsNear = cached.readiness == READINESS_NEAR;
            if (actorsNear == farPass) {
                continue;
            }
            double distanceSqr = view.position().distanceToSqr(cameraPos);
            if (distanceSqr > maxDistanceSqr) {
                continue;
            }
            // Couplings are drawn by this custom renderer for every cached
            // carriage pair beyond Create's 64-block native radius, including
            // live carriages whose body is still rendered natively. Both sides
            // use the same delayed pose as the custom body renderer, which is
            // already lag-matched to the native carriage interpolation.
            AABB bounds = new AABB(view.position().x - cached.model.radiusXZ,
                    view.position().y + cached.model.minYOffset,
                    view.position().z - cached.model.radiusXZ,
                    view.position().x + cached.model.radiusXZ,
                    view.position().y + cached.model.maxYOffset,
                    view.position().z + cached.model.radiusXZ);
            if (clipFromWorld != null
                    && !FarTrackCuller.isVisible(clipFromWorld, bounds.inflate(2.0, 3.0, 2.0))) {
                continue;
            }
            mine.put(key, new VisibleCarriage(view, cached, cached.pose.sample(now)));
        }
        if (mine.size() < 2) {
            return false;
        }
        // Refresh coupling anchors from the same delayed pose used to draw the
        // carriages, including carriages that were only included in this pass.
        for (VisibleCarriage entry : mine.values()) {
            PoseSample pose = entry.pose();
            for (BogeyModel bogey : entry.cached().model.bogeys) {
                bogey.applyAngles(now);
                // OrientedContraptionEntity.getViewYRot() returns -yaw while
                // getViewXRot() returns pitch; CarriageCouplingRenderer feeds
                // those view angles into updateCouplingAnchor. Feeding the raw
                // pose.yaw here mirrors the carriage sideways and makes the
                // coupler anchors rotate away from the carriage ends.
                bogey.bogey.updateCouplingAnchor(pose.position, pose.pitch, -pose.yaw,
                        entry.view().bogeySpacing(), 1.0F, bogey.index == 0);
            }
        }
        PoseStack ms = new PoseStack();
        ms.mulPose(baseModelView);
        BlockState air = Blocks.AIR.defaultBlockState();
        VertexConsumer vertexConsumer = null;
        boolean rendered = false;
        float margin = 3.0F / 16.0F;
        for (VisibleCarriage entry : mine.values()) {
            FarTrainSync.CarriageSnapshot view = entry.view();
            VisibleCarriage next = mine.get(new CarriageKey(view.trainId(), view.carriageIndex() + 1));
            if (next == null) {
                continue;
            }
            List<BogeyModel> firstBogeys = entry.cached().model.bogeys;
            List<BogeyModel> secondBogeys = next.cached().model.bogeys;
            if (firstBogeys.isEmpty() || secondBogeys.isEmpty()) {
                continue;
            }
            CarriageBogey bogey1 = firstBogeys.get(firstBogeys.size() - 1).bogey;
            CarriageBogey bogey2 = secondBogeys.get(0).bogey;
            Vec3 anchor = bogey1.couplingAnchors.getSecond();
            Vec3 anchor2 = bogey2.couplingAnchors.getFirst();
            if (anchor == null || anchor2 == null) {
                continue;
            }
            // Create's own renderer still draws this coupling when the anchor is
            // within 64 blocks of the camera and the live entity is present.
            if (anchor.closerThan(cameraPos, 64.0) && liveEntity(view) != null) {
                continue;
            }
            double diffX = anchor2.x - anchor.x;
            double diffY = anchor2.y - anchor.y;
            double diffZ = anchor2.z - anchor.z;
            float yRot = (float) (Math.atan2(diffZ, diffX) * 180.0 / Math.PI) + 90.0F;
            float xRot = (float) (Math.atan2(diffY, Math.sqrt(diffX * diffX + diffZ * diffZ))
                    * 180.0 / Math.PI);
            double offsetZ1 = 0.0;
            double offsetZ2 = 0.0;
            Object type1 = railwaysField(bogey1, bogey1.getClass(), "type");
            if (type1 instanceof AbstractBogeyBlock<?> block1) {
                offsetZ1 = block1.getConnectorAnchorOffset(bogey1.isUpsideDown()).z;
            }
            Object type2 = railwaysField(bogey2, bogey2.getClass(), "type");
            if (type2 instanceof AbstractBogeyBlock<?> block2) {
                offsetZ2 = block2.getConnectorAnchorOffset(bogey2.isUpsideDown()).z;
            }
            double anchorDistance = anchor2.distanceTo(anchor);
            double couplingDistance;
            Train train = CreateClient.RAILWAYS.trains.get(view.trainId());
            if (train != null && view.carriageIndex() < train.carriageSpacing.size()) {
                couplingDistance = train.carriageSpacing.get(view.carriageIndex())
                        - 2.0 * margin - offsetZ1 - offsetZ2;
            } else {
                couplingDistance = anchorDistance - 2.0 * margin;
            }
            int couplingSegments = (int) Math.round(couplingDistance * 4.0);
            if (couplingSegments < 1) {
                couplingSegments = 1;
            }
            double stretch = ((anchorDistance - 2.0 * margin) * 4.0) / couplingSegments;
            if (!(stretch >= 0.05)) {
                stretch = 0.05;
            }
            int light = farLight(level, entry.pose().position);
            int light2 = farLight(level, next.pose().position);
            if (vertexConsumer == null) {
                vertexConsumer = source.getBuffer(RenderType.solid());
            }
            ms.pushPose();
            ms.pushPose();
            ms.translate(anchor.x - cameraPos.x, anchor.y - cameraPos.y, anchor.z - cameraPos.z);
            CachedBuffers.partial(AllPartialModels.TRAIN_COUPLING_HEAD, air)
                    .rotateYDegrees(-yRot)
                    .rotateXDegrees(xRot)
                    .light(light)
                    .renderInto(ms, vertexConsumer);
            for (int j = 0; j < couplingSegments; j++) {
                CachedBuffers.partial(AllPartialModels.TRAIN_COUPLING_CABLE, air)
                        .rotateYDegrees(-yRot + 180.0F)
                        .rotateXDegrees(-xRot)
                        .translate(0.0F, 0.0F, margin + 2.0F / 16.0F)
                        .scale(1.0F, 1.0F, (float) stretch)
                        .translate(0.0F, 0.0F, j / 4.0F)
                        .light(light)
                        .renderInto(ms, vertexConsumer);
            }
            ms.popPose();
            ms.pushPose();
            ms.translate(anchor2.x - cameraPos.x, anchor2.y - cameraPos.y, anchor2.z - cameraPos.z);
            CachedBuffers.partial(AllPartialModels.TRAIN_COUPLING_HEAD, air)
                    .rotateYDegrees(-yRot + 180.0F)
                    .rotateXDegrees(-xRot)
                    .light(light2)
                    .renderInto(ms, vertexConsumer);
            ms.popPose();
            ms.popPose();
            rendered = true;
        }
        return rendered;
    }

    private static int computeReadiness(Minecraft mc, ClientLevel level, Vec3 position, double radiusXZ) {
        int y = Mth.clamp((int) Math.floor(position.y),
                level.getMinBuildHeight(), level.getMaxBuildHeight() - 1);
        int minChunkX = Mth.floor((position.x - radiusXZ) / 16.0);
        int maxChunkX = Mth.floor((position.x + radiusXZ) / 16.0);
        int minChunkZ = Mth.floor((position.z - radiusXZ) / 16.0);
        int maxChunkZ = Mth.floor((position.z + radiusXZ) / 16.0);
        int total = 0;
        int ready = 0;
        for (int cx = minChunkX; cx <= maxChunkX; cx++) {
            for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                total++;
                if (level.getChunkSource().getChunkNow(cx, cz) != null
                        && mc.levelRenderer.isSectionCompiled(new BlockPos(cx << 4, y, cz << 4))) {
                    ready++;
                }
            }
        }
        // A carriage straddling a compiled and an unloaded chunk is drawn as
        // one model in the main Near pass. Drawing it in either pass only once
        // (selected by the sticky readiness flag) avoids both double-draw
        // ghosts and the native-visual disappearance at chunk boundaries.
        return ready == 0 ? READINESS_FAR : READINESS_NEAR;
    }

    private static PoseStack localTransform(CarriageContraptionEntity carrier, PoseSample view) {
        carrier.setPos(view.position);
        carrier.yaw = view.yaw;
        carrier.pitch = view.pitch;
        carrier.prevYaw = view.yaw;
        carrier.prevPitch = view.pitch;
        carrier.setYRot(view.yaw);
        carrier.setXRot(view.pitch);
        carrier.setOldPosAndRot();
        PoseStack poseStack = new PoseStack();
        carrier.applyLocalTransforms(poseStack, 1.0F);
        return poseStack;
    }

    private static void drawLayer(Minecraft mc, Layer layer, Matrix4f modelView, Matrix4f projection,
                                  boolean farPass) {
        long profStart = System.nanoTime();
        RenderType type = layer.type;
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        type.setupRenderState();
        if (farPass) {
            DistantHorizonsTrackHook.applyDepthStateForDh();
        } else {
            DistantHorizonsTrackHook.applyNearTrackGlState();
        }
        ShaderInstance shader = RenderSystem.getShader();
        if (shader == null) {
            type.clearRenderState();
            FarTrainProfiler.record(FarTrainProfiler.LAYER_DRAW, System.nanoTime() - profStart);
            return;
        }
        shader.clear();
        try {
            shader.setDefaultUniforms(type.mode, modelView, projection, mc.getWindow());
            shader.apply();
            layer.buffer.bind();
            layer.buffer.draw();
        } finally {
            VertexBuffer.unbind();
            shader.clear();
            type.clearRenderState();
        }
        FarTrainProfiler.record(FarTrainProfiler.LAYER_DRAW, System.nanoTime() - profStart);
    }

    private static boolean liveCarriageExists(FarTrainSync.CarriageSnapshot view) {
        return liveEntity(view) != null;
    }

    private static int farLight(ClientLevel level, Vec3 position) {
        return farLight(level, position.x, position.y, position.z);
    }

    private static int farLight(ClientLevel level, double x, double y, double z) {
        try {
            int ix = Mth.floor(x);
            int iy = Mth.floor(y);
            int iz = Mth.floor(z);
            if (level.getChunkSource().getChunkNow(ix >> 4, iz >> 4) == null) {
                return LightTexture.FULL_SKY;
            }
            int light = LevelRenderer.getLightColor(level, new BlockPos(ix, iy, iz));
            return light == 0 ? LightTexture.FULL_SKY : light;
        } catch (Throwable ignored) {
            return LightTexture.FULL_SKY;
        }
    }

    private static CarriageModel buildModel(ClientLevel level, FarTrainSync.CarriageSnapshot view) {
        CompoundTag structure = view.structure();
        if (structure == null) {
            return null;
        }
        Contraption contraption;
        try {
            contraption = Contraption.fromNBT(level, structure, false);
        } catch (Throwable throwable) {
            if (!loggedFailure) {
                loggedFailure = true;
                LOGGER.warn("Could not build far carriage prototype model: {}", throwable.toString());
            }
            return null;
        }
        if (!(contraption instanceof CarriageContraption carriageContraption)) {
            return null;
        }
        Contraption generic = contraption;
        CarriageContraptionEntity carrier = CarriageContraptionEntity.create(level, carriageContraption);
        carriageContraption.entity = carrier;
        // The dummy carrier never goes through world entity initialization, so
        // Create's MovementContext.world/position/rotation/motion are null. Prepare
        // the same context fields that AbstractContraptionEntity.tickActors()
        // provides on a real carriage, then run the one-time actor tick that
        // creates temporaryData such as LeverAngles.
        carrier.validForRender = true;
        carrier.firstPositionUpdate = false;
        carrier.setPos(view.position());
        carrier.xo = view.position().x;
        carrier.yo = view.position().y;
        carrier.zo = view.position().z;
        carrier.yaw = view.yaw();
        carrier.pitch = view.pitch();
        carrier.prevYaw = view.yaw();
        carrier.prevPitch = view.pitch();
        carrier.setYRot(view.yaw());
        carrier.setXRot(view.pitch());
        carrier.setOldPosAndRot();
        refreshActorContexts(carrier, level, Vec3.ZERO, true);
        double radiusXZ = 12.0;
        double minYOffset = -6.0;
        double maxYOffset = 8.0;
        if (generic.bounds != null) {
            radiusXZ = Math.max(radiusXZ, Math.max(Math.abs(generic.bounds.minX), Math.abs(generic.bounds.maxX)));
            radiusXZ = Math.max(radiusXZ, Math.max(Math.abs(generic.bounds.minZ), Math.abs(generic.bounds.maxZ)));
            radiusXZ += 4.0;
            minYOffset = Math.min(-4.0, generic.bounds.minY - 2.0);
            maxYOffset = Math.max(6.0, generic.bounds.maxY + 2.0);
        }
        CarriageModel model = new CarriageModel(carrier, view.bogeySpacing(), radiusXZ, minYOffset, maxYOffset);
        ClientContraption clientContraption = generic.getOrCreateClientContraptionLazy();
        var renderWorld = clientContraption.getRenderLevel();
        PoseStack poseStack = new PoseStack();
        int modelLight = farLight(level, view.position());
        for (RenderType type : RenderType.chunkBufferLayers()) {
            try {
                SuperByteBuffer buffer = ContraptionEntityRenderer.getBuffer(generic, renderWorld, type);
                if (buffer.isEmpty()) {
                    continue;
                }
                buffer.reset().disableDiffuse().light(modelLight);
                BufferBuilder builder = Tesselator.getInstance().begin(type.mode, type.format);
                buffer.renderInto(poseStack, new StaticShadeVertexConsumer(builder));
                MeshData mesh = builder.build();
                if (mesh == null) {
                    continue;
                }
                VertexBuffer vertexBuffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
                vertexBuffer.bind();
                vertexBuffer.upload(mesh);
                VertexBuffer.unbind();
                model.layers.add(new Layer(type, vertexBuffer));
            } catch (Throwable throwable) {
                if (!loggedFailure) {
                    loggedFailure = true;
                    LOGGER.warn("Far carriage layer {} failed: {}", type, throwable.toString());
                }
            }
        }
        buildBogeys(level, model, view);
        return model.layers.isEmpty() && model.bogeys.isEmpty() ? null : model;
    }

    private static void buildBogeys(ClientLevel level, CarriageModel model, FarTrainSync.CarriageSnapshot view) {
        if (view.bogeys().isEmpty()) {
            return;
        }
        List<CarriageBogey> parsed = new ArrayList<>(2);
        for (int i = 0; i < view.bogeys().size() && i < 2; i++) {
            FarTrainSync.BogeySnapshot snapshot = view.bogeys().get(i);
            BogeyStyle style = AllBogeyStyles.BOGEY_STYLES.get(snapshot.style());
            BogeySizes.BogeySize size = BogeySizes.all().get(snapshot.size());
            if (style == null || size == null) {
                continue;
            }
            var block = style.getBlockForSize(size);
            if (block == null) {
                continue;
            }
            try {
                parsed.add(new CarriageBogey(block, snapshot.upsideDown(),
                        snapshot.data() == null ? new CompoundTag() : snapshot.data().copy()));
            } catch (Throwable throwable) {
                if (!loggedFailure) {
                    loggedFailure = true;
                    LOGGER.warn("Could not restore far carriage bogey {}: {}", snapshot.style(), throwable.toString());
                }
            }
        }
        if (parsed.isEmpty()) {
            return;
        }
        Carriage bogeyCarriage = new Carriage(parsed.get(0), parsed.size() > 1 ? parsed.get(1) : null,
                view.bogeySpacing());
        List<CarriageBogey> bogeys = new ArrayList<>(2);
        bogeys.add(bogeyCarriage.leadingBogey());
        if (bogeyCarriage.trailingBogey() != null) {
            bogeys.add(bogeyCarriage.trailingBogey());
        }
        for (int bogeyIndex = 0; bogeyIndex < bogeys.size(); bogeyIndex++) {
            CarriageBogey bogey = bogeys.get(bogeyIndex);
            try {
                CaptureSource capture = new CaptureSource();
                PoseStack poseStack = new PoseStack();
                // The bogey VBO is stored in carriage-local coordinates. Its
                // position/rotation is applied at draw time, exactly like the
                // real CarriageContraptionEntityRenderer does.
                bogey.getStyle().render(bogey.getSize(), 1.0F, poseStack, capture,
                        farLight(level, view.position()), OverlayTexture.NO_OVERLAY, 0.0F,
                        bogey.bogeyData, bogey.isUpsideDown());
                List<Layer> layers = capture.finish();
                if (!layers.isEmpty()) {
                    model.bogeys.add(new BogeyModel(bogey, bogeyIndex, view.bogeys().get(bogeyIndex), layers, System.nanoTime()));
                }
            } catch (Throwable throwable) {
                if (!loggedFailure) {
                    loggedFailure = true;
                    LOGGER.warn("Could not build far carriage bogey model: {}", throwable.toString());
                }
            }
        }
    }

    private static final class CaptureSource implements MultiBufferSource {
        private final Map<RenderType, BufferBuilder> builders = new LinkedHashMap<>();
        private final Map<RenderType, VertexConsumer> wrappers = new LinkedHashMap<>();

        @Override
        public VertexConsumer getBuffer(RenderType type) {
            BufferBuilder builder = builders.computeIfAbsent(type,
                    key -> Tesselator.getInstance().begin(key.mode, key.format));
            // BogeyRenderer bakes Catnip SuperByteBuffers with fake diffuse.
            // Discard that already-darkened RGB and apply fixed world shade.
            return wrappers.computeIfAbsent(type, key -> new StaticShadeVertexConsumer(builder, true));
        }

        private List<Layer> finish() {
            List<Layer> result = new ArrayList<>();
            for (Map.Entry<RenderType, BufferBuilder> entry : builders.entrySet()) {
                MeshData mesh = entry.getValue().build();
                if (mesh == null) {
                    continue;
                }
                VertexBuffer buffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
                buffer.bind();
                buffer.upload(mesh);
                VertexBuffer.unbind();
                result.add(new Layer(entry.getKey(), buffer));
            }
            return result;
        }
    }
}
