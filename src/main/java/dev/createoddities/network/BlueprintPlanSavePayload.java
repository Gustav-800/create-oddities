package dev.createoddities.network;

import dev.createoddities.CreateOddities;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/** C2S: save a client draft plan with optimistic locking on the plan revision. */
public record BlueprintPlanSavePayload(UUID blueprintId, int basePlanRevision, CompoundTag plan)
        implements CustomPacketPayload {
    public static final Type<BlueprintPlanSavePayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(CreateOddities.MODID, "blueprint_plan_save"));
    public static final StreamCodec<RegistryFriendlyByteBuf, BlueprintPlanSavePayload> STREAM_CODEC =
            StreamCodec.of(BlueprintPlanSavePayload::encode, BlueprintPlanSavePayload::decode);

    private static void encode(RegistryFriendlyByteBuf buf, BlueprintPlanSavePayload payload) {
        buf.writeUUID(payload.blueprintId());
        buf.writeVarInt(payload.basePlanRevision());
        buf.writeNbt(payload.plan() == null ? new CompoundTag() : payload.plan());
    }

    private static BlueprintPlanSavePayload decode(RegistryFriendlyByteBuf buf) {
        UUID id = buf.readUUID();
        int revision = buf.readVarInt();
        CompoundTag plan = buf.readNbt();
        return new BlueprintPlanSavePayload(id, revision, plan == null ? new CompoundTag() : plan);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
