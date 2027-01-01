package dev.createoddities.network;

import dev.createoddities.CreateOddities;
import dev.createoddities.blueprint.StationEntry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

public record BlueprintStationListPayload(List<StationEntry> stations) implements CustomPacketPayload {
    public static final Type<BlueprintStationListPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(CreateOddities.MODID, "blueprint_stations"));
    public static final StreamCodec<RegistryFriendlyByteBuf, BlueprintStationListPayload> STREAM_CODEC =
            StreamCodec.of(BlueprintStationListPayload::encode, BlueprintStationListPayload::decode);

    private static void encode(RegistryFriendlyByteBuf buf, BlueprintStationListPayload payload) {
        buf.writeVarInt(payload.stations().size());
        for (StationEntry station : payload.stations()) {
            buf.writeUUID(station.id());
            buf.writeUtf(station.name() == null ? "" : station.name(), 128);
            buf.writeBlockPos(station.pos());
            buf.writeDouble(station.trackX());
            buf.writeDouble(station.trackY());
            buf.writeDouble(station.trackZ());
        }
    }

    private static BlueprintStationListPayload decode(RegistryFriendlyByteBuf buf) {
        int count = Math.min(buf.readVarInt(), 4096);
        List<StationEntry> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            list.add(new StationEntry(buf.readUUID(), buf.readUtf(128), buf.readBlockPos(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble()));
        }
        return new BlueprintStationListPayload(List.copyOf(list));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
