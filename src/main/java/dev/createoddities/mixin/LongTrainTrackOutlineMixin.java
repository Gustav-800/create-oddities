package dev.createoddities.mixin;

import com.simibubi.create.content.trains.track.TrackBlockOutline;
import dev.createoddities.content.track.LongTrainTrackBlock;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.event.RenderHighlightEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Create renders its own selection outline for every {@link
 * com.simibubi.create.content.trains.track.TrackBlock}, based only on the
 * {@code SHAPE} blockstate. Long train tracks use {@code PD} as a placeholder,
 * so without this guard Create would draw the ordinary 45-degree diagonal
 * outline instead of the long track's own 26.565-degree outline.
 */
@Mixin(value = TrackBlockOutline.class, remap = false)
public abstract class LongTrainTrackOutlineMixin {
    @Inject(method = "drawCustomBlockSelection", at = @At("HEAD"), cancellable = true, remap = false)
    private static void createoddities$skipCustomOutlineForLongTrack(
            RenderHighlightEvent.Block event, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        BlockState state = mc.level.getBlockState(event.getTarget().getBlockPos());
        if (state.getBlock() instanceof LongTrainTrackBlock) {
            ci.cancel();
        }
    }
}
