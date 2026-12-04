package dev.createoddities.content.fence;

import com.simibubi.create.api.contraption.transformable.TransformableBlockEntity;
import com.simibubi.create.content.contraptions.StructureTransform;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Stores the fence/railing appearance for the technical encased-shaft block.
 */
public final class FenceEncasedShaftBlockEntity extends KineticBlockEntity
        implements TransformableBlockEntity {
    private static final String APPEARANCE = "Appearance";
    private BlockState appearance = Blocks.OAK_FENCE.defaultBlockState();

    public FenceEncasedShaftBlockEntity(BlockPos pos, BlockState state) {
        super(OdditiesBlocks.FENCE_ENCASED_SHAFT_BE.get(), pos, state);
    }

    public BlockState getAppearance() {
        return appearance;
    }

    public void setAppearance(BlockState appearance) {
        if (appearance == null || appearance.isAir()) {
            return;
        }
        this.appearance = appearance;
        setChanged();
        if (level != null && !level.isClientSide) {
            sendData();
        }
    }

    /**
     * Re-evaluates fence/bars connection booleans against the current
     * neighbours. Our technical block is not a fence itself, so this is done
     * against the stored appearance block.
     */
    public void refreshAppearance() {
        if (level == null || level.isClientSide) {
            return;
        }
        BlockState next = appearance;
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            BlockPos neighbourPos = worldPosition.relative(direction);
            BlockState neighbour = level.getBlockState(neighbourPos);
            next = next.updateShape(direction, neighbour, level, worldPosition, neighbourPos);
        }
        next = FenceEncasedShaftBlock.clearAxisConnections(next, getBlockState().getValue(
                FenceEncasedShaftBlock.HORIZONTAL_AXIS));
        if (!next.equals(appearance)) {
            appearance = next;
            setChanged();
            sendData();
        }
    }

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.write(tag, registries, clientPacket);
        tag.put(APPEARANCE, NbtUtils.writeBlockState(appearance));
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        if (tag.contains(APPEARANCE)) {
            appearance = NbtUtils.readBlockState(registries.lookupOrThrow(Registries.BLOCK),
                    tag.getCompound(APPEARANCE));
        }
    }

    @Override
    public void transform(BlockEntity blockEntity, StructureTransform transform) {
        appearance = transform.apply(appearance);
        setChanged();
    }
}
