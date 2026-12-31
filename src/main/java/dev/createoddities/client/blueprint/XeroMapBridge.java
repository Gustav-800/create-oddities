package dev.createoddities.client.blueprint;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Set;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.world.level.ChunkPos;
import org.joml.Matrix4f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Optional bridge to Xaero's World Map (xaeroworldmap).
 *
 * <p>When the mod is installed, the blueprint map draws Xero's own recorded
 * world-map surface textures instead of the abstract elevation grid. All Xero
 * access is reflective so Create Oddities keeps working (falling back to the
 * built-in elevation map) when the mod is absent or its internals change.</p>
 *
 * <p>Xero stores its map as regions of 512x512 blocks. Every region consists
 * of 8x8 leaf textures of 64x64 blocks (64x64 pixels, 1 pixel per block).
 * The bridge always reads the surface layer ({@link Integer#MAX_VALUE}) and
 * only draws inside chunks that the blueprint has already surveyed.</p>
 */
public final class XeroMapBridge {
    private static final Logger LOGGER = LoggerFactory.getLogger("Create Oddities");
    private static final int REGION_BLOCKS = 512;
    private static final int LEAF_BLOCKS = 64;
    private static final int LEAVES_PER_REGION = 8;
    private static final int CHUNK_BLOCKS = 16;
    /**
     * Xero uses {@code Integer.MAX_VALUE} as the cave-layer key of the surface
     * map (see its MapProcessor#getCaveLayer: surface cave start is
     * Integer.MAX_VALUE). We always read that layer, never Xero's currently
     * selected cave-mode layer.
     */
    private static final int SURFACE_CAVE_LAYER = Integer.MAX_VALUE;
    /** Reason string used when requesting Xero to load a region from disk. */
    private static final String REQUEST_REASON = "Create Oddities blueprint map";
    private static final int MAX_LOAD_REQUESTS_PER_FRAME = 2;

    private static final boolean AVAILABLE;
    private static Method getCurrentSession;
    private static Method isUsable;
    private static Method getMapProcessor;
    private static Method isMapWorldUsable;
    private static Method getCurrentWorldId;
    private static Method getLeafMapRegion;
    private static Method regionExists;
    private static Method getMapSaveLoad;
    private static Method isUploadingPaused;
    private static Method getAffectingLoadingCount;
    private static Method isRegionDetectionComplete;
    private static Method requestLoad;
    private static Method requestRefresh;
    private static Method canRequestReload;
    private static Method getLoadState;
    private static Method hasTextures;
    private static Method getTexture;
    private static Method getGlColorTexture;
    private static Method getBrightness;
    private static Field worldMapShaderField;
    private static Method setShaderBrightness;
    private static Method setShaderWithLight;
    private static boolean failureLogged;

    static {
        boolean ok;
        try {
            ClassLoader loader = XeroMapBridge.class.getClassLoader();
            Class<?> session = Class.forName("xaero.map.WorldMapSession", false, loader);
            Class<?> mapProcessor = Class.forName("xaero.map.MapProcessor", false, loader);
            Class<?> mapRegion = Class.forName("xaero.map.region.MapRegion", false, loader);
            Class<?> regionTexture = Class.forName("xaero.map.region.texture.RegionTexture", false, loader);
            Class<?> saveLoad = Class.forName("xaero.map.file.MapSaveLoad", false, loader);

            getCurrentSession = session.getMethod("getCurrentSession");
            isUsable = session.getMethod("isUsable");
            getMapProcessor = session.getMethod("getMapProcessor");

            isMapWorldUsable = mapProcessor.getMethod("isMapWorldUsable");
            getCurrentWorldId = mapProcessor.getMethod("getCurrentWorldId");
            getLeafMapRegion = mapProcessor.getMethod("getLeafMapRegion", int.class, int.class, int.class, boolean.class);
            regionExists = mapProcessor.getMethod("regionExists", int.class, int.class, int.class);
            getMapSaveLoad = mapProcessor.getMethod("getMapSaveLoad");
            isUploadingPaused = mapProcessor.getMethod("isUploadingPaused");
            getAffectingLoadingCount = mapProcessor.getMethod("getAffectingLoadingFrequencyCount");

            isRegionDetectionComplete = saveLoad.getMethod("isRegionDetectionComplete");
            requestLoad = saveLoad.getMethod("requestLoad", mapRegion, String.class, boolean.class);
            requestRefresh = mapRegion.getMethod("requestRefresh", mapProcessor);
            canRequestReload = mapRegion.getMethod("canRequestReload_unsynced");
            getLoadState = mapRegion.getMethod("getLoadState");
            hasTextures = mapRegion.getMethod("hasTextures");
            getTexture = mapRegion.getMethod("getTexture", int.class, int.class);
            getGlColorTexture = regionTexture.getMethod("getGlColorTexture");

            // Xero's map texture stores light in the alpha channel and its own
            // shader renders it opaque (fragColor = vec4(rgb * max(light, Brightness), 1)).
            // Reuse that shader so the map is neither transparent nor mis-lit.
            Class<?> libShaders = Class.forName("xaero.lib.client.graphics.shader.LibShaders", false, loader);
            Class<?> worldMapShader = Class.forName("xaero.lib.client.graphics.shader.WorldMapShader", false, loader);
            worldMapShaderField = libShaders.getField("WORLD_MAP");
            setShaderBrightness = worldMapShader.getMethod("setBrightness", float.class);
            setShaderWithLight = worldMapShader.getMethod("setWithLight", boolean.class);
            getBrightness = mapProcessor.getMethod("getBrightness");
            ok = true;
        } catch (Throwable t) {
            ok = false;
            LOGGER.info("Xaero's World Map bridge not available ({}). Blueprint map will use the built-in elevation map.",
                    t.toString());
        }
        AVAILABLE = ok;
    }

    private XeroMapBridge() {
    }

    public static boolean isAvailable() {
        return AVAILABLE;
    }

    /**
     * Draws Xero's surface map textures for the blueprint view into the map
     * rectangle, restricted to chunks that have already been surveyed by the
     * blueprint (unsurveyed chunks stay blank, exactly like the built-in
     * elevation map). Returns true when Xero's map session is usable and
     * therefore controls the map area (individual tiles may still be loading
     * and appear empty for a moment). Returns false when the built-in
     * elevation fallback should be drawn instead.
     */
    public static boolean render(GuiGraphics graphics, double viewCenterX, double viewCenterZ, double scale,
                                 int mapX, int mapY, int mapSize, Set<Long> surveyedChunks) {
        if (!AVAILABLE) {
            return false;
        }
        try {
            Object session = getCurrentSession.invoke(null);
            if (session == null || !(Boolean) isUsable.invoke(session)) {
                return false;
            }
            Object mapProcessor = getMapProcessor.invoke(session);
            if (mapProcessor == null || !(Boolean) isMapWorldUsable.invoke(mapProcessor)
                    || getCurrentWorldId.invoke(mapProcessor) == null) {
                return false;
            }
            Object saveLoad = getMapSaveLoad.invoke(mapProcessor);
            if (saveLoad == null || !(Boolean) isRegionDetectionComplete.invoke(saveLoad)) {
                return false;
            }

            double halfBlocks = mapSize / (2.0 * Math.max(1.0E-9, scale));
            int minRegX = (int) Math.floor((viewCenterX - halfBlocks) / REGION_BLOCKS);
            int maxRegX = (int) Math.floor((viewCenterX + halfBlocks) / REGION_BLOCKS);
            int minRegZ = (int) Math.floor((viewCenterZ - halfBlocks) / REGION_BLOCKS);
            int maxRegZ = (int) Math.floor((viewCenterZ + halfBlocks) / REGION_BLOCKS);
            float screenCenterX = mapX + mapSize / 2.0F;
            float screenCenterZ = mapY + mapSize / 2.0F;
            int mapRight = mapX + mapSize;
            int mapBottom = mapY + mapSize;
            int chunksPerLeaf = LEAF_BLOCKS / CHUNK_BLOCKS; // 4

            boolean allowRequests = !(Boolean) isUploadingPaused.invoke(mapProcessor)
                    && (Integer) getAffectingLoadingCount.invoke(mapProcessor) < 16;
            int requested = 0;

            Object shaderObject = worldMapShaderField.get(null);
            if (!(shaderObject instanceof ShaderInstance xeroMapShader)) {
                return false;
            }
            setShaderBrightness.invoke(shaderObject, (Float) getBrightness.invoke(mapProcessor));
            setShaderWithLight.invoke(shaderObject, true);

            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShader(() -> xeroMapShader);
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            try {
                for (int regX = minRegX; regX <= maxRegX; regX++) {
                    for (int regZ = minRegZ; regZ <= maxRegZ; regZ++) {
                        Object region = getLeafMapRegion.invoke(mapProcessor, SURFACE_CAVE_LAYER, regX, regZ, false);
                        if (region == null) {
                            if (!(Boolean) regionExists.invoke(mapProcessor, SURFACE_CAVE_LAYER, regX, regZ)) {
                                continue;
                            }
                            region = getLeafMapRegion.invoke(mapProcessor, SURFACE_CAVE_LAYER, regX, regZ, true);
                            if (region == null) {
                                continue;
                            }
                        }
                        if (allowRequests && requested < MAX_LOAD_REQUESTS_PER_FRAME
                                && (Boolean) canRequestReload.invoke(region)) {
                            if (((Byte) getLoadState.invoke(region)) == 2) {
                                requestRefresh.invoke(region, mapProcessor);
                            } else {
                                requestLoad.invoke(saveLoad, region, REQUEST_REASON, true);
                            }
                            requested++;
                        }
                        if (!(Boolean) hasTextures.invoke(region)) {
                            continue;
                        }
                        for (int ox = 0; ox < LEAVES_PER_REGION; ox++) {
                            for (int oz = 0; oz < LEAVES_PER_REGION; oz++) {
                                Object texture = getTexture.invoke(region, ox, oz);
                                if (texture == null) {
                                    continue;
                                }
                                int glId = (Integer) getGlColorTexture.invoke(texture);
                                if (glId <= 0) {
                                    continue;
                                }
                                int leafChunkX = (regX * REGION_BLOCKS + ox * LEAF_BLOCKS) / CHUNK_BLOCKS;
                                int leafChunkZ = (regZ * REGION_BLOCKS + oz * LEAF_BLOCKS) / CHUNK_BLOCKS;
                                // Never begin a buffer unless at least one visible surveyed chunk
                                // will be emitted: an empty BufferBuilder#buildOrThrow throws.
                                if (!hasVisibleSurveyedChunk(leafChunkX, leafChunkZ, surveyedChunks, viewCenterX,
                                        viewCenterZ, scale, screenCenterX, screenCenterZ, mapX, mapY, mapRight,
                                        mapBottom)) {
                                    continue;
                                }
                                Matrix4f matrix = graphics.pose().last().pose();
                                BufferBuilder builder = Tesselator.getInstance()
                                        .begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
                                for (int cx = 0; cx < chunksPerLeaf; cx++) {
                                    for (int cz = 0; cz < chunksPerLeaf; cz++) {
                                        int chunkX = leafChunkX + cx;
                                        int chunkZ = leafChunkZ + cz;
                                        if (!surveyedChunks.contains(ChunkPos.asLong(chunkX, chunkZ))) {
                                            continue;
                                        }
                                        int worldX = chunkX * CHUNK_BLOCKS;
                                        int worldZ = chunkZ * CHUNK_BLOCKS;
                                        float x0 = (float) (screenCenterX + (worldX - viewCenterX) * scale);
                                        float x1 = (float) (screenCenterX
                                                + (worldX + CHUNK_BLOCKS - viewCenterX) * scale);
                                        float z0 = (float) (screenCenterZ + (worldZ - viewCenterZ) * scale);
                                        float z1 = (float) (screenCenterZ
                                                + (worldZ + CHUNK_BLOCKS - viewCenterZ) * scale);
                                        if (x1 <= mapX || x0 >= mapRight || z1 <= mapY || z0 >= mapBottom) {
                                            continue;
                                        }
                                        float u0 = cx / (float) chunksPerLeaf;
                                        float u1 = (cx + 1) / (float) chunksPerLeaf;
                                        float v0 = cz / (float) chunksPerLeaf;
                                        float v1 = (cz + 1) / (float) chunksPerLeaf;
                                        builder.addVertex(matrix, x0, z0, 0.0F).setUv(u0, v0);
                                        builder.addVertex(matrix, x0, z1, 0.0F).setUv(u0, v1);
                                        builder.addVertex(matrix, x1, z1, 0.0F).setUv(u1, v1);
                                        builder.addVertex(matrix, x1, z0, 0.0F).setUv(u1, v0);
                                    }
                                }
                                MeshData mesh = builder.buildOrThrow();
                                RenderSystem.setShaderTexture(0, glId);
                                BufferUploader.drawWithShader(mesh);
                            }
                        }
                    }
                }
            } finally {
                RenderSystem.disableBlend();
            }
            return true;
        } catch (Throwable t) {
            if (!failureLogged) {
                failureLogged = true;
                LOGGER.warn("Failed to draw Xero's World Map textures; falling back to the built-in elevation map.",
                        t);
            }
            return false;
        }
    }

    private static boolean hasVisibleSurveyedChunk(int leafChunkX, int leafChunkZ, Set<Long> surveyedChunks,
                                                   double viewCenterX, double viewCenterZ, double scale,
                                                   float screenCenterX, float screenCenterZ, int mapX, int mapY,
                                                   int mapRight, int mapBottom) {
        int chunksPerLeaf = LEAF_BLOCKS / CHUNK_BLOCKS;
        for (int cx = 0; cx < chunksPerLeaf; cx++) {
            for (int cz = 0; cz < chunksPerLeaf; cz++) {
                int chunkX = leafChunkX + cx;
                int chunkZ = leafChunkZ + cz;
                if (!surveyedChunks.contains(ChunkPos.asLong(chunkX, chunkZ))) {
                    continue;
                }
                int worldX = chunkX * CHUNK_BLOCKS;
                int worldZ = chunkZ * CHUNK_BLOCKS;
                float x0 = (float) (screenCenterX + (worldX - viewCenterX) * scale);
                float x1 = (float) (screenCenterX + (worldX + CHUNK_BLOCKS - viewCenterX) * scale);
                float z0 = (float) (screenCenterZ + (worldZ - viewCenterZ) * scale);
                float z1 = (float) (screenCenterZ + (worldZ + CHUNK_BLOCKS - viewCenterZ) * scale);
                if (x1 > mapX && x0 < mapRight && z1 > mapY && z0 < mapBottom) {
                    return true;
                }
            }
        }
        return false;
    }
}
