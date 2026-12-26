package dev.createoddities.network;

import dev.createoddities.CreateOddities;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * Server -> client preview for the wrench track-removal mode. The server
 * resolves the actual removal path (including the shorter arc on loops) and
 * sends the highlighted block/curve positions for rendering.
 */
public record WrenchSelectionSync(ResourceLocation dimension, BlockPos first, BlockPos second,
                                  List<BlockPos> blocks, List<Integer> blockStates,
                                  List<Boolean> blockKeepTransverse,
                                  List<CurveOutlinePose> curveOutlines)
        implements CustomPacketPayload {
    public static final Type<WrenchSelectionSync> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(CreateOddities.MODID, "wrench_selection"));
    public static final StreamCodec<RegistryFriendlyByteBuf, WrenchSelectionSync> STREAM_CODEC =
            StreamCodec.of(WrenchSelectionSync::encode, WrenchSelectionSync::decode);

    private static void encode(RegistryFriendlyByteBuf buf, WrenchSelectionSync payload) {
        buf.writeResourceLocation(payload.dimension);
        writeOptionalPos(buf, payload.first);
        writeOptionalPos(buf, payload.second);
        writePosList(buf, payload.blocks);
        writeIntList(buf, payload.blockStates);
        buf.writeVarInt(payload.blockKeepTransverse.size());
        for (Boolean keep : payload.blockKeepTransverse) {
            buf.writeBoolean(keep);
        }
        buf.writeVarInt(payload.curveOutlines.size());
        for (CurveOutlinePose pose : payload.curveOutlines) {
            buf.writeFloat(pose.x());
            buf.writeFloat(pose.y());
            buf.writeFloat(pose.z());
            buf.writeFloat(pose.angleX());
            buf.writeFloat(pose.angleY());
            buf.writeBoolean(pose.keepTransverse());
        }
    }

    private static WrenchSelectionSync decode(RegistryFriendlyByteBuf buf) {
        ResourceLocation dimension = buf.readResourceLocation();
        BlockPos first = readOptionalPos(buf);
        BlockPos second = readOptionalPos(buf);
        List<BlockPos> blocks = readPosList(buf);
        List<Integer> blockStates = readIntList(buf);
        int keepCount = buf.readVarInt();
        if (keepCount < 0 || keepCount > 20000) {
            throw new IllegalArgumentException("Invalid keep-transverse count " + keepCount);
        }
        List<Boolean> blockKeepTransverse = new ArrayList<>(keepCount);
        for (int i = 0; i < keepCount; i++) {
            blockKeepTransverse.add(buf.readBoolean());
        }
        int boxCount = buf.readVarInt();
        if (boxCount < 0 || boxCount > 20000) {
            throw new IllegalArgumentException("Invalid curve outline pose count " + boxCount);
        }
        List<CurveOutlinePose> curveOutlines = new ArrayList<>(boxCount);
        for (int i = 0; i < boxCount; i++) {
            curveOutlines.add(new CurveOutlinePose(
                    buf.readFloat(), buf.readFloat(), buf.readFloat(),
                    buf.readFloat(), buf.readFloat(), buf.readBoolean()));
        }
        return new WrenchSelectionSync(dimension, first, second, blocks, blockStates,
                List.copyOf(blockKeepTransverse), List.copyOf(curveOutlines));
    }

    private static void writeOptionalPos(FriendlyByteBuf buf, BlockPos pos) {
        buf.writeBoolean(pos != null);
        if (pos != null) {
            buf.writeBlockPos(pos);
        }
    }

    private static BlockPos readOptionalPos(FriendlyByteBuf buf) {
        return buf.readBoolean() ? buf.readBlockPos() : null;
    }

    private static void writePosList(FriendlyByteBuf buf, List<BlockPos> positions) {
        buf.writeVarInt(positions.size());
        for (BlockPos pos : positions) {
            buf.writeBlockPos(pos);
        }
    }

    private static List<BlockPos> readPosList(FriendlyByteBuf buf) {
        int size = buf.readVarInt();
        if (size < 0 || size > 20000) {
            throw new IllegalArgumentException("Invalid track highlight size " + size);
        }
        List<BlockPos> positions = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            positions.add(buf.readBlockPos());
        }
        return List.copyOf(positions);
    }

    private static void writeIntList(FriendlyByteBuf buf, List<Integer> values) {
        buf.writeVarInt(values.size());
        for (Integer value : values) {
            buf.writeVarInt(value);
        }
    }

    private static List<Integer> readIntList(FriendlyByteBuf buf) {
        int size = buf.readVarInt();
        if (size < 0 || size > 20000) {
            throw new IllegalArgumentException("Invalid track state list size " + size);
        }
        List<Integer> values = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            values.add(buf.readVarInt());
        }
        return List.copyOf(values);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
