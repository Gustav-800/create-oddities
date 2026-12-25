package dev.createoddities.client;

import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.enums.rendering.EDhApiBlockMaterial;
import com.seibel.distanthorizons.api.interfaces.render.IDhApiCustomRenderRegister;
import com.seibel.distanthorizons.api.interfaces.render.IDhApiRenderableBoxGroup;
import com.seibel.distanthorizons.api.interfaces.world.IDhApiLevelWrapper;
import com.seibel.distanthorizons.api.interfaces.world.IDhApiWorldProxy;
import com.seibel.distanthorizons.api.objects.math.DhApiVec3d;
import com.seibel.distanthorizons.api.objects.render.DhApiRenderableBox;
import com.seibel.distanthorizons.api.objects.render.DhApiRenderableBoxGroupShading;
import com.simibubi.create.CreateClient;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNode;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;
import com.simibubi.create.content.trains.track.BezierConnection;
import com.simibubi.create.content.trains.track.TrackMaterial;
import dev.createoddities.config.OdditiesConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.Color;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Optional Distant Horizons integration: adds simplified LOD boxes for Create
 * track graph edges, including curves that DH's normal voxel LOD cannot see.
 *
 * <p>This class is only loaded from a guarded client tick handler when the
 * {@code distanthorizons} mod is installed. It never adds blocks or chunks to
 * the world; it only registers DH custom render objects.</p>
 */
public final class DistantHorizonsTrackLod {
    private static final Logger LOGGER = LoggerFactory.getLogger("Create Oddities");
    private static final String GROUP_RESOURCE = "create_oddities:track_lod";
    private static final int REGION_SIZE = 64;
    private static final double SAMPLE_STEP = 0.75;
    private static final double RIBBON_HALF_WIDTH = 0.32;
    private static final double RAIL_BOTTOM = 0.06;
    private static final double RAIL_TOP = 0.18;
    private static final double FADE_MARGIN = 16.0;

    private static int createoddities$cachedVersion = Integer.MIN_VALUE;
    private static int createoddities$lastTotalNodes = -1;
    private static ResourceKey<Level> createoddities$cachedDimension;
    private static IDhApiLevelWrapper createoddities$cachedWrapper;
    private static IDhApiCustomRenderRegister createoddities$cachedRegister;
    private static List<LodGroup> createoddities$groups = List.of();
    private static boolean createoddities$failureLogged;
    private static String createoddities$lastState = "";

    private DistantHorizonsTrackLod() {
    }

    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        LocalPlayer player = mc.player;
        if (level == null || player == null) {
            createoddities$clearAll();
            return;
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

            createoddities$updateActive(mc, player, level);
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

        Map<Long, Region> regions = new HashMap<>();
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
                    Color color = createoddities$materialColor(edge.getTrackMaterial());
                    if (turn != null) {
                        createoddities$addCurve(regions, turn, color);
                    } else if (start.distanceToSqr(end) > 1.0E-4) {
                        createoddities$addStraight(regions, start, end, color);
                    }
                }
            }
        }

        List<LodGroup> built = new ArrayList<>(regions.size());
        for (Region region : regions.values()) {
            if (region.boxes.isEmpty()) {
                continue;
            }
            IDhApiRenderableBoxGroup group =
                    DhApi.Delayed.customRenderObjectFactory.createAbsolutePositionedGroup(GROUP_RESOURCE, region.boxes);
            group.setSsaoEnabled(false);
            group.setSkyLight(15);
            group.setBlockLight(15);
            group.setShading(DhApiRenderableBoxGroupShading.getUnshaded());
            group.setActive(false);
            register.add(group);
            built.add(new LodGroup(group, region.minX, region.maxX, region.minZ, region.maxZ));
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

    private static void createoddities$addCurve(Map<Long, Region> regions, BezierConnection turn, Color color) {
        double length = turn.getLength();
        int segments = Math.max(2, Mth.ceil(length / SAMPLE_STEP));
        for (int i = 0; i < segments; i++) {
            double t = (i + 0.5) / segments;
            createoddities$addBox(regions, turn.getPosition(t), color);
        }
    }

    private static void createoddities$addStraight(Map<Long, Region> regions, Vec3 start, Vec3 end, Color color) {
        double length = start.distanceTo(end);
        int segments = Math.max(1, Mth.ceil(length / SAMPLE_STEP));
        for (int i = 0; i < segments; i++) {
            Vec3 midpoint = start.lerp(end, (i + 0.5) / segments);
            createoddities$addBox(regions, midpoint, color);
        }
    }

    private static void createoddities$addBox(Map<Long, Region> regions, Vec3 center, Color color) {
        double yBottom = center.y + RAIL_BOTTOM;
        double yTop = center.y + RAIL_TOP;
        int regionX = Math.floorDiv(Mth.floor(center.x), REGION_SIZE);
        int regionZ = Math.floorDiv(Mth.floor(center.z), REGION_SIZE);
        long key = ((long) regionX << 32) ^ (regionZ & 0xFFFFFFFFL);
        Region region = regions.computeIfAbsent(key, ignored -> new Region(
                regionX * REGION_SIZE,
                (regionX + 1) * REGION_SIZE,
                regionZ * REGION_SIZE,
                (regionZ + 1) * REGION_SIZE));
        region.boxes.add(new DhApiRenderableBox(
                new DhApiVec3d(center.x - RIBBON_HALF_WIDTH, yBottom, center.z - RIBBON_HALF_WIDTH),
                new DhApiVec3d(center.x + RIBBON_HALF_WIDTH, yTop, center.z + RIBBON_HALF_WIDTH),
                color,
                EDhApiBlockMaterial.METAL));
    }

    private static Color createoddities$materialColor(TrackMaterial material) {
        int rgb = 0x8A8A8A;
        try {
            if (material != null) {
                MapColor mapColor = material.getBlock().defaultMapColor();
                if (mapColor != null && mapColor.col != 0) {
                    rgb = mapColor.col & 0xFFFFFF;
                }
            }
        } catch (Throwable ignored) {
            // Modded track materials may not have a usable block or map color.
        }
        return new Color((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF, 255);
    }

    private static void createoddities$updateActive(Minecraft mc, LocalPlayer player, ClientLevel level) {
        int renderDistance = mc.options.getEffectiveRenderDistance();
        double cutoff = renderDistance * 16.0 + FADE_MARGIN;
        double cutoffSqr = cutoff * cutoff;

        for (LodGroup group : createoddities$groups) {
            double dx = createoddities$distanceToInterval(player.getX(), group.minX, group.maxX);
            double dz = createoddities$distanceToInterval(player.getZ(), group.minZ, group.maxZ);
            boolean active = dx * dx + dz * dz > cutoffSqr;
            group.group.setActive(active);
        }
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

    private static final class Region {
        final List<DhApiRenderableBox> boxes = new ArrayList<>();
        final double minX;
        final double maxX;
        final double minZ;
        final double maxZ;

        Region(double minX, double maxX, double minZ, double maxZ) {
            this.minX = minX;
            this.maxX = maxX;
            this.minZ = minZ;
            this.maxZ = maxZ;
        }
    }

    private record LodGroup(IDhApiRenderableBoxGroup group, double minX, double maxX, double minZ, double maxZ) {
    }
}
