package dev.createoddities.mixin;

import com.simibubi.create.content.trains.track.BezierConnection;
import com.simibubi.create.content.trains.track.TrackPlacement;
import com.simibubi.create.content.trains.track.TrackPlacement.PlacementInfo;
import dev.createoddities.content.track.LongTrainTrackBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.reflect.Field;

/**
 * Create's straight placement extent is calculated as
 * {@code round((distance + 1) / axis.length())}. That works for axes of length
 * 1 and sqrt(2), but a 2:1 long track has axis length sqrt(5), where the extra
 * 1 block rounds down and drops the final target track.
 *
 * <p>Add the missing track when the placement material is our long track.
 * Only the simulation call is adjusted; the final call reuses the corrected
 * extent and therefore must not add it twice.</p>
 */
@Mixin(value = TrackPlacement.class, remap = false)
public abstract class LongTrainTrackPlacementMixin {
    private static Field createoddities$curveField;
    private static Field createoddities$end1ExtentField;

    @Inject(method = "placeTracks", at = @At("HEAD"), remap = false)
    private static void createoddities$adjustLongStraightExtent(
            Level level, PlacementInfo info, BlockState state1, BlockState state2,
            BlockPos targetPos1, BlockPos targetPos2, boolean simulate,
            CallbackInfoReturnable<PlacementInfo> cir) {
        if (!simulate || !(info.trackMaterial.getBlock() instanceof LongTrainTrackBlock)) {
            return;
        }
        try {
            if (createoddities$curveField == null) {
                createoddities$curveField = PlacementInfo.class.getDeclaredField("curve");
                createoddities$curveField.setAccessible(true);
            }
            if (createoddities$curveField.get(info) != null) {
                return;
            }
            if (createoddities$end1ExtentField == null) {
                createoddities$end1ExtentField = PlacementInfo.class.getDeclaredField("end1Extent");
                createoddities$end1ExtentField.setAccessible(true);
            }
            createoddities$end1ExtentField.setInt(info, createoddities$end1ExtentField.getInt(info) + 1);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Unable to adjust long train track placement extent", e);
        }
    }

    /**
     * Create charges curves by curve length, as if one track item covered one
     * block. A long track item covers sqrt(5) blocks, so scale that cost by the
     * long-track axis length after Create has added it. This runs after both
     * the simulation and final placeTracks calls; the final call has already
     * consumed items, so adjusting its returned count is harmless.
     */
    @Inject(method = "placeTracks", at = @At("RETURN"), remap = false)
    private static void createoddities$adjustLongCurveCost(
            Level level, PlacementInfo info, BlockState state1, BlockState state2,
            BlockPos targetPos1, BlockPos targetPos2, boolean simulate,
            CallbackInfoReturnable<PlacementInfo> cir) {
        if (!(info.trackMaterial.getBlock() instanceof LongTrainTrackBlock)) {
            return;
        }
        try {
            if (createoddities$curveField == null) {
                createoddities$curveField = PlacementInfo.class.getDeclaredField("curve");
                createoddities$curveField.setAccessible(true);
            }
            Object curveObject = createoddities$curveField.get(info);
            if (!(curveObject instanceof BezierConnection curve)) {
                return;
            }
            int oldCost = (curve.getSegmentCount() + 1) / 2;
            int newCost = (int) Math.ceil(curve.getLength() / LongTrainTrackBlock.AXIS_LENGTH);
            info.requiredTracks += newCost - oldCost;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Unable to adjust long curve track cost", e);
        }
    }
}
