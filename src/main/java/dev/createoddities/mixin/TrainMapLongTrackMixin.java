package dev.createoddities.mixin;

import com.simibubi.create.compat.trainmap.TrainMapManager;
import com.simibubi.create.compat.trainmap.TrainMapRenderer;
import dev.createoddities.client.TrainMapLongTrackRenderer;
import net.createmod.catnip.data.Couple;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(value = TrainMapManager.class, remap = false)
public abstract class TrainMapLongTrackMixin {
    @Inject(method = "renderPhase", at = @At("HEAD"), cancellable = true, remap = false)
    private static void createoddities$renderLongTrackStraightEdges(
            TrainMapRenderer map, List<Couple<Integer>> collisions,
            int mainColor, int darkerColor, int phase, CallbackInfo ci) {
        TrainMapLongTrackRenderer.renderPhase(map, collisions, mainColor, darkerColor, phase);
        ci.cancel();
    }
}
