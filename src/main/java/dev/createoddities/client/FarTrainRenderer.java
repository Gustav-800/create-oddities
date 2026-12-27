package dev.createoddities.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.seibel.distanthorizons.api.DhApi;
import com.simibubi.create.AllBogeyStyles;
import com.simibubi.create.CreateClient;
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
import net.createmod.catnip.render.SuperByteBuffer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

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
    private static boolean loggedFailure;
    private static net.minecraft.resources.ResourceLocation activeDimension;

    private FarTrainRenderer() {
    }

    private record CarriageKey(UUID trainId, int carriageIndex) {
    }

    private static final class CachedCarriage {
        final int structureHash;
        final CarriageModel model;

        CachedCarriage(int structureHash, CarriageModel model) {
            this.structureHash = structureHash;
            this.model = model;
        }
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
        final CarriageBogey bogey;
        final List<Layer> layers;

        BogeyModel(CarriageBogey bogey, List<Layer> layers) {
            this.bogey = bogey;
            this.layers = layers;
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
    }

    public static void renderDeferred(Matrix4f baseModelView, Matrix4f projection,
                                      Vec3 cameraPos, Matrix4f clipFromWorld) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.player == null) {
            return;
        }
        renderCommon(mc, level, baseModelView, projection, cameraPos, clipFromWorld, true);
    }

    public static void renderNear(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_WEATHER) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.player == null) {
            return;
        }
        renderCommon(mc, level, new Matrix4f(event.getModelViewMatrix()), event.getProjectionMatrix(),
                event.getCamera().getPosition(), null, false);
    }

    private static void renderCommon(Minecraft mc, ClientLevel level, Matrix4f baseModelView,
                                     Matrix4f projection, Vec3 cameraPos, Matrix4f clipFromWorld,
                                     boolean farPass) {
        if (!net.neoforged.fml.ModList.get().isLoaded("distanthorizons")
                || !DistantHorizonsTrackLod.isFarRenderingEnabled()) {
            if (!CACHE.isEmpty()) {
                clear();
            }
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
                    cached = new CachedCarriage(view.structureHash(), model);
                    CACHE.put(key, cached);
                } catch (Throwable throwable) {
                    if (!loggedFailure) {
                        loggedFailure = true;
                        LOGGER.warn("Could not build far carriage prototype model: {}", throwable.toString());
                    }
                    CACHE.remove(key);
                }
            }
        }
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
        double takeoverDistanceSqr = Math.pow(renderDistance * 0.70, 2);
        List<FarTrainSync.CarriageSnapshot> visible = new ArrayList<>();
        for (FarTrainSync.CarriageSnapshot view : snapshot.carriages()) {
            CarriageKey key = new CarriageKey(view.trainId(), view.carriageIndex());
            CachedCarriage cached = CACHE.get(key);
            if (cached == null) {
                continue;
            }
            boolean nearReady = isNearReady(mc, level, view);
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
            if (farPass && clipFromWorld != null && !FarTrackCuller.isVisible(clipFromWorld, bounds)) {
                continue;
            }
            visible.add(view);
        }
        for (FarTrainSync.CarriageSnapshot view : visible) {
            CachedCarriage cached = CACHE.get(new CarriageKey(view.trainId(), view.carriageIndex()));
            if (cached == null) {
                continue;
            }
            PoseStack localTransform = localTransform(cached.model.carrier, view);
            Matrix4f modelView = new Matrix4f(baseModelView);
            modelView.translate((float) (view.position().x - cameraPos.x),
                    (float) (view.position().y - cameraPos.y),
                    (float) (view.position().z - cameraPos.z));
            modelView.mul(localTransform.last().pose());
            for (Layer layer : cached.model.layers) {
                drawLayer(mc, layer, modelView, projection, farPass);
            }
            for (BogeyModel bogey : cached.model.bogeys) {
                PoseStack bogeyPose = new PoseStack();
                CarriageContraptionEntityRenderer.translateBogey(bogeyPose, bogey.bogey,
                        cached.model.bogeySpacing, cached.model.carrier.getViewYRot(1.0F),
                        cached.model.carrier.getViewXRot(1.0F), 1.0F);
                Matrix4f bogeyView = new Matrix4f(baseModelView);
                bogeyView.translate((float) (view.position().x - cameraPos.x),
                        (float) (view.position().y - cameraPos.y),
                        (float) (view.position().z - cameraPos.z));
                bogeyView.mul(bogeyPose.last().pose());
                for (Layer layer : bogey.layers) {
                    drawLayer(mc, layer, bogeyView, projection, farPass);
                }
            }
        }
    }

    private static boolean isNearReady(Minecraft mc, ClientLevel level, FarTrainSync.CarriageSnapshot view) {
        BlockPos pos = BlockPos.containing(view.position());
        ChunkPos chunk = new ChunkPos(pos);
        if (level.getChunkSource().getChunkNow(chunk.x, chunk.z) == null) {
            return false;
        }
        int y = Mth.clamp((int) Math.floor(view.position().y),
                level.getMinBuildHeight(), level.getMaxBuildHeight() - 1);
        return mc.levelRenderer.isSectionCompiled(new BlockPos(chunk.getMinBlockX(), y, chunk.getMinBlockZ()));
    }

    private static PoseStack localTransform(CarriageContraptionEntity carrier,
                                           FarTrainSync.CarriageSnapshot view) {
        carrier.setPos(view.position());
        carrier.setYRot(view.yaw());
        carrier.setXRot(view.pitch());
        carrier.setOldPosAndRot();
        PoseStack poseStack = new PoseStack();
        carrier.applyLocalTransforms(poseStack, 1.0F);
        return poseStack;
    }

    private static void drawLayer(Minecraft mc, Layer layer, Matrix4f modelView, Matrix4f projection,
                                  boolean farPass) {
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
    }

    private static boolean liveCarriageExists(FarTrainSync.CarriageSnapshot view) {
        try {
            Train train = CreateClient.RAILWAYS.trains.get(view.trainId());
            if (train == null || view.carriageIndex() >= train.carriages.size()) {
                return false;
            }
            Carriage carriage = train.carriages.get(view.carriageIndex());
            return carriage.anyAvailableEntity() != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static CarriageModel buildModel(ClientLevel level, FarTrainSync.CarriageSnapshot view) {
        CompoundTag structure = view.structure();
        if (structure == null) {
            return null;
        }
        Contraption generic = Contraption.fromNBT(level, structure, false);
        if (!(generic instanceof CarriageContraption carriageContraption)) {
            return null;
        }
        CarriageContraptionEntity carrier = CarriageContraptionEntity.create(level, carriageContraption);
        carriageContraption.entity = carrier;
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
        for (RenderType type : RenderType.chunkBufferLayers()) {
            try {
                SuperByteBuffer buffer = ContraptionEntityRenderer.getBuffer(generic, renderWorld, type);
                if (buffer.isEmpty()) {
                    continue;
                }
                buffer.reset().light(LightTexture.FULL_SKY);
                BufferBuilder builder = Tesselator.getInstance().begin(type.mode, type.format);
                buffer.renderInto(poseStack, builder);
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
        buildBogeys(model, view);
        return model.layers.isEmpty() && model.bogeys.isEmpty() ? null : model;
    }

    private static void buildBogeys(CarriageModel model, FarTrainSync.CarriageSnapshot view) {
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
        for (CarriageBogey bogey : bogeys) {
            try {
                CaptureSource capture = new CaptureSource();
                PoseStack poseStack = new PoseStack();
                // The bogey VBO is stored in carriage-local coordinates. Its
                // position/rotation is applied at draw time, exactly like the
                // real CarriageContraptionEntityRenderer does.
                bogey.getStyle().render(bogey.getSize(), 0.0F, poseStack, capture,
                        LightTexture.FULL_SKY, OverlayTexture.NO_OVERLAY, 1.0F,
                        bogey.bogeyData, bogey.isUpsideDown());
                List<Layer> layers = capture.finish();
                if (!layers.isEmpty()) {
                    model.bogeys.add(new BogeyModel(bogey, layers));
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

        @Override
        public VertexConsumer getBuffer(RenderType type) {
            return builders.computeIfAbsent(type, key -> Tesselator.getInstance().begin(key.mode, key.format));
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
