package dev.createoddities.network;

import dev.createoddities.CreateOddities;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Client -> server: whether this client wants far-train snapshot packets.
 * Sent on join and whenever the client's "DH far-distance train rendering"
 * switch changes. The server stops sending snapshots only to clients that
 * reported false; other clients keep receiving them normally.
 */
public record FarTrainSubscription(boolean wantsSync) implements CustomPacketPayload {
    public static final Type<FarTrainSubscription> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(CreateOddities.MODID, "far_train_subscription"));
    public static final StreamCodec<RegistryFriendlyByteBuf, FarTrainSubscription> STREAM_CODEC =
            StreamCodec.of(FarTrainSubscription::encode, FarTrainSubscription::decode);

    private static void encode(RegistryFriendlyByteBuf buf, FarTrainSubscription payload) {
        buf.writeBoolean(payload.wantsSync);
    }

    private static FarTrainSubscription decode(RegistryFriendlyByteBuf buf) {
        return new FarTrainSubscription(buf.readBoolean());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
