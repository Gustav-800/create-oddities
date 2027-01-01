package dev.createoddities.blueprint;

import net.minecraft.nbt.CompoundTag;

import java.util.List;
import java.util.UUID;

/** Latest blueprint data synced from the server to this client. */
public final class BlueprintClientState {
    private static volatile TrackPlanningBlueprintData data;
    private static volatile List<StationEntry> stations = List.of();
    private static volatile boolean lastPlanSaveSuccess;
    private static volatile String lastPlanMessageKey = "";
    private static volatile long lastPlanMessageTime;

    private BlueprintClientState() {
    }

    public static TrackPlanningBlueprintData data() {
        return data;
    }

    public static List<StationEntry> stations() {
        return stations;
    }

    public static void acceptSync(CompoundTag tag) {
        TrackPlanningBlueprintData parsed = TrackPlanningBlueprintData.fromTag(tag);
        if (parsed != null) {
            data = parsed;
        }
    }

    public static void acceptStations(List<StationEntry> entries) {
        stations = List.copyOf(entries);
    }

    public static void acceptPlanResult(boolean success, String messageKey) {
        lastPlanSaveSuccess = success;
        lastPlanMessageKey = messageKey == null ? "" : messageKey;
        lastPlanMessageTime = System.currentTimeMillis();
    }

    public static boolean lastPlanSaveSuccess() {
        return lastPlanSaveSuccess;
    }

    public static String lastPlanMessageKey() {
        return lastPlanMessageKey;
    }

    public static long lastPlanMessageTime() {
        return lastPlanMessageTime;
    }

    public static void resetForOpen(UUID id) {
        TrackPlanningBlueprintData current = data;
        if (id == null || current == null || current.id == null || !id.equals(current.id)) {
            data = null;
            stations = List.of();
            lastPlanSaveSuccess = false;
            lastPlanMessageKey = "";
            lastPlanMessageTime = 0L;
        }
    }

    public static void clear() {
        data = null;
        stations = List.of();
        lastPlanSaveSuccess = false;
        lastPlanMessageKey = "";
        lastPlanMessageTime = 0L;
    }
}
