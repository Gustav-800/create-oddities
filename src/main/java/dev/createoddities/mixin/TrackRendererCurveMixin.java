package dev.createoddities.mixin;

import com.simibubi.create.content.trains.track.BezierConnection;
import com.simibubi.create.content.trains.track.TrackRenderer;
import dev.createoddities.client.CurveRenderVisibility;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = TrackRenderer.class, remap = false)
public abstract class TrackRendererCurveMixin {
    @Redirect(
            method = "renderBezierTurn",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/simibubi/create/content/trains/track/BezierConnection;isPrimary()Z"
            ),
            remap = false
    )
    private static boolean createoddities$renderCurveFromLoadedEnd(BezierConnection connection) {
        return CurveRenderVisibility.shouldRender(connection);
    }
}
