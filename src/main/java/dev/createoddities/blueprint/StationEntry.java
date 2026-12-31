package dev.createoddities.blueprint;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

import java.util.UUID;

public record StationEntry(UUID id, String name, BlockPos pos) {
    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("id", id);
        tag.putString("name", name == null ? "" : name);
        tag.putInt("x", pos.getX());
        tag.putInt("y", pos.getY());
        tag.putInt("z", pos.getZ());
        return tag;
    }

    public static StationEntry load(CompoundTag tag) {
        UUID id = tag.hasUUID("id") ? tag.getUUID("id") : null;
        if (id == null) {
            return null;
        }
        return new StationEntry(id, tag.getString("name"),
                new BlockPos(tag.getInt("x"), tag.getInt("y"), tag.getInt("z")));
    }
}
