package dev.createoddities.blueprint;

import com.simibubi.create.content.trains.RailwaySavedData;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.station.GlobalStation;
import dev.createoddities.config.OdditiesServerConfig;
import dev.createoddities.content.blueprint.TrackPlanningBlueprintItem;
import dev.createoddities.network.BlueprintActionPayload;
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
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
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
    private static long serverTicks;

    private static final class SurveySession {
        final UUID blueprintId;
        final ResourceKey<Level> dimension;
        /** Chunks that loaded inside this player's view after the survey was enabled. */
        final Set<Long> newlyLoaded = new HashSet<>();

        SurveySession(UUID blueprintId, ResourceKey<Level> dimension) {
            this.blueprintId = blueprintId;
            this.dimension = dimension;
        }
    }

    private BlueprintServer() {
    }

    public static ItemStack findBlueprint(ServerPlayer player, UUID blueprintId) {
        if (blueprintId == null) {
            return ItemStack.EMPTY;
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
                    result.add(new StationEntry(station.id, station.name == null ? "" : station.name,
                            station.blockEntityPos.immutable()));
                }
            }
        } catch (Throwable throwable) {
            LOGGER.warn("Could not read Create stations for the blueprint: {}", throwable.toString());
        }
        result.sort(Comparator.comparing(StationEntry::name, String.CASE_INSENSITIVE_ORDER));
        return result;
    }

    public static void onBlueprintUsed(ServerPlayer player, ItemStack stack, TrackPlanningBlueprintData data) {
        SurveySession session = SESSIONS.get(player.getUUID());
        if (data.surveying && (session == null || !data.id.equals(session.blueprintId))) {
            data.surveying = false;
            data.write(stack);
        }
        sendSync(player, data);
        sendStations(player, data);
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
                sendSync(player, data);
                sendStations(player, data);
            }
            case BlueprintActionPayload.REQUEST_STATIONS -> sendStations(player, data);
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
        SurveySession session = new SurveySession(data.id, player.level().dimension());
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
        ItemStack oldStack = findBlueprint(player, old.blueprintId);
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
            ItemStack stack = findBlueprint(player, session.blueprintId);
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

    private static void scanSession(ServerPlayer player, SurveySession session, ItemStack stack,
                                    TrackPlanningBlueprintData data) {
        TrackPlanRange range = data.range();
        if (range == null) {
            session.newlyLoaded.clear();
            return;
        }
        if (session.newlyLoaded.isEmpty()) {
            return;
        }
        ServerLevel level = player.serverLevel();
        int changed = 0;
        for (long key : new ArrayList<>(session.newlyLoaded)) {
            int cx = ChunkPos.getX(key);
            int cz = ChunkPos.getZ(key);
            session.newlyLoaded.remove(key);
            LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
            if (chunk == null || data.terrain.containsKey(key) || !range.containsChunk(cx, cz)) {
                continue;
            }
            data.terrain.put(key, sampleHeights(chunk));
            changed++;
        }
        if (changed > 0) {
            data.revision++;
            data.write(stack);
            player.getInventory().setChanged();
            sendSync(player, data);
        }
    }

    /**
     * Chunks that load inside an active surveyor's view are queued for the next
     * record scan. Chunks that were already loaded when the survey was enabled
     * never fire this event until they unload and load again, which matches the
     * "only chunks loaded after enabling" rule.
     */
    public static void onChunkLoad(net.neoforged.neoforge.event.level.ChunkEvent.Load event) {
        if (SESSIONS.isEmpty() || !(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        if (!OdditiesServerConfig.isTrackPlanningBlueprintEnabled()) {
            return;
        }
        ChunkPos pos = event.getChunk().getPos();
        long key = ChunkPos.asLong(pos.x, pos.z);
        ResourceKey<Level> dimension = level.dimension();
        MinecraftServer server = level.getServer();
        for (Map.Entry<UUID, SurveySession> entry : SESSIONS.entrySet()) {
            SurveySession session = entry.getValue();
            if (!dimension.equals(session.dimension)) {
                continue;
            }
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            if (player == null || player.serverLevel() != level) {
                continue;
            }
            ChunkPos center = player.chunkPosition();
            int radius = scanRadius(player);
            if (Math.abs(pos.x - center.x) <= radius && Math.abs(pos.z - center.z) <= radius) {
                session.newlyLoaded.add(key);
            }
        }
    }

    private static int[] sampleHeights(LevelChunk chunk) {
        int[] heights = new int[TrackPlanningBlueprintData.SAMPLES_PER_CHUNK];
        for (int sx = 0; sx < TrackPlanningBlueprintData.SAMPLE_SIZE; sx++) {
            for (int sz = 0; sz < TrackPlanningBlueprintData.SAMPLE_SIZE; sz++) {
                int localX = sx * 4 + 2;
                int localZ = sz * 4 + 2;
                heights[sx * 4 + sz] = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, localX, localZ) - 1;
            }
        }
        return heights;
    }

    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        endSession(player);
    }

    public static void onServerStopped(ServerStoppedEvent event) {
        SESSIONS.clear();
        serverTicks = 0L;
    }

    private static void message(ServerPlayer player, String key) {
        player.displayClientMessage(Component.translatable(key), false);
    }
}
