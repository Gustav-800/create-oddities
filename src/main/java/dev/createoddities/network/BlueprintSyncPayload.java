package dev.createoddities.network;

import dev.createoddities.CreateOddities;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record BlueprintSyncPayload(CompoundTag data) implements CustomPacketPayload {
    public static final Type<BlueprintSyncPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(CreateOddities.MODID, "blueprint_sync"));
    public static final StreamCodec<RegistryFriendlyByteBuf, BlueprintSyncPayload> STREAM_CODEC =
            StreamCodec.of(BlueprintSyncPayload::encode, BlueprintSyncPayload::decode);

    private static void encode(RegistryFriendlyByteBuf buf, BlueprintSyncPayload payload) {
        buf.writeNbt(payload.data());
    }

    private static BlueprintSyncPayload decode(RegistryFriendlyByteBuf buf) {
        return new BlueprintSyncPayload(buf.readNbt());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
