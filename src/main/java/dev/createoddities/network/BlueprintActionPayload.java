package dev.createoddities.network;

import dev.createoddities.CreateOddities;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

public record BlueprintActionPayload(UUID blueprintId, int action, String argument) implements CustomPacketPayload {
    public static final int REQUEST_SYNC = 0;
    public static final int TOGGLE_SURVEY = 1;
    public static final int CLEAN_OUTSIDE = 2;
    public static final int ADD_STATION = 3;
    public static final int REMOVE_STATION = 4;
    public static final int REQUEST_STATIONS = 5;

    public static final Type<BlueprintActionPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(CreateOddities.MODID, "blueprint_action"));
    public static final StreamCodec<RegistryFriendlyByteBuf, BlueprintActionPayload> STREAM_CODEC =
            StreamCodec.of(BlueprintActionPayload::encode, BlueprintActionPayload::decode);

    private static void encode(RegistryFriendlyByteBuf buf, BlueprintActionPayload payload) {
        buf.writeUUID(payload.blueprintId());
        buf.writeVarInt(payload.action());
        buf.writeUtf(payload.argument() == null ? "" : payload.argument(), 64);
    }

    private static BlueprintActionPayload decode(RegistryFriendlyByteBuf buf) {
        return new BlueprintActionPayload(buf.readUUID(), buf.readVarInt(), buf.readUtf(64));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
