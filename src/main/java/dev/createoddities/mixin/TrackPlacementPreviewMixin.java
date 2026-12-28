package dev.createoddities.mixin;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.trains.track.BezierConnection;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackPlacement;
import com.simibubi.create.content.trains.track.TrackPlacement.PlacementInfo;
import net.createmod.catnip.animation.LerpedFloat;
import net.createmod.catnip.theme.Color;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;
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
    private static int createoddities$curveRailCall;

    @Inject(method = "clientTick", at = @At("HEAD"), remap = false)
    private static void createoddities$resetCurveRailCall(CallbackInfo ci) {
        createoddities$curveRailCall = 0;
    }

    /**
     * The server keeps the selected start chunk loaded through a region ticket,
     * but that does not make the client receive chunks outside its view
     * distance. Use a harmless track state on the client when the start chunk
     * is no longer loaded; the axis/end point already come from ConnectingFrom.
     */
    @Redirect(
            method = "tryConnect",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;",
                    ordinal = 0
            ),
            remap = false
    )
    private static BlockState createoddities$placeholderStartState(Level level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (level.isClientSide
                && dev.createoddities.config.OdditiesCommonConfig.isKeepStartChunkLoadedEnabled()
                && level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null) {
            return AllBlocks.TRACK.getDefaultState()
                    .setValue(TrackBlock.HAS_BE, true);
        }
        return state;
    }

    /**
     * Suppress the small green cap Create draws for a zero-length straight
     * extension. On a curve those caps sit on top of the pink Bezier preview,
     * producing an ugly green/pink overlap at both curve ends.
     */
    @Inject(method = "line", at = @At("HEAD"), cancellable = true, remap = false)
    private static void createoddities$hideCurveEndpointCaps(
            int id, Vec3 v1, Vec3 o1, Vec3 ex, CallbackInfo ci) {
        if (!dev.createoddities.config.OdditiesCommonConfig.isPlacementPreviewOptimizationEnabled()) {
            return;
        }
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
        return createoddities$getCurve(info) != null;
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
        return dev.createoddities.config.OdditiesCommonConfig.isPlacementPreviewOptimizationEnabled()
                ? createoddities$curveColor(color) : color;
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
        return dev.createoddities.config.OdditiesCommonConfig.isPlacementPreviewOptimizationEnabled()
                ? createoddities$curveColor(color) : color;
    }

    private static int createoddities$curveColor(int originalColor) {
        PlacementInfo info = TrackPlacement.cached;
        BezierConnection curve = info == null ? null : createoddities$getCurve(info);
        if (curve == null) {
            return originalColor;
        }

        int call = createoddities$curveRailCall++;
        int segCount = Math.max(1, curve.getSegmentCount());
        int segment = Math.min(segCount, call / 2 + 1);
        float t = (segment - 0.5f) / segCount;
        float length = (float) Math.max(1.0, curve.getLength());
        // Blend over roughly two blocks at each aligned/unaligned boundary.
        float transition = Math.min(0.25f, 2.0f / length);
        float edgeBlend = Math.max(
                1.0f - createoddities$smoothstep(0.0f, transition, t),
                1.0f - createoddities$smoothstep(0.0f, transition, 1.0f - t)
        );

        int interiorColor = Color.mixColors(0xEA5C2B, 0xFF69B4, animation.getValue());
        int endpointColor = Color.mixColors(0xEA5C2B, 0x95CD41, animation.getValue());
        return Color.mixColors(interiorColor, endpointColor, edgeBlend);
    }

    private static float createoddities$smoothstep(float edge0, float edge1, float x) {
        float value = Mth.clamp((x - edge0) / (edge1 - edge0), 0.0f, 1.0f);
        return value * value * (3.0f - 2.0f * value);
    }

    private static BezierConnection createoddities$getCurve(PlacementInfo info) {
        try {
            if (createoddities$curveField == null) {
                createoddities$curveField = PlacementInfo.class.getDeclaredField("curve");
                createoddities$curveField.setAccessible(true);
            }
            Object curve = createoddities$curveField.get(info);
            return curve instanceof BezierConnection connection ? connection : null;
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }
}
