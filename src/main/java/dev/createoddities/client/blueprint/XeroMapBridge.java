package dev.createoddities.client.blueprint;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.lang.reflect.Method;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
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
 * of 8x8 leaf textures of 64x64 blocks (64x64 pixels, 1 pixel per block).</p>
 */
public final class XeroMapBridge {
    private static final Logger LOGGER = LoggerFactory.getLogger("Create Oddities");
    private static final int REGION_BLOCKS = 512;
    private static final int LEAF_BLOCKS = 64;
    private static final int LEAVES_PER_REGION = 8;
    /** Reason string used when requesting Xero to load a region from disk. */
    private static final String REQUEST_REASON = "Create Oddities blueprint map";
    private static final int MAX_LOAD_REQUESTS_PER_FRAME = 2;

    private static final boolean AVAILABLE;
    private static Method getCurrentSession;
    private static Method isUsable;
    private static Method getMapProcessor;
    private static Method updateCaveStart;
    private static Method getCurrentCaveLayer;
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

            updateCaveStart = mapProcessor.getMethod("updateCaveStart");
            getCurrentCaveLayer = mapProcessor.getMethod("getCurrentCaveLayer");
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
     * Draws Xero's world-map surface textures for the given blueprint view
     * into the map rectangle. Returns true when Xero's map session is usable
     * and therefore controls the map area (individual tiles may still be
     * loading and appear empty for a moment). Returns false when the built-in
     * elevation fallback should be drawn instead.
     */
    public static boolean render(GuiGraphics graphics, double viewCenterX, double viewCenterZ, double scale,
                                 int mapX, int mapY, int mapSize) {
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
            // Refresh cave start and follow Xero's current layer, exactly like its own map screen.
            updateCaveStart.invoke(mapProcessor);
            int caveLayer = (Integer) getCurrentCaveLayer.invoke(mapProcessor);

            double halfBlocks = mapSize / (2.0 * Math.max(1.0E-9, scale));
            int minRegX = (int) Math.floor((viewCenterX - halfBlocks) / REGION_BLOCKS);
            int maxRegX = (int) Math.floor((viewCenterX + halfBlocks) / REGION_BLOCKS);
            int minRegZ = (int) Math.floor((viewCenterZ - halfBlocks) / REGION_BLOCKS);
            int maxRegZ = (int) Math.floor((viewCenterZ + halfBlocks) / REGION_BLOCKS);
            float screenCenterX = mapX + mapSize / 2.0F;
            float screenCenterZ = mapY + mapSize / 2.0F;
            int mapRight = mapX + mapSize;
            int mapBottom = mapY + mapSize;

            boolean allowRequests = !(Boolean) isUploadingPaused.invoke(mapProcessor)
                    && (Integer) getAffectingLoadingCount.invoke(mapProcessor) < 16;
            int requested = 0;

            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShader(GameRenderer::getPositionTexShader);
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            try {
                for (int regX = minRegX; regX <= maxRegX; regX++) {
                    for (int regZ = minRegZ; regZ <= maxRegZ; regZ++) {
                        Object region = getLeafMapRegion.invoke(mapProcessor, caveLayer, regX, regZ, false);
                        if (region == null) {
                            if (!(Boolean) regionExists.invoke(mapProcessor, caveLayer, regX, regZ)) {
                                continue;
                            }
                            region = getLeafMapRegion.invoke(mapProcessor, caveLayer, regX, regZ, true);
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
                                int worldX = regX * REGION_BLOCKS + ox * LEAF_BLOCKS;
                                int worldZ = regZ * REGION_BLOCKS + oz * LEAF_BLOCKS;
                                float x0 = (float) (screenCenterX + (worldX - viewCenterX) * scale);
                                float x1 = (float) (screenCenterX + (worldX + LEAF_BLOCKS - viewCenterX) * scale);
                                float z0 = (float) (screenCenterZ + (worldZ - viewCenterZ) * scale);
                                float z1 = (float) (screenCenterZ + (worldZ + LEAF_BLOCKS - viewCenterZ) * scale);
                                if (x1 <= mapX || x0 >= mapRight || z1 <= mapY || z0 >= mapBottom) {
                                    continue;
                                }
                                drawTexturedQuad(graphics, glId, x0, z0, x1, z1);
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

    private static void drawTexturedQuad(GuiGraphics graphics, int glId, float x0, float y0, float x1, float y1) {
        RenderSystem.setShaderTexture(0, glId);
        Matrix4f matrix = graphics.pose().last().pose();
        BufferBuilder builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        builder.addVertex(matrix, x0, y0, 0.0F).setUv(0.0F, 0.0F);
        builder.addVertex(matrix, x0, y1, 0.0F).setUv(0.0F, 1.0F);
        builder.addVertex(matrix, x1, y1, 0.0F).setUv(1.0F, 1.0F);
        builder.addVertex(matrix, x1, y0, 0.0F).setUv(1.0F, 0.0F);
        BufferUploader.drawWithShader(builder.buildOrThrow());
    }
}
