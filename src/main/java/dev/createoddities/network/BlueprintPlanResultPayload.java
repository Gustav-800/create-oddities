package dev.createoddities.network;

import dev.createoddities.CreateOddities;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** S2C: result of a plan save request; {@code messageKey} is a translation key. */
public record BlueprintPlanResultPayload(boolean success, String messageKey) implements CustomPacketPayload {
    public static final Type<BlueprintPlanResultPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(CreateOddities.MODID, "blueprint_plan_result"));
    public static final StreamCodec<RegistryFriendlyByteBuf, BlueprintPlanResultPayload> STREAM_CODEC =
            StreamCodec.of(BlueprintPlanResultPayload::encode, BlueprintPlanResultPayload::decode);

    private static void encode(RegistryFriendlyByteBuf buf, BlueprintPlanResultPayload payload) {
        buf.writeBoolean(payload.success());
        buf.writeUtf(payload.messageKey() == null ? "" : payload.messageKey(), 128);
    }

    private static BlueprintPlanResultPayload decode(RegistryFriendlyByteBuf buf) {
        return new BlueprintPlanResultPayload(buf.readBoolean(), buf.readUtf(128));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
