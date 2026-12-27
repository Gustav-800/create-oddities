package dev.createoddities.network;

import dev.createoddities.CreateOddities;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Prototype server -> client far-carriage snapshot. */
public record FarTrainSync(ResourceLocation dimension, List<CarriageSnapshot> carriages)
        implements CustomPacketPayload {
    public static final Type<FarTrainSync> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(CreateOddities.MODID, "far_train_sync"));
    public static final StreamCodec<RegistryFriendlyByteBuf, FarTrainSync> STREAM_CODEC =
            StreamCodec.of(FarTrainSync::encode, FarTrainSync::decode);

    public record CarriageSnapshot(UUID trainId, int carriageIndex, Vec3 position,
                                    float yaw, float pitch, int structureHash, CompoundTag structure,
                                    int bogeySpacing, List<BogeySnapshot> bogeys) {
    }

    public record BogeySnapshot(ResourceLocation style, ResourceLocation size,
                                boolean upsideDown, CompoundTag data,
                                float yaw, float pitch, float wheelAngle) {
    }

    private static void encode(RegistryFriendlyByteBuf buf, FarTrainSync payload) {
        buf.writeResourceLocation(payload.dimension());
        buf.writeVarInt(payload.carriages().size());
        for (CarriageSnapshot carriage : payload.carriages()) {
            buf.writeUUID(carriage.trainId());
            buf.writeVarInt(carriage.carriageIndex());
            buf.writeDouble(carriage.position().x);
            buf.writeDouble(carriage.position().y);
            buf.writeDouble(carriage.position().z);
            buf.writeFloat(carriage.yaw());
            buf.writeFloat(carriage.pitch());
            buf.writeVarInt(carriage.structureHash());
            buf.writeBoolean(carriage.structure() != null);
            if (carriage.structure() != null) {
                buf.writeNbt(carriage.structure());
            }
            buf.writeVarInt(carriage.bogeySpacing());
            buf.writeVarInt(carriage.bogeys().size());
            for (BogeySnapshot bogey : carriage.bogeys()) {
                buf.writeResourceLocation(bogey.style());
                buf.writeResourceLocation(bogey.size());
                buf.writeBoolean(bogey.upsideDown());
                buf.writeNbt(bogey.data());
                buf.writeFloat(bogey.yaw());
                buf.writeFloat(bogey.pitch());
                buf.writeFloat(bogey.wheelAngle());
            }
        }
    }

    private static FarTrainSync decode(RegistryFriendlyByteBuf buf) {
        ResourceLocation dimension = buf.readResourceLocation();
        int count = buf.readVarInt();
        if (count < 0 || count > 1024) {
            throw new IllegalArgumentException("Invalid far carriage count " + count);
        }
        List<CarriageSnapshot> carriages = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            UUID trainId = buf.readUUID();
            int index = buf.readVarInt();
            Vec3 position = new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
            float yaw = buf.readFloat();
            float pitch = buf.readFloat();
            int hash = buf.readVarInt();
            CompoundTag structure = buf.readBoolean() ? buf.readNbt() : null;
            int bogeySpacing = buf.readVarInt();
            int bogeyCount = buf.readVarInt();
            if (bogeyCount < 0 || bogeyCount > 4) {
                throw new IllegalArgumentException("Invalid bogey count " + bogeyCount);
            }
            List<BogeySnapshot> bogeys = new ArrayList<>(bogeyCount);
            for (int j = 0; j < bogeyCount; j++) {
                ResourceLocation style = buf.readResourceLocation();
                ResourceLocation size = buf.readResourceLocation();
                boolean upsideDown = buf.readBoolean();
                CompoundTag data = buf.readNbt();
                float bogeyYaw = buf.readFloat();
                float bogeyPitch = buf.readFloat();
                float wheelAngle = buf.readFloat();
                bogeys.add(new BogeySnapshot(style, size, upsideDown, data,
                        bogeyYaw, bogeyPitch, wheelAngle));
            }
            carriages.add(new CarriageSnapshot(trainId, index, position, yaw, pitch, hash, structure,
                    bogeySpacing, List.copyOf(bogeys)));
        }
        return new FarTrainSync(dimension, List.copyOf(carriages));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
