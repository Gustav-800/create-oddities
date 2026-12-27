package dev.createoddities.client;

import net.createmod.catnip.animation.LerpedFloat;

/** Client-side view of Create's per-bogey interpolated render angles. */
public interface BogeyAngles {
    LerpedFloat createoddities$getYaw();

    LerpedFloat createoddities$getPitch();

    LerpedFloat createoddities$getWheelAngle();
}
