package dev.createoddities.mixin;

import com.simibubi.create.content.trains.track.TrackPlacement;
import com.simibubi.create.content.trains.track.TrackPlacement.PlacementInfo;
import net.createmod.catnip.animation.LerpedFloat;
import net.createmod.catnip.theme.Color;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.reflect.Field;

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

    private static Field createoddities$curveField;

    /**
     * Suppress the small green cap Create draws for a zero-length straight
     * extension. On a curve those caps sit on top of the pink Bezier preview,
     * producing an ugly green/pink overlap at both curve ends.
     */
    @Inject(method = "line", at = @At("HEAD"), cancellable = true, remap = false)
    private static void createoddities$hideCurveEndpointCaps(
            int id, Vec3 v1, Vec3 o1, Vec3 ex, CallbackInfo ci) {
        if (ex.lengthSqr() > 1.0E-7) {
            return;
        }
        PlacementInfo info = TrackPlacement.cached;
        if (info == null || !createoddities$hasCurve(info)) {
            return;
        }
        ci.cancel();
    }

    private static boolean createoddities$hasCurve(PlacementInfo info) {
        try {
            if (createoddities$curveField == null) {
                createoddities$curveField = PlacementInfo.class.getDeclaredField("curve");
                createoddities$curveField.setAccessible(true);
            }
            return createoddities$curveField.get(info) != null;
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }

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
