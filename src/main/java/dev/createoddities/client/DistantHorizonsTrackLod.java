package dev.createoddities.client;

import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.enums.rendering.EDhApiRendererMode;
import com.simibubi.create.content.trains.track.TrackBlock;
import dev.createoddities.config.OdditiesServerConfig;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.neoforged.fml.ModList;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Distant Horizons integration support for the DH far-distance train rendering
 * optimization system: the unified module switch, the DH LOD horizon, and the
 * native-track exclusion mirror kept in Distant Horizons' own config.
 */
public final class DistantHorizonsTrackLod {
    private static boolean createoddities$renderCacheCleared;

    private DistantHorizonsTrackLod() {
    }

    /**
     * Returns DH's configured LOD render distance in blocks, or -1 when the
     * configuration is unavailable. The custom far-track renderers use the
     * same horizon as DH instead of the much shorter vanilla chunk distance.
     */
    public static double getLodRenderDistanceBlocks() {
        try {
            Integer chunks = DhApi.Delayed.configs.graphics().chunkRenderDistance().getValue();
            if (chunks == null || chunks <= 0) {
                return -1;
            }
            return chunks * 16.0;
        } catch (Throwable ignored) {
            return -1;
        }
    }

    /**
     * Whether the DH far-distance train rendering optimization system should
     * run at all. No DH, the disabled module switch, disabled DH LOD rendering
     * or an unusable render distance all fall back to Create's normal rendering.
     */
    public static boolean isFarRenderingEnabled() {
        if (!ModList.get().isLoaded("distanthorizons")
                || !OdditiesServerConfig.isFarTrainRenderingEnabled()) {
            return false;
        }
        try {
            if (!Boolean.TRUE.equals(DhApi.Delayed.configs.graphics()
                    .renderingEnabled()
                    .getValue())) {
                return false;
            }
            if (DhApi.Delayed.configs.graphics()
                    .renderingMode()
                    .getValue() == EDhApiRendererMode.DISABLED) {
                return false;
            }
            return getLodRenderDistanceBlocks() > 0;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Hide Create's track blocks from DH's native voxel LOD rendering while the
     * custom far-train renderer draws them (aligned, long and curved tracks).
     * When the far-train rendering system is disabled, our entries are removed
     * again so DH's own rendering is restored. DH's CSV is changed in memory
     * only and its ignored-block cache is cleared so cached terrain LODs
     * re-transform.
     */
    public static void syncNativeTrackExclusion() {
        try {
            if (DhApi.getApiMajorVersion() != 7 || DhApi.getApiMinorVersion() < 2) {
                return;
            }
            boolean wanted = isFarRenderingEnabled();

            // DH's ignoredRenderBlockCsv contains block resource locations
            // (the same format as its default minecraft:barrier entries).
            Set<String> trackIds = new LinkedHashSet<>();
            for (Block block : BuiltInRegistries.BLOCK) {
                if (block instanceof TrackBlock) {
                    trackIds.add(BuiltInRegistries.BLOCK.getKey(block).toString());
                }
            }
            if (trackIds.isEmpty()) {
                return;
            }

            Class<?> cullingClass = Class.forName(
                    "com.seibel.distanthorizons.core.config.Config$Client$Advanced$Graphics$Culling");
            Field csvField = cullingClass.getField("ignoredRenderBlockCsv");
            Object csvEntry = csvField.get(null);
            Class<?> entryClass = Class.forName(
                    "com.seibel.distanthorizons.core.config.types.ConfigEntry");
            Method get = entryClass.getMethod("get");
            Method setWithoutSaving = entryClass.getMethod("setWithoutSaving", Object.class);
            String current = (String) get.invoke(csvEntry);
            Set<String> entries = new LinkedHashSet<>();
            if (current != null) {
                for (String value : current.split(",")) {
                    String trimmed = value.trim();
                    if (!trimmed.isEmpty()) {
                        entries.add(trimmed);
                    }
                }
            }

            boolean changed = wanted ? entries.addAll(trackIds) : entries.removeAll(trackIds);
            if (changed) {
                setWithoutSaving.invoke(csvEntry, String.join(",", entries));
                Class<?> wrapperClass = Class.forName(
                        "com.seibel.distanthorizons.common.wrappers.block.BlockStateWrapper");
                wrapperClass.getMethod("clearCachedIgnoreBlocks")
                        .invoke(null);
                createoddities$renderCacheCleared = false;
            }
            if (!createoddities$renderCacheCleared) {
                clearDhRenderCache();
            }
        } catch (Throwable throwable) {
            // DH internals can differ between versions; leave native rendering intact on failure.
        }
    }

    private static void clearDhRenderCache() {
        try {
            if (DhApi.Delayed.renderProxy != null) {
                DhApi.Delayed.renderProxy.clearRenderDataCache();
                createoddities$renderCacheCleared = true;
            }
        } catch (Throwable ignored) {
            // Renderer is not ready yet; retry next tick.
        }
    }
}
