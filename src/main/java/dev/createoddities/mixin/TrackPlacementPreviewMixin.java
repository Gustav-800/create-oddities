package dev.createoddities.mixin;

import com.simibubi.create.content.trains.track.TrackPlacement;
import net.createmod.catnip.animation.LerpedFloat;
import net.createmod.catnip.theme.Color;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Create renders the assisted track placement preview as two rails. Straight
 * preview segments correspond to aligned track blocks and stay green. The
 * Bezier segment is unaligned and is recoloured pink so its boundary is easy
 * to see while planning a curve.
 *
 * <p>The two coloured curve calls are the curve rail previews; the hint
 * clusters are the first two coloured calls in clientTick.</p>
 */
@Mixin(value = TrackPlacement.class, remap = false)
public abstract class TrackPlacementPreviewMixin {
    @Shadow
    protected static LerpedFloat animation;

    @ModifyArg(
            method = "clientTick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/createmod/catnip/outliner/Outline$OutlineParams;colored(I)Lnet/createmod/catnip/outliner/Outline$OutlineParams;",
                    ordinal = 2
            ),
            index = 0,
            remap = false
    )
    private static int createoddities$pinkFirstCurveRail(int color) {
        return createoddities$curveColor();
    }

    @ModifyArg(
            method = "clientTick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/createmod/catnip/outliner/Outline$OutlineParams;colored(I)Lnet/createmod/catnip/outliner/Outline$OutlineParams;",
                    ordinal = 3
            ),
            index = 0,
            remap = false
    )
    private static int createoddities$pinkSecondCurveRail(int color) {
        return createoddities$curveColor();
    }

    private static int createoddities$curveColor() {
        return Color.mixColors(0xEA5C2B, 0xFF69B4, animation.getValue());
    }
}
