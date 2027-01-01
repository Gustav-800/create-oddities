package dev.createoddities.blueprint;

import com.simibubi.create.content.trains.RailwaySavedData;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNode;
import com.simibubi.create.content.trains.station.GlobalStation;
import net.createmod.catnip.data.Couple;
import dev.createoddities.config.OdditiesServerConfig;
import dev.createoddities.content.blueprint.TrackPlanningBlueprintItem;
import dev.createoddities.network.BlueprintActionPayload;
import dev.createoddities.network.BlueprintPlanResultPayload;
import dev.createoddities.network.BlueprintPlanSavePayload;
import dev.createoddities.network.BlueprintStationListPayload;
import dev.createoddities.network.BlueprintSyncPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Server-authoritative blueprint state: stations, survey recording and sync. */
public final class BlueprintServer {
    private static final Logger LOGGER = LoggerFactory.getLogger("Create Oddities");
    private static final int SCAN_INTERVAL_TICKS = 10;
    private static final Map<UUID, SurveySession> SESSIONS = new HashMap<>();
    /** Player -> inventory slot (0-8 hotbar, 40 offhand) of the blueprint item they last opened. */
    private static final Map<UUID, Integer> OPEN_SLOTS = new HashMap<>();
    private static long serverTicks;

    private static final class SurveySession {
        final UUID blueprintId;
        final ResourceKey<Level> dimension;
        final int slot;

        SurveySession(UUID blueprintId, ResourceKey<Level> dimension, int slot) {
            this.blueprintId = blueprintId;
            this.dimension = dimension;
            this.slot = slot;
        }
    }

    private BlueprintServer() {
    }

    public static ItemStack findBlueprint(ServerPlayer player, UUID blueprintId) {
        if (blueprintId == null) {
            return ItemStack.EMPTY;
        }
        // Copied blueprint items can share the same blueprint id. Prefer the
        // exact inventory slot the player used to open the screen, so every
        // item keeps its own stations and plan data.
        Integer openSlot = OPEN_SLOTS.get(player.getUUID());
        if (openSlot != null) {
            ItemStack open = blueprintInSlot(player, openSlot, blueprintId);
            if (!open.isEmpty()) {
                return open;
            }
        }
        var inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack stack = inventory.getItem(i);
            if (isBlueprint(stack, blueprintId)) {
                return stack;
            }
        }
        if (isBlueprint(player.getMainHandItem(), blueprintId)) {
            return player.getMainHandItem();
        }
        if (isBlueprint(player.getOffhandItem(), blueprintId)) {
            return player.getOffhandItem();
        }
        return ItemStack.EMPTY;
    }

    private static ItemStack blueprintInSlot(ServerPlayer player, int slot, UUID blueprintId) {
        if (slot < 0 || slot >= player.getInventory().getContainerSize()) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = player.getInventory().getItem(slot);
        return isBlueprint(stack, blueprintId) ? stack : ItemStack.EMPTY;
    }

    private static boolean isBlueprint(ItemStack stack, UUID id) {
        if (stack == null || stack.isEmpty() || !(stack.getItem() instanceof TrackPlanningBlueprintItem)) {
            return false;
        }
        TrackPlanningBlueprintData data = TrackPlanningBlueprintData.read(stack);
        return data != null && id.equals(data.id);
    }

    public static List<StationEntry> listStations(MinecraftServer server, ResourceKey<Level> dimension) {
        List<StationEntry> result = new ArrayList<>();
        try {
            for (TrackGraph graph : RailwaySavedData.load(server).getTrackNetworks().values()) {
                for (GlobalStation station : graph.getPoints(EdgePointType.STATION)) {
                    if (station == null || station.id == null || station.blockEntityPos == null
                            || station.blockEntityDimension == null
                            || !station.blockEntityDimension.equals(dimension)) {
                        continue;
                    }
                    Vec3 track = trackPoint(graph, station);
                    double tx = track != null ? track.x : station.blockEntityPos.getX() + 0.5;
                    double ty = track != null ? track.y : station.blockEntityPos.getY() + 0.5;
                    double tz = track != null ? track.z : station.blockEntityPos.getZ() + 0.5;
                    result.add(new StationEntry(station.id, station.name == null ? "" : station.name,
                            station.blockEntityPos.immutable(), tx, ty, tz));
                }
            }
        } catch (Throwable throwable) {
            LOGGER.warn("Could not read Create stations for the blueprint: {}", throwable.toString());
        }
        result.sort(Comparator.comparing(StationEntry::name, String.CASE_INSENSITIVE_ORDER));
        return result;
    }

    /**
     * World position of a station's point on its Create track edge. This is
     * the position trains actually stop at (also correct on Bezier curves),
     * unlike {@code blockEntityPos} which is just the station block.
     */
    public static Vec3 trackPoint(TrackGraph graph, GlobalStation station) {
        if (graph == null || station == null || station.edgeLocation == null) {
            return null;
        }
        TrackNode node1 = graph.locateNode(station.edgeLocation.getFirst());
        TrackNode node2 = graph.locateNode(station.edgeLocation.getSecond());
        if (node1 == null || node2 == null) {
            return null;
        }
        TrackEdge edge = graph.getConnection(Couple.create(node1, node2));
        if (edge == null) {
            return null;
        }
        double length = edge.getLength();
        if (!(length > 0.0) || !Double.isFinite(length)) {
            return null;
        }
        // TrackEdge.getPosition expects a normalized 0..1 fraction along the
        // edge (for straight tracks it is passed to VecHelper.lerp directly),
        // exactly like Create's own TrainMapManager does:
        // getLocationOn(edge) is a block distance and must be divided by the
        // edge length before calling getPosition.
        double fraction = station.getLocationOn(edge) / length;
        if (!Double.isFinite(fraction)) {
            return null;
        }
        fraction = Math.max(0.0, Math.min(1.0, fraction));
        Vec3 point = edge.getPosition(graph, fraction);
        if (point == null || !Double.isFinite(point.x) || !Double.isFinite(point.y) || !Double.isFinite(point.z)) {
            return null;
        }
        return point;
    }

    public static void onBlueprintUsed(ServerPlayer player, ItemStack stack, TrackPlanningBlueprintData data, int slot) {
        OPEN_SLOTS.put(player.getUUID(), slot);
        SurveySession session = SESSIONS.get(player.getUUID());
        if (data.surveying && (session == null || !data.id.equals(session.blueprintId) || session.slot != slot)) {
            data.surveying = false;
            data.revision++;
            data.write(stack);
            SESSIONS.remove(player.getUUID());
        }
        refreshStations(player, stack, data);
        sendSync(player, data);
        sendStations(player, data);
    }

    /** Refresh stored station names / track points from the live Create network. */
    private static boolean refreshStations(ServerPlayer player, ItemStack stack, TrackPlanningBlueprintData data) {
        if (data == null || data.dimension == null || data.stations.isEmpty()) {
            return false;
        }
        ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, data.dimension);
        Map<UUID, StationEntry> live = new HashMap<>();
        for (StationEntry entry : listStations(player.server, key)) {
            live.put(entry.id(), entry);
        }
        boolean changed = false;
        for (int i = 0; i < data.stations.size(); i++) {
            StationEntry old = data.stations.get(i);
            StationEntry fresh = live.get(old.id());
            if (fresh != null && !fresh.equals(old)) {
                data.stations.set(i, fresh);
                changed = true;
            }
        }
        if (changed) {
            data.revision++;
            data.write(stack);
            player.getInventory().setChanged();
        }
        return changed;
    }

    private static void sendSync(ServerPlayer player, TrackPlanningBlueprintData data) {
        PacketDistributor.sendToPlayer(player, new BlueprintSyncPayload(data.toTag()));
    }

    private static void sendStations(ServerPlayer player, TrackPlanningBlueprintData data) {
        if (data.dimension == null) {
            PacketDistributor.sendToPlayer(player, new BlueprintStationListPayload(List.of()));
            return;
        }
        ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, data.dimension);
        PacketDistributor.sendToPlayer(player, new BlueprintStationListPayload(listStations(player.server, key)));
    }

    public static void handleAction(ServerPlayer player, BlueprintActionPayload payload) {
        if (payload == null || payload.blueprintId() == null) {
            return;
        }
        if (!OdditiesServerConfig.isTrackPlanningBlueprintEnabled()) {
            message(player, "message.create_oddities.track_planning_blueprint.disabled");
            return;
        }
        ItemStack stack = findBlueprint(player, payload.blueprintId());
        TrackPlanningBlueprintData data = stack.isEmpty() ? null : TrackPlanningBlueprintData.read(stack);
        if (data == null || data.id == null || !data.id.equals(payload.blueprintId())) {
            message(player, "message.create_oddities.track_planning_blueprint.not_found");
            return;
        }
        if (data.dimension == null || !player.level().dimension().location().equals(data.dimension)) {
            message(player, "message.create_oddities.track_planning_blueprint.wrong_dimension");
            return;
        }
        switch (payload.action()) {
            case BlueprintActionPayload.REQUEST_SYNC -> {
                refreshStations(player, stack, data);
                sendSync(player, data);
                sendStations(player, data);
            }
            case BlueprintActionPayload.REQUEST_STATIONS -> {
                if (refreshStations(player, stack, data)) {
                    sendSync(player, data);
                }
                sendStations(player, data);
            }
            case BlueprintActionPayload.TOGGLE_SURVEY -> toggleSurvey(player, stack, data);
            case BlueprintActionPayload.CLEAN_OUTSIDE -> cleanOutside(player, stack, data);
            case BlueprintActionPayload.ADD_STATION -> addStation(player, stack, data, payload.argument());
            case BlueprintActionPayload.REMOVE_STATION -> removeStation(player, stack, data, payload.argument());
            default -> {
            }
        }
    }

    private static void toggleSurvey(ServerPlayer player, ItemStack stack, TrackPlanningBlueprintData data) {
        if (data.surveying) {
            data.surveying = false;
            data.revision++;
            data.write(stack);
            SESSIONS.remove(player.getUUID());
            player.getInventory().setChanged();
            sendSync(player, data);
            message(player, "message.create_oddities.track_planning_blueprint.survey_stopped");
            return;
        }
        if (data.stations.isEmpty()) {
            message(player, "message.create_oddities.track_planning_blueprint.need_station");
            return;
        }
        endSession(player);
        data.surveying = true;
        data.revision++;
        data.write(stack);
        int slot = OPEN_SLOTS.getOrDefault(player.getUUID(), player.getInventory().selected);
        SurveySession session = new SurveySession(data.id, player.level().dimension(), slot);
        SESSIONS.put(player.getUUID(), session);
        player.getInventory().setChanged();
        sendSync(player, data);
        message(player, "message.create_oddities.track_planning_blueprint.survey_started");
    }

    private static void endSession(ServerPlayer player) {
        SurveySession old = SESSIONS.remove(player.getUUID());
        if (old == null) {
            return;
        }
        ItemStack oldStack = blueprintInSlot(player, old.slot, old.blueprintId);
        if (!oldStack.isEmpty()) {
            TrackPlanningBlueprintData oldData = TrackPlanningBlueprintData.read(oldStack);
            if (oldData != null && oldData.surveying) {
                oldData.surveying = false;
                oldData.revision++;
                oldData.write(oldStack);
                player.getInventory().setChanged();
            }
        }
    }

    private static int scanRadius(ServerPlayer player) {
        return Math.min(Math.max(2, player.requestedViewDistance()), 32);
    }

    private static void cleanOutside(ServerPlayer player, ItemStack stack, TrackPlanningBlueprintData data) {
        TrackPlanRange range = data.range();
        if (range == null) {
            message(player, "message.create_oddities.track_planning_blueprint.need_station");
            return;
        }
        int removed = data.cleanOutside(range);
        if (removed > 0) {
            data.revision++;
            data.write(stack);
            player.getInventory().setChanged();
            sendSync(player, data);
        }
        player.displayClientMessage(Component.translatable(
                "message.create_oddities.track_planning_blueprint.cleaned", removed), true);
    }

    private static void addStation(ServerPlayer player, ItemStack stack, TrackPlanningBlueprintData data, String argument) {
        UUID stationId = parseUuid(argument);
        if (stationId == null) {
            return;
        }
        ResourceKey<Level> dimension = ResourceKey.create(Registries.DIMENSION, data.dimension);
        StationEntry found = null;
        for (StationEntry entry : listStations(player.server, dimension)) {
            if (stationId.equals(entry.id())) {
                found = entry;
                break;
            }
        }
        if (found == null) {
            message(player, "message.create_oddities.track_planning_blueprint.station_missing");
            return;
        }
        for (StationEntry existing : data.stations) {
            if (stationId.equals(existing.id())) {
                sendSync(player, data);
                return;
            }
        }
        data.stations.add(found);
        data.revision++;
        data.write(stack);
        player.getInventory().setChanged();
        sendSync(player, data);
    }

    private static void removeStation(ServerPlayer player, ItemStack stack, TrackPlanningBlueprintData data, String argument) {
        UUID stationId = parseUuid(argument);
        if (stationId == null) {
            return;
        }
        boolean removed = data.stations.removeIf(station -> stationId.equals(station.id()));
        if (!removed) {
            sendSync(player, data);
            return;
        }
        boolean stopSurvey = data.stations.isEmpty() && data.surveying;
        if (stopSurvey) {
            data.surveying = false;
            SESSIONS.remove(player.getUUID());
        }
        data.revision++;
        data.write(stack);
        player.getInventory().setChanged();
        sendSync(player, data);
    }

    private static UUID parseUuid(String value) {
        try {
            return value == null ? null : UUID.fromString(value);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server == null || SESSIONS.isEmpty()) {
            return;
        }
        serverTicks++;
        var iterator = SESSIONS.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, SurveySession> entry = iterator.next();
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            SurveySession session = entry.getValue();
            if (player == null) {
                iterator.remove();
                continue;
            }
            ItemStack stack = blueprintInSlot(player, session.slot, session.blueprintId);
            TrackPlanningBlueprintData data = stack.isEmpty() ? null : TrackPlanningBlueprintData.read(stack);
            boolean stop = data == null || !data.surveying || data.id == null
                    || !data.id.equals(session.blueprintId)
                    || player.level().dimension() != session.dimension
                    || !OdditiesServerConfig.isTrackPlanningBlueprintEnabled();
            if (stop) {
                if (data != null && data.surveying) {
                    data.surveying = false;
                    data.revision++;
                    data.write(stack);
                    player.getInventory().setChanged();
                    sendSync(player, data);
                    message(player, "message.create_oddities.track_planning_blueprint.survey_stopped");
                }
                iterator.remove();
                continue;
            }
            if (serverTicks % SCAN_INTERVAL_TICKS != 0) {
                continue;
            }
            scanSession(player, session, stack, data);
        }
    }

    /**
     * While the survey is active, directly scan the chunks currently loaded in
     * the player's view radius. Every loaded chunk inside the blueprint range
     * that has not been recorded yet is sampled and stored; no load-time history
     * or view-exit tracking is needed.
     */
    private static void scanSession(ServerPlayer player, SurveySession session, ItemStack stack,
                                    TrackPlanningBlueprintData data) {
        TrackPlanRange range = data.range();
        if (range == null) {
            return;
        }
        ServerLevel level = player.serverLevel();
        ChunkPos center = player.chunkPosition();
        int radius = scanRadius(player);
        int changed = 0;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                int cx = center.x + dx;
                int cz = center.z + dz;
                long key = ChunkPos.asLong(cx, cz);
                if (data.terrain.containsKey(key) || !range.intersectsChunk(cx, cz)) {
                    continue;
                }
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) {
                    continue;
                }
                data.terrain.put(key, sampleHeights(level, chunk));
                changed++;
            }
        }
        if (changed > 0) {
            data.revision++;
            data.write(stack);
            player.getInventory().setChanged();
            sendSync(player, data);
        }
    }

    private static int[] sampleHeights(ServerLevel level, LevelChunk chunk) {
        int[] heights = new int[TrackPlanningBlueprintData.SAMPLES_PER_CHUNK];
        ChunkPos chunkPos = chunk.getPos();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int minY = level.getMinBuildHeight();
        for (int sx = 0; sx < TrackPlanningBlueprintData.SAMPLE_SIZE; sx++) {
            for (int sz = 0; sz < TrackPlanningBlueprintData.SAMPLE_SIZE; sz++) {
                int localX = sx * 4 + 2;
                int localZ = sz * 4 + 2;
                int worldX = chunkPos.getMinBlockX() + localX;
                int worldZ = chunkPos.getMinBlockZ() + localZ;
                int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, localX, localZ) - 1;
                for (; y >= minY; y--) {
                    BlockState state = level.getBlockState(pos.set(worldX, y, worldZ));
                    if (state.isAir()) {
                        continue;
                    }
                    // Skip vegetation and trees: they are not terrain surface.
                    if (state.is(BlockTags.LEAVES) || state.getBlock() instanceof LeavesBlock
                            || state.is(BlockTags.LOGS)) {
                        continue;
                    }
                    boolean noCollision = state.getCollisionShape(level, pos).isEmpty();
                    if (noCollision && state.getFluidState().isEmpty()) {
                        // Grass, flowers, crops, saplings, snow-free plants etc.
                        continue;
                    }
                    break;
                }
                heights[sx * 4 + sz] = Math.max(y, minY);
            }
        }
        return heights;
    }

    /**
     * Saves a client-drafted plan after re-validating every segment against
     * the 16-direction grid, the blueprint's current range and its surveyed
     * chunks. The plan revision is used as an optimistic lock.
     */
    public static void handleSavePlan(ServerPlayer player, BlueprintPlanSavePayload payload) {
        if (payload == null || payload.blueprintId() == null) {
            return;
        }
        if (!OdditiesServerConfig.isTrackPlanningBlueprintEnabled()) {
            sendPlanResult(player, false, "message.create_oddities.track_planning_blueprint.disabled");
            return;
        }
        ItemStack stack = findBlueprint(player, payload.blueprintId());
        TrackPlanningBlueprintData data = stack.isEmpty() ? null : TrackPlanningBlueprintData.read(stack);
        if (data == null || data.id == null || !data.id.equals(payload.blueprintId())) {
            sendPlanResult(player, false, "message.create_oddities.track_planning_blueprint.not_found");
            return;
        }
        if (data.dimension == null || !player.level().dimension().location().equals(data.dimension)) {
            sendPlanResult(player, false, "message.create_oddities.track_planning_blueprint.wrong_dimension");
            return;
        }
        if (payload.basePlanRevision() != data.planRevision) {
            sendPlanResult(player, false, TrackPlan.errorKey("stale"));
            return;
        }
        TrackPlan plan = TrackPlan.fromTag(payload.plan());
        String errorKey = validatePlan(plan, data);
        if (errorKey != null) {
            sendPlanResult(player, false, errorKey);
            return;
        }
        data.plan.replaceWith(plan);
        data.planRevision++;
        data.revision++;
        data.write(stack);
        player.getInventory().setChanged();
        sendSync(player, data);
        sendPlanResult(player, true, "screen.create_oddities.track_planning_blueprint.save.saved");
    }

    /** Returns a translation key for the first validation failure, or null when valid. */
    private static String validatePlan(TrackPlan plan, TrackPlanningBlueprintData data) {
        TrackPlanRange range = data.range();
        if (range == null) {
            return "message.create_oddities.track_planning_blueprint.need_station";
        }
        String geometryError = plan.firstErrorToken();
        if (geometryError != null) {
            return TrackPlan.errorKey(geometryError);
        }
        for (TrackPlan.PlanNode node : plan.nodes) {
            if (!range.contains(node.x, node.z)
                    || !isSurveyed(data, (int) Math.floor(node.x), (int) Math.floor(node.z))) {
                return TrackPlan.errorKey("unsurveyed");
            }
        }
        for (TrackPlan.PlanSegment segment : plan.segments) {
            TrackPlan.SegmentGeometry geometry = plan.analyze(segment);
            if (!geometry.valid()) {
                return TrackPlan.errorKey(geometry.error());
            }
            TrackPlan.PlanNode from = plan.findNode(segment.from);
            for (int[] block : TrackPlan.blockPositions(from, geometry)) {
                int bx = block[0];
                int bz = block[1];
                if (!range.contains(bx + 0.5, bz + 0.5) || !isSurveyed(data, bx, bz)) {
                    return TrackPlan.errorKey("unsurveyed");
                }
            }
        }
        double maxCurveDistance = TrackCurveGeometry.maxPlacementLength();
        for (TrackPlan.PlanCurve curve : plan.curves) {
            TrackPlan.PlanNode from = plan.findNode(curve.from);
            TrackPlan.PlanNode to = plan.findNode(curve.to);
            TrackCurveGeometry.Info info = TrackCurveGeometry.analyze(curve, from, to);
            if (!info.valid()) {
                return TrackPlan.errorKey(info.error());
            }
            double distance = Math.hypot(to.x - from.x, to.z - from.z);
            if (distance > maxCurveDistance + 1.0E-6) {
                return TrackPlan.errorKey("too_far");
            }
            try {
                for (Vec3 point : TrackCurveGeometry.sample(
                        TrackCurveGeometry.connection(curve, from, to), 800)) {
                    int bx = (int) Math.floor(point.x);
                    int bz = (int) Math.floor(point.z);
                    if (!range.contains(point.x, point.z) || !isSurveyed(data, bx, bz)) {
                        return TrackPlan.errorKey("unsurveyed");
                    }
                }
            } catch (Throwable throwable) {
                return TrackPlan.errorKey("curve_invalid");
            }
        }
        return null;
    }

    private static boolean isSurveyed(TrackPlanningBlueprintData data, int blockX, int blockZ) {
        int chunkX = blockX >> 4;
        int chunkZ = blockZ >> 4;
        return data.terrain.containsKey(ChunkPos.asLong(chunkX, chunkZ));
    }

    private static void sendPlanResult(ServerPlayer player, boolean success, String messageKey) {
        PacketDistributor.sendToPlayer(player, new BlueprintPlanResultPayload(success, messageKey));
    }

    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        endSession(player);
        OPEN_SLOTS.remove(player.getUUID());
    }

    public static void onServerStopped(ServerStoppedEvent event) {
        SESSIONS.clear();
        OPEN_SLOTS.clear();
        serverTicks = 0L;
    }

    private static void message(ServerPlayer player, String key) {
        player.displayClientMessage(Component.translatable(key), false);
    }
}
