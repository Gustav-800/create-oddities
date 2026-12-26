package dev.createoddities.client;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;

/**
 * Captures the raw vertex bytes of a per-chunk mesh and merges far chunks
 * into region VBOs. Positions stay relative to the region origin.
 */
public final class TrackFarBatchBuilder {
    public static final int REGION_CHUNK_SIZE = 4;
    public static final int REGION_BLOCK_SIZE = REGION_CHUNK_SIZE << 4;
    private static final VertexFormat FORMAT = DefaultVertexFormat.BLOCK;
    private static final int STRIDE = FORMAT.getVertexSize();
    private static final int POSITION_OFFSET = 0;

    private TrackFarBatchBuilder() {
    }

    public record RawMesh(byte[] bytes, int vertexCount) {
    }

    public static RawMesh capture(MeshData mesh) {
        ByteBuffer source = mesh.vertexBuffer().duplicate();
        byte[] bytes = new byte[source.remaining()];
        source.get(bytes);
        return new RawMesh(bytes, mesh.drawState().vertexCount());
    }

    public static ChunkPos regionOf(ChunkPos chunk) {
        return new ChunkPos(chunk.x >> 2, chunk.z >> 2);
    }

    public static BlockPos regionOrigin(ChunkPos region) {
        return new BlockPos(region.x * REGION_BLOCK_SIZE, 0, region.z * REGION_BLOCK_SIZE);
    }

    public static VertexBuffer build(List<RawMesh> meshes, List<BlockPos> origins, BlockPos regionOrigin) {
        int totalBytes = 0;
        int totalVertices = 0;
        for (RawMesh mesh : meshes) {
            totalBytes += mesh.bytes().length;
            totalVertices += mesh.vertexCount();
        }
        if (totalBytes <= 0 || totalVertices <= 0) {
            return null;
        }
        ByteBufferBuilder buffer = new ByteBufferBuilder(totalBytes);
        try {
            long pointer = buffer.reserve(totalBytes);
            ByteBuffer target = MemoryUtil.memByteBuffer(pointer, totalBytes).order(ByteOrder.LITTLE_ENDIAN);
            int base = 0;
            for (int i = 0; i < meshes.size(); i++) {
                RawMesh mesh = meshes.get(i);
                BlockPos origin = origins.get(i);
                target.position(base);
                target.put(mesh.bytes());
                int dx = origin.getX() - regionOrigin.getX();
                int dy = origin.getY() - regionOrigin.getY();
                int dz = origin.getZ() - regionOrigin.getZ();
                ByteBuffer source = ByteBuffer.wrap(mesh.bytes()).order(ByteOrder.LITTLE_ENDIAN);
                for (int v = 0; v < mesh.vertexCount(); v++) {
                    int sourceOffset = v * STRIDE + POSITION_OFFSET;
                    int targetOffset = base + sourceOffset;
                    target.putFloat(targetOffset, source.getFloat(sourceOffset) + dx);
                    target.putFloat(targetOffset + 4, source.getFloat(sourceOffset + 4) + dy);
                    target.putFloat(targetOffset + 8, source.getFloat(sourceOffset + 8) + dz);
                }
                base += mesh.bytes().length;
            }
            ByteBufferBuilder.Result result = buffer.build();
            MeshData.DrawState state = new MeshData.DrawState(
                    FORMAT,
                    totalVertices,
                    VertexFormat.Mode.QUADS.indexCount(totalVertices),
                    VertexFormat.Mode.QUADS,
                    VertexFormat.IndexType.least(totalVertices));
            VertexBuffer vertexBuffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
            try {
                vertexBuffer.bind();
                vertexBuffer.upload(new MeshData(result, state));
                VertexBuffer.unbind();
                return vertexBuffer;
            } catch (Throwable throwable) {
                VertexBuffer.unbind();
                vertexBuffer.close();
                throw throwable;
            }
        } catch (Throwable throwable) {
            return null;
        } finally {
            buffer.close();
        }
    }
}
