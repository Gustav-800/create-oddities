package dev.createoddities.blueprint;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.util.UUID;

/**
 * One Create station referenced by a blueprint.
 *
 * <p>{@code pos} is the station block itself and is still what the blueprint
 * range is computed from (as in earlier versions). {@code trackX/Y/Z} is the
 * actual point on the Create track edge (straight or curved) where the
 * station marker is drawn on the map.</p>
 */
public record StationEntry(UUID id, String name, BlockPos pos,
                           double trackX, double trackY, double trackZ) {
    /**
     * Version of the cached track point. Version 2 is the first one computed
     * with the proper normalized edge fraction (distance / edge length);
     * earlier data may contain extrapolated wrong points and is ignored.
     */
    private static final int TRACK_FORMAT = 2;

    /** Legacy/fallback: no track point known, use the station block centre. */
    public StationEntry(UUID id, String name, BlockPos pos) {
        this(id, name, pos, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("id", id);
        tag.putString("name", name == null ? "" : name);
        tag.putInt("x", pos.getX());
        tag.putInt("y", pos.getY());
        tag.putInt("z", pos.getZ());
        tag.putInt("trackFormat", TRACK_FORMAT);
        tag.putDouble("trackX", trackX);
        tag.putDouble("trackY", trackY);
        tag.putDouble("trackZ", trackZ);
        return tag;
    }

    public static StationEntry load(CompoundTag tag) {
        UUID id = tag.hasUUID("id") ? tag.getUUID("id") : null;
        if (id == null) {
            return null;
        }
        BlockPos pos = new BlockPos(tag.getInt("x"), tag.getInt("y"), tag.getInt("z"));
        if (tag.getInt("trackFormat") >= TRACK_FORMAT
                && tag.contains("trackX", Tag.TAG_DOUBLE) && tag.contains("trackY", Tag.TAG_DOUBLE)
                && tag.contains("trackZ", Tag.TAG_DOUBLE)) {
            return new StationEntry(id, tag.getString("name"), pos,
                    tag.getDouble("trackX"), tag.getDouble("trackY"), tag.getDouble("trackZ"));
        }
        return new StationEntry(id, tag.getString("name"), pos);
    }
}
