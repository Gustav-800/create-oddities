package dev.createoddities.module.cable;

import static org.junit.jupiter.api.Assertions.assertEquals;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.Test;

class WireNodeTransformTest {
    @Test
    void identityKeepsNodesUntouched() {
        CompoundTag parent = nodes(new BlockPos(2, 0, -3));
        WireNodeTransform.rotateInPlace(parent, Mirror.NONE, Rotation.NONE);

        BlockPos node = node(parent, 0);
        assertEquals(new BlockPos(2, 0, -3), node);
    }

    @Test
    void rotationChangesNodeOffsets() {
        CompoundTag parent = nodes(new BlockPos(2, 0, 0));
        WireNodeTransform.rotateInPlace(parent, Mirror.NONE, Rotation.CLOCKWISE_90);

        assertEquals(new BlockPos(0, 0, 2), node(parent, 0));
    }

    @Test
    void mirrorChangesNodeOffsets() {
        CompoundTag parent = nodes(new BlockPos(2, 0, 3));
        WireNodeTransform.rotateInPlace(parent, Mirror.LEFT_RIGHT, Rotation.NONE);

        assertEquals(new BlockPos(2, 0, -3), node(parent, 0));
    }

    @Test
    void frontBackAndClockwiseComposeInOrder() {
        CompoundTag parent = nodes(new BlockPos(2, 0, 0));
        WireNodeTransform.rotateInPlace(parent, Mirror.FRONT_BACK, Rotation.CLOCKWISE_90);

        assertEquals(new BlockPos(0, 0, -2), node(parent, 0));
    }

    @Test
    void transformOfZeroIsZero() {
        assertEquals(BlockPos.ZERO, WireNodeTransform.transform(BlockPos.ZERO, Mirror.FRONT_BACK, Rotation.CLOCKWISE_90));
    }

    private static CompoundTag nodes(BlockPos offset) {
        CompoundTag parent = new CompoundTag();
        ListTag nodes = new ListTag();
        CompoundTag node = new CompoundTag();
        node.putInt("x", offset.getX());
        node.putInt("y", offset.getY());
        node.putInt("z", offset.getZ());
        nodes.add(node);
        parent.put("nodes", nodes);
        return parent;
    }

    private static BlockPos node(CompoundTag parent, int index) {
        CompoundTag node = parent.getList("nodes", 10).getCompound(index);
        return new BlockPos(node.getInt("x"), node.getInt("y"), node.getInt("z"));
    }
}
