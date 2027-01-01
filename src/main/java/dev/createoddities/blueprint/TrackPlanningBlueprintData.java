package dev.createoddities.blueprint;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Persistent data of one Track Planning Blueprint item. */
public final class TrackPlanningBlueprintData {
    public static final String ROOT_KEY = "TrackPlanningBlueprint";
    public static final int FORMAT_VERSION = 3;
    public static final int SAMPLE_SIZE = 4;
    public static final int SAMPLES_PER_CHUNK = SAMPLE_SIZE * SAMPLE_SIZE;

    public UUID id;
    public ResourceLocation dimension;
    public int revision;
    public int planRevision;
    public boolean surveying;
    /** Saved planning geometry (straight segments for now; curves/ramps later). */
    public final TrackPlan plan = new TrackPlan();
    public final List<StationEntry> stations = new ArrayList<>();
    /** Chunk long -> 16 surface heights (4x4 samples at local x/z = sx*4+2). */
    public final Map<Long, int[]> terrain = new HashMap<>();

    public static TrackPlanningBlueprintData createNew(ResourceLocation dimension) {
        TrackPlanningBlueprintData data = new TrackPlanningBlueprintData();
        data.id = UUID.randomUUID();
        data.dimension = dimension;
        data.revision = 1;
        return data;
    }

    public void ensureId() {
        if (id == null) {
            id = UUID.randomUUID();
        }
    }

    public TrackPlanRange range() {
        List<int[]> points = new ArrayList<>(stations.size());
        for (StationEntry station : stations) {
            points.add(new int[]{station.pos().getX(), station.pos().getZ()});
        }
        return TrackPlanRange.fromStationBlocks(points);
    }

    /** Deep copy, used for the client-side unsaved draft and sync merging. */
    public TrackPlanningBlueprintData copy() {
        TrackPlanningBlueprintData copy = new TrackPlanningBlueprintData();
        copy.id = id;
        copy.dimension = dimension;
        copy.revision = revision;
        copy.planRevision = planRevision;
        copy.surveying = surveying;
        copy.stations.addAll(stations);
        for (Map.Entry<Long, int[]> entry : terrain.entrySet()) {
            copy.terrain.put(entry.getKey(), entry.getValue().clone());
        }
        copy.plan.replaceWith(plan);
        return copy;
    }

    public int cleanOutside(TrackPlanRange range) {
        if (range == null) {
            return 0;
        }
        int removed = 0;
        var iterator = terrain.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Long, int[]> entry = iterator.next();
            long key = entry.getKey();
            if (!range.intersectsChunk(ChunkPos.getX(key), ChunkPos.getZ(key))) {
                iterator.remove();
                removed++;
            }
        }
        return removed;
    }

    public CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("formatVersion", FORMAT_VERSION);
        if (id != null) {
            tag.putUUID("id", id);
        }
        if (dimension != null) {
            tag.putString("dimension", dimension.toString());
        }
        tag.putInt("revision", revision);
        tag.putInt("planRevision", planRevision);
        tag.putBoolean("surveying", surveying);
        ListTag stationList = new ListTag();
        for (StationEntry station : stations) {
            stationList.add(station.save());
        }
        tag.put("stations", stationList);
        ListTag terrainList = new ListTag();
        for (Map.Entry<Long, int[]> entry : terrain.entrySet()) {
            CompoundTag chunk = new CompoundTag();
            chunk.putInt("x", ChunkPos.getX(entry.getKey()));
            chunk.putInt("z", ChunkPos.getZ(entry.getKey()));
            chunk.putIntArray("h", entry.getValue());
            terrainList.add(chunk);
        }
        tag.put("terrain", terrainList);
        tag.put("plan", plan.toTag());
        return tag;
    }

    public static TrackPlanningBlueprintData fromTag(CompoundTag tag) {
        if (tag == null || tag.isEmpty()) {
            return null;
        }
        TrackPlanningBlueprintData data = new TrackPlanningBlueprintData();
        data.id = tag.hasUUID("id") ? tag.getUUID("id") : null;
        data.dimension = tag.contains("dimension", Tag.TAG_STRING)
                ? ResourceLocation.tryParse(tag.getString("dimension")) : null;
        data.revision = tag.getInt("revision");
        data.planRevision = tag.getInt("planRevision");
        data.surveying = tag.getBoolean("surveying");
        ListTag stationList = tag.getList("stations", Tag.TAG_COMPOUND);
        for (int i = 0; i < stationList.size(); i++) {
            StationEntry station = StationEntry.load(stationList.getCompound(i));
            if (station != null) {
                data.stations.add(station);
            }
        }
        ListTag terrainList = tag.getList("terrain", Tag.TAG_COMPOUND);
        for (int i = 0; i < terrainList.size(); i++) {
            CompoundTag chunk = terrainList.getCompound(i);
            int[] heights = chunk.getIntArray("h");
            if (heights.length == SAMPLES_PER_CHUNK) {
                data.terrain.put(ChunkPos.asLong(chunk.getInt("x"), chunk.getInt("z")), heights);
            }
        }
        // Format 1 heights included trees/grass; drop them so the map is re-surveyed
        // with the clean ground-surface sampling. Format 3 only adds the planning
        // geometry and keeps all existing survey data.
        if (tag.getInt("formatVersion") < 2) {
            data.terrain.clear();
        }
        data.plan.replaceWith(TrackPlan.fromTag(tag.getCompound("plan")));
        return data;
    }

    public static TrackPlanningBlueprintData read(ItemStack stack) {
        CompoundTag root = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        if (!root.contains(ROOT_KEY, Tag.TAG_COMPOUND)) {
            return null;
        }
        return fromTag(root.getCompound(ROOT_KEY));
    }

    public void write(ItemStack stack) {
        CompoundTag root = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        root.put(ROOT_KEY, toTag());
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(root));
    }
}
