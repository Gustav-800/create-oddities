package dev.createoddities.client;

import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.enums.rendering.EDhApiBlockMaterial;
import com.seibel.distanthorizons.api.enums.rendering.EDhApiRendererMode;
import com.seibel.distanthorizons.api.interfaces.render.IDhApiCustomRenderRegister;
import com.seibel.distanthorizons.api.interfaces.render.IDhApiRenderableBoxGroup;
import com.seibel.distanthorizons.api.interfaces.world.IDhApiLevelWrapper;
import com.seibel.distanthorizons.api.interfaces.world.IDhApiWorldProxy;
import com.seibel.distanthorizons.api.objects.math.DhApiVec3d;
import com.seibel.distanthorizons.api.objects.render.DhApiRenderableBox;
import com.simibubi.create.CreateClient;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNode;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;
import com.simibubi.create.content.trains.track.BezierConnection;
import dev.createoddities.config.OdditiesConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.Color;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Optional Distant Horizons integration: adds simplified LOD geometry for
 * Create track graph edges, including curves that DH's normal voxel LOD cannot
 * see.
 *
 * <p>The geometry is grouped per 16x16 chunk column. A group is active only
 * when that column is not loaded by the vanilla client, so the LOD starts
 * exactly where the normal track renderer stops instead of switching at a
 * coarse region boundary.</p>
 *
 * <p>This class is only loaded from a guarded client tick handler when the
 * {@code distanthorizons} mod is installed. It never adds blocks or chunks to
 * the world; it only registers DH custom render objects.</p>
 */
public final class DistantHorizonsTrackLod {
    private static final Logger LOGGER = LoggerFactory.getLogger("Create Oddities");
    private static final String GROUP_RESOURCE = "create_oddities:track_lod";
    private static final int CHUNK_SIZE = 16;
    // Create's BezierConnection places the two rail centres at
    // segment.position ± normal * 0.965, i.e. a 1.93-block gauge.
    private static final double SAMPLE_STEP = 0.25;
    // BezierConnection segments tracks at length * 2, matching a 0.5-block
    // sleeper pitch on normal Create tracks.
    private static final double SLEEPER_STEP = 0.5;
    private static final double RAIL_OFFSET = 0.965;
    private static final double RAIL_HALF_WIDTH = 0.13;
    private static final double RAIL_TOP_HALF_WIDTH = 0.05;
    private static final double RAIL_BOTTOM = 0.07;
    private static final double RAIL_TOP = 0.20;
    private static final double RAIL_TOP_STRIP_BOTTOM = 0.18;
    private static final double RAIL_TOP_STRIP_TOP = 0.215;
    private static final double SLEEPER_HALF_LENGTH = 1.30;
    private static final double SLEEPER_HALF_WIDTH = 0.125;
    private static final double SLEEPER_DOT_STEP = 0.20;
    private static final double SLEEPER_BOTTOM = 0.015;
    private static final double SLEEPER_TOP = 0.085;
    private static final double FADE_DISTANCE = 64.0;
    private static final int ALPHA_STEPS = 64;
    // Dominant opaque colours sampled from Create's standard_track.png:
    // brown/rust rail pixels and stone-grey sleeper pixels.
    private static final Color[] RAIL_COLORS = {
            new Color(0x7A5E50), new Color(0x8A6A5A), new Color(0x6A4F45), new Color(0x92705D)
    };
    private static final Color[] SLEEPER_COLORS = {
            new Color(0x8A8A8A), new Color(0x7E7E86), new Color(0x959595), new Color(0x6E6E76)
    };
    private static final Color[] RAIL_TOP_COLORS = {
            new Color(0x8D9297), new Color(0x999EA3), new Color(0x858A90)
    };

    private static int createoddities$cachedVersion = Integer.MIN_VALUE;
    private static int createoddities$lastTotalNodes = -1;
    private static ResourceKey<Level> createoddities$cachedDimension;
    private static IDhApiLevelWrapper createoddities$cachedWrapper;
    private static IDhApiCustomRenderRegister createoddities$cachedRegister;
    private static List<LodGroup> createoddities$groups = List.of();
    private static boolean createoddities$failureLogged;
    private static String createoddities$lastState = "";
    private static boolean createoddities$nativeExclusionSynced;
    private static boolean createoddities$nativeExclusionWanted;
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
     * Whether our custom far-track renderer should run at all. No DH, a
     * disabled module, disabled DH LOD rendering, or an unusable render
     * distance all fall back to Create's normal rendering path.
     */
    public static boolean isFarRenderingEnabled() {
        if (!ModList.get().isLoaded("distanthorizons")
                || !OdditiesConfig.isDistantHorizonsTrackLodEnabled()) {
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
     * Hide Create's track blocks from DH's native voxel LOD rendering. The
     * custom track LOD in this class renders those blocks (aligned, long and
     * curved) instead. DH's CSV is changed in memory only and its ignored-block
     * cache is cleared so already cached terrain LODs re-transform.
     */
    public static void syncNativeTrackExclusion() {
        try {
            if (DhApi.getApiMajorVersion() != 7 || DhApi.getApiMinorVersion() < 2) {
                return;
            }
            boolean wanted = true;
            boolean firstSync = !createoddities$nativeExclusionSynced
                    || createoddities$nativeExclusionWanted != wanted;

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
            createoddities$nativeExclusionSynced = true;
            createoddities$nativeExclusionWanted = wanted;
            if (changed || firstSync) {
                LOGGER.info("Distant Horizons native track exclusion: enabled={} changed={} blockIds={}",
                        wanted, changed, trackIds);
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

    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        LocalPlayer player = mc.player;
        if (level == null || player == null) {
            createoddities$clearAll();
            return;
        }
        if (ModList.get().isLoaded("distanthorizons")) {
            try {
                syncNativeTrackExclusion();
            } catch (Throwable ignored) {
                // DH may not be initialized yet; the client setup tick retries.
            }
        }
        if (!OdditiesConfig.isDistantHorizonsTrackLodEnabled()) {
            createoddities$clearAll();
            return;
        }

        try {
            if (DhApi.getApiMajorVersion() != 7 || DhApi.getApiMinorVersion() < 2) {
                createoddities$noteState("unsupported API " + DhApi.getApiMajorVersion() + "."
                        + DhApi.getApiMinorVersion() + "." + DhApi.getApiPatchVersion());
                createoddities$clearAll();
                return;
            }
            syncNativeTrackExclusion();
            IDhApiWorldProxy worldProxy = DhApi.Delayed.worldProxy;
            if (worldProxy == null) {
                createoddities$noteState("DH world proxy is null");
                createoddities$clearAll();
                return;
            }
            if (!worldProxy.worldLoaded()) {
                createoddities$noteState("DH world is not loaded");
                createoddities$clearAll();
                return;
            }

            IDhApiLevelWrapper wrapper = null;
            try {
                wrapper = worldProxy.getSinglePlayerLevel();
            } catch (Throwable ignored) {
                // Not single-player; fall back to matching loaded wrappers.
            }
            if (wrapper == null || wrapper.getWrappedMcObject() != level) {
                wrapper = createoddities$findWrapper(worldProxy, level);
            }
            if (wrapper == null) {
                createoddities$noteState("no DH level wrapper for " + level.dimension().location());
                createoddities$clearAll();
                return;
            }

            IDhApiCustomRenderRegister register = wrapper.getRenderRegister();
            if (register == null) {
                createoddities$noteState("DH renderer is not ready");
                createoddities$clearAll();
                return;
            }

            if (register != createoddities$cachedRegister
                    || wrapper != createoddities$cachedWrapper) {
                createoddities$removeGroups();
                createoddities$cachedRegister = register;
                createoddities$cachedWrapper = wrapper;
                createoddities$cachedVersion = Integer.MIN_VALUE;
            }

            int version = CreateClient.RAILWAYS.version;
            boolean shouldBuild = version != createoddities$cachedVersion
                    || !level.dimension().equals(createoddities$cachedDimension);
            if (!shouldBuild && createoddities$groups.isEmpty()) {
                // Some client sync paths can populate the graph without changing
                // the version; retry while empty and the node count is new.
                int totalNodes = 0;
                for (TrackGraph graph : CreateClient.RAILWAYS.trackNetworks.values()) {
                    totalNodes += graph.getNodes().size();
                }
                if (totalNodes != createoddities$lastTotalNodes) {
                    shouldBuild = true;
                }
            }
            if (shouldBuild) {
                createoddities$build(level, register, version);
            }

            createoddities$updateActive(mc, level, player);
        } catch (Throwable throwable) {
            if (!createoddities$failureLogged) {
                createoddities$failureLogged = true;
                LOGGER.warn("Distant Horizons track LOD integration failed; it will stay inactive.", throwable);
            }
            createoddities$clearAll();
        }
    }

    private static IDhApiLevelWrapper createoddities$findWrapper(IDhApiWorldProxy worldProxy, ClientLevel level) {
        for (IDhApiLevelWrapper candidate : worldProxy.getAllLoadedLevelWrappers()) {
            try {
                if (candidate.getWrappedMcObject() == level) {
                    return candidate;
                }
            } catch (Throwable ignored) {
                // A wrapper may be released while iterating during a dimension change.
            }
        }
        return null;
    }

    private static void createoddities$build(ClientLevel level, IDhApiCustomRenderRegister register, int version) {
        createoddities$removeGroups();
        createoddities$cachedRegister = register;
        createoddities$cachedVersion = version;
        createoddities$cachedDimension = level.dimension();

        Map<Long, ChunkBoxes> chunks = new HashMap<>();
        int nodeCount = 0;
        int edgeCount = 0;
        for (TrackGraph graph : CreateClient.RAILWAYS.trackNetworks.values()) {
            for (TrackNodeLocation nodeLocation : graph.getNodes()) {
                if (!level.dimension().equals(nodeLocation.dimension)) {
                    continue;
                }
                nodeCount++;
                TrackNode node = graph.locateNode(nodeLocation);
                Map<TrackNode, TrackEdge> connections = graph.getConnectionsFrom(node);
                int hashCode = node.hashCode();
                for (Map.Entry<TrackNode, TrackEdge> entry : connections.entrySet()) {
                    TrackNode other = entry.getKey();
                    if (other.hashCode() > hashCode) {
                        continue;
                    }
                    TrackEdge edge = entry.getValue();
                    if (edge.isInterDimensional()) {
                        continue;
                    }
                    edgeCount++;

                    Vec3 start = node.getLocation().getLocation();
                    Vec3 end = other.getLocation().getLocation();
                    BezierConnection turn = edge.getTurn();
                    if (turn != null) {
                        createoddities$addCurve(chunks, turn);
                    } else if (start.distanceToSqr(end) > 1.0E-4) {
                        createoddities$addStraight(chunks, start, end);
                    }
                }
            }
        }

        List<LodGroup> built = new ArrayList<>(chunks.size());
        for (ChunkBoxes chunk : chunks.values()) {
            if (chunk.boxes.isEmpty()) {
                continue;
            }
            IDhApiRenderableBoxGroup group =
                    DhApi.Delayed.customRenderObjectFactory.createAbsolutePositionedGroup(GROUP_RESOURCE, chunk.boxes);
            group.setSsaoEnabled(false);
            group.setSkyLight(15);
            group.setBlockLight(0);
            group.setActive(false);
            register.add(group);
            built.add(new LodGroup(group, chunk.chunkX, chunk.chunkZ, chunk.minY, chunk.maxY));
        }
        createoddities$groups = built;
        int totalNodes = 0;
        for (TrackGraph graph : CreateClient.RAILWAYS.trackNetworks.values()) {
            totalNodes += graph.getNodes().size();
        }
        createoddities$lastTotalNodes = totalNodes;
        int boxes = built.stream().mapToInt(group -> group.group.size()).sum();
        if (built.isEmpty()) {
            createoddities$noteState("no track boxes (graphs=" + CreateClient.RAILWAYS.trackNetworks.size()
                    + ", nodes=" + nodeCount + ", edges=" + edgeCount + ", version=" + version + ")");
        } else {
            createoddities$noteState("built " + built.size() + " groups with " + boxes + " boxes (nodes="
                    + nodeCount + ", edges=" + edgeCount + ", version=" + version + ")");
        }
    }

    private static void createoddities$addCurve(Map<Long, ChunkBoxes> chunks, BezierConnection turn) {
        double length = turn.getLength();
        int segments = Math.max(2, Mth.ceil(length / SAMPLE_STEP));
        Vec3 previous = turn.getPosition(0);
        for (int i = 1; i <= segments; i++) {
            Vec3 current = turn.getPosition(i / (double) segments);
            createoddities$addRailSegment(chunks, previous, current);
            previous = current;
        }
        createoddities$addSleepers(chunks, turn, length);
    }

    private static void createoddities$addStraight(Map<Long, ChunkBoxes> chunks, Vec3 start, Vec3 end) {
        double length = start.distanceTo(end);
        boolean axisAligned = Math.abs(end.x - start.x) < 1.0E-4 || Math.abs(end.z - start.z) < 1.0E-4;
        if (axisAligned) {
            // Orthogonal edges need only one long, narrow AABB per rail.
            createoddities$addRailSegment(chunks, start, end);
        } else {
            int segments = Math.max(1, Mth.ceil(length / SAMPLE_STEP));
            Vec3 previous = start;
            for (int i = 1; i <= segments; i++) {
                Vec3 current = start.lerp(end, i / (double) segments);
                createoddities$addRailSegment(chunks, previous, current);
                previous = current;
            }
        }
        double dx = end.x - start.x;
        double dz = end.z - start.z;
        double horizontalLength = Math.sqrt(dx * dx + dz * dz);
        if (horizontalLength < 1.0E-5) {
            return;
        }
        double perpendicularX = -dz / horizontalLength;
        double perpendicularZ = dx / horizontalLength;
        if (length >= SLEEPER_STEP * 0.5) {
            for (double distance = SLEEPER_STEP * 0.5; distance < length; distance += SLEEPER_STEP) {
                Vec3 point = start.lerp(end, distance / length);
                createoddities$addSleeper(chunks, point, perpendicularX, perpendicularZ);
            }
        } else {
            createoddities$addSleeper(chunks, start.lerp(end, 0.5), perpendicularX, perpendicularZ);
        }
    }

    private static void createoddities$addSleepers(Map<Long, ChunkBoxes> chunks, BezierConnection turn,
                                                   double length) {
        if (length >= SLEEPER_STEP * 0.5) {
            for (double distance = SLEEPER_STEP * 0.5; distance < length; distance += SLEEPER_STEP) {
                createoddities$addCurveSleeper(chunks, turn, distance / length);
            }
        } else {
            createoddities$addCurveSleeper(chunks, turn, 0.5);
        }
    }

    private static void createoddities$addCurveSleeper(Map<Long, ChunkBoxes> chunks, BezierConnection turn,
                                                      double t) {
        Vec3 before = turn.getPosition(Math.max(0.0, t - 0.01));
        Vec3 after = turn.getPosition(Math.min(1.0, t + 0.01));
        double dx = after.x - before.x;
        double dz = after.z - before.z;
        double horizontalLength = Math.sqrt(dx * dx + dz * dz);
        if (horizontalLength < 1.0E-5) {
            return;
        }
        createoddities$addSleeper(chunks, turn.getPosition(t),
                -dz / horizontalLength, dx / horizontalLength);
    }

    private static void createoddities$addRailSegment(Map<Long, ChunkBoxes> chunks, Vec3 start, Vec3 end) {
        double dx = end.x - start.x;
        double dz = end.z - start.z;
        double horizontalLength = Math.sqrt(dx * dx + dz * dz);
        if (horizontalLength < 1.0E-5) {
            return;
        }
        double perpendicularX = -dz / horizontalLength;
        double perpendicularZ = dx / horizontalLength;
        double minY = Math.min(start.y, end.y) + RAIL_BOTTOM;
        double maxY = Math.max(start.y, end.y) + RAIL_TOP;

        for (int side = -1; side <= 1; side += 2) {
            double offset = side * RAIL_OFFSET;
            double ax = start.x + perpendicularX * offset;
            double az = start.z + perpendicularZ * offset;
            double bx = end.x + perpendicularX * offset;
            double bz = end.z + perpendicularZ * offset;
            double minX = Math.min(ax, bx) - RAIL_HALF_WIDTH;
            double maxX = Math.max(ax, bx) + RAIL_HALF_WIDTH;
            double minZ = Math.min(az, bz) - RAIL_HALF_WIDTH;
            double maxZ = Math.max(az, bz) + RAIL_HALF_WIDTH;
            createoddities$addBox(chunks, minX, maxX, minY, maxY, minZ, maxZ,
                    createoddities$paletteColor(RAIL_COLORS, ax, az, minY),
                    EDhApiBlockMaterial.METAL);

            // Bright top face: only the top of the rail catches the light in
            // Create's track texture; model it with a narrower silver strip
            // sitting slightly above the rusty rail body.
            double topMinX = Math.min(ax, bx) - RAIL_TOP_HALF_WIDTH;
            double topMaxX = Math.max(ax, bx) + RAIL_TOP_HALF_WIDTH;
            double topMinZ = Math.min(az, bz) - RAIL_TOP_HALF_WIDTH;
            double topMaxZ = Math.max(az, bz) + RAIL_TOP_HALF_WIDTH;
            double topMinY = Math.max(start.y, end.y) + RAIL_TOP_STRIP_BOTTOM;
            double topMaxY = Math.max(start.y, end.y) + RAIL_TOP_STRIP_TOP;
            createoddities$addBox(chunks, topMinX, topMaxX, topMinY, topMaxY, topMinZ, topMaxZ,
                    createoddities$paletteColor(RAIL_TOP_COLORS, ax, az, topMinY),
                    EDhApiBlockMaterial.METAL);
        }
    }

    private static void createoddities$addSleeper(Map<Long, ChunkBoxes> chunks, Vec3 center,
                                                  double perpendicularX, double perpendicularZ) {
        // A sleeper is a ~2.6-block cross-tie. Since DH boxes are axis-aligned,
        // approximate the cross-tie with a row of short boxes along its
        // perpendicular direction instead of one oversized square.
        for (double offset = -SLEEPER_HALF_LENGTH; offset <= SLEEPER_HALF_LENGTH; offset += SLEEPER_DOT_STEP) {
            double x = center.x + perpendicularX * offset;
            double z = center.z + perpendicularZ * offset;
            createoddities$addBox(chunks,
                    x - SLEEPER_HALF_WIDTH, x + SLEEPER_HALF_WIDTH,
                    center.y + SLEEPER_BOTTOM, center.y + SLEEPER_TOP,
                    z - SLEEPER_HALF_WIDTH, z + SLEEPER_HALF_WIDTH,
                    createoddities$paletteColor(SLEEPER_COLORS, x, z, center.y),
                    EDhApiBlockMaterial.STONE);
        }
    }

    private static Color createoddities$paletteColor(Color[] palette, double x, double z, double y) {
        long hash = Math.round(x * 8.0) * 73856093L
                ^ Math.round(z * 8.0) * 19349663L
                ^ Math.round(y * 8.0) * 83492791L;
        return palette[(int) Math.floorMod(hash, palette.length)];
    }

    private static void createoddities$addBox(Map<Long, ChunkBoxes> chunks,
                                              double minX, double maxX, double minY, double maxY,
                                              double minZ, double maxZ, Color color,
                                              EDhApiBlockMaterial material) {
        int chunkX = Math.floorDiv(Mth.floor((minX + maxX) * 0.5), CHUNK_SIZE);
        int chunkZ = Math.floorDiv(Mth.floor((minZ + maxZ) * 0.5), CHUNK_SIZE);
        long key = ((long) chunkX << 32) ^ (chunkZ & 0xFFFFFFFFL);
        ChunkBoxes chunk = chunks.computeIfAbsent(key, ignored -> new ChunkBoxes(chunkX, chunkZ));
        chunk.minY = Math.min(chunk.minY, minY);
        chunk.maxY = Math.max(chunk.maxY, maxY);
        chunk.boxes.add(new DhApiRenderableBox(
                new DhApiVec3d(minX, minY, minZ),
                new DhApiVec3d(maxX, maxY, maxZ),
                color,
                material));
    }

    private static void createoddities$updateActive(Minecraft mc, ClientLevel level, LocalPlayer player) {
        int renderDistance = mc.options.getEffectiveRenderDistance();
        double fadeEnd = renderDistance * 16.0;
        double fadeStart = fadeEnd - FADE_DISTANCE;

        for (LodGroup group : createoddities$groups) {
            double minX = group.chunkX * (double) CHUNK_SIZE;
            double minZ = group.chunkZ * (double) CHUNK_SIZE;
            double dx = createoddities$distanceToInterval(player.getX(), minX, minX + CHUNK_SIZE);
            double dz = createoddities$distanceToInterval(player.getZ(), minZ, minZ + CHUNK_SIZE);
            double dy = createoddities$distanceToInterval(player.getY(), group.minY, group.maxY);
            double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
            double fade = Mth.clamp((distance - fadeStart) / (fadeEnd - fadeStart), 0.0, 1.0);
            // Smoothstep makes the LOD match the fading vanilla track more naturally.
            fade = fade * fade * (3.0 - 2.0 * fade);
            int alphaStep = (int) Math.round(fade * ALPHA_STEPS);
            if (alphaStep != group.alphaStep) {
                createoddities$applyAlpha(group, alphaStep);
            }
            group.group.setActive(alphaStep > 0);
        }
    }

    private static void createoddities$applyAlpha(LodGroup group, int alphaStep) {
        group.alphaStep = alphaStep;
        int alpha = Math.round(alphaStep * 255.0f / ALPHA_STEPS);
        for (DhApiRenderableBox box : group.group) {
            Color color = box.color;
            box.color = new Color(color.getRed(), color.getGreen(), color.getBlue(), alpha);
        }
        group.group.triggerBoxChange();
    }

    private static double createoddities$distanceToInterval(double value, double min, double max) {
        if (value < min) {
            return min - value;
        }
        if (value > max) {
            return value - max;
        }
        return 0;
    }

    private static void createoddities$removeGroups() {
        if (createoddities$cachedRegister != null) {
            for (LodGroup group : createoddities$groups) {
                try {
                    createoddities$cachedRegister.remove(group.group.getId());
                } catch (Throwable ignored) {
                    // Renderer may already have been torn down.
                }
            }
        }
        createoddities$groups = List.of();
    }

    private static void createoddities$noteState(String state) {
        if (!state.equals(createoddities$lastState)) {
            createoddities$lastState = state;
            LOGGER.info("Distant Horizons track LOD: {}", state);
        }
    }

    private static void createoddities$clearAll() {
        createoddities$removeGroups();
        createoddities$cachedRegister = null;
        createoddities$cachedWrapper = null;
        createoddities$cachedDimension = null;
        createoddities$cachedVersion = Integer.MIN_VALUE;
        createoddities$lastTotalNodes = -1;
    }

    private static final class ChunkBoxes {
        final List<DhApiRenderableBox> boxes = new ArrayList<>();
        final int chunkX;
        final int chunkZ;
        double minY = Double.POSITIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;

        ChunkBoxes(int chunkX, int chunkZ) {
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
        }
    }

    private static final class LodGroup {
        final IDhApiRenderableBoxGroup group;
        final int chunkX;
        final int chunkZ;
        final double minY;
        final double maxY;
        int alphaStep = -1;

        LodGroup(IDhApiRenderableBoxGroup group, int chunkX, int chunkZ, double minY, double maxY) {
            this.group = group;
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
            this.minY = minY;
            this.maxY = maxY;
        }
    }
}
