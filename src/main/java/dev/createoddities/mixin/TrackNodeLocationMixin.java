package dev.createoddities.mixin;

import com.simibubi.create.content.trains.graph.TrackNodeLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

/**
 * Create's graph walker looks for the owning track block in the eight block
 * positions immediately surrounding a node. That works for a normal track
 * whose endpoint is half a block from its center, but a 2:1 long track has its
 * endpoint about one block away from its own block center. The walker then
 * cannot see the long track at all, so no graph edge, station, or train path
 * is created.
 *
 * <p>Add the 3x3 block neighborhood around the node as candidates. Other
 * tracks still filter the extra candidates by their actual endpoint location,
 * so this only makes otherwise-hidden long-track blocks discoverable.</p>
 */
@Mixin(value = TrackNodeLocation.class, remap = false)
public abstract class TrackNodeLocationMixin {
    @Inject(method = "allAdjacent", at = @At("RETURN"), cancellable = true, remap = false)
    private void createoddities$includeLongTrackBlock(
            CallbackInfoReturnable<Collection<BlockPos>> cir) {
        Collection<BlockPos> original = cir.getReturnValue();
        if (original == null) {
            return;
        }
        TrackNodeLocation self = (TrackNodeLocation) (Object) this;
        Vec3 base = self.getLocation()
                .subtract(0, self.yOffsetPixels / 16.0, 0);
        Set<BlockPos> expanded = new HashSet<>(original);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                expanded.add(BlockPos.containing(base.x + dx, base.y, base.z + dz));
            }
        }
        cir.setReturnValue(expanded);
    }
}
