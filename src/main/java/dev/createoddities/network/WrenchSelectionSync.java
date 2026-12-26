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
                                  List<BlockPos> blocks, List<BlockPos> curvePoints)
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
        writePosList(buf, payload.curvePoints);
    }

    private static WrenchSelectionSync decode(RegistryFriendlyByteBuf buf) {
        ResourceLocation dimension = buf.readResourceLocation();
        BlockPos first = readOptionalPos(buf);
        BlockPos second = readOptionalPos(buf);
        List<BlockPos> blocks = readPosList(buf);
        List<BlockPos> curvePoints = readPosList(buf);
        return new WrenchSelectionSync(dimension, first, second, blocks, curvePoints);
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

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
