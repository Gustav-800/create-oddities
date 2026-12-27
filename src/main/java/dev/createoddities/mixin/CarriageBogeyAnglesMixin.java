package dev.createoddities.mixin;

import com.simibubi.create.content.trains.entity.CarriageBogey;
import dev.createoddities.client.BogeyAngles;
import net.createmod.catnip.animation.LerpedFloat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = CarriageBogey.class, remap = false)
public abstract class CarriageBogeyAnglesMixin implements BogeyAngles {
    @Accessor("yaw")
    public abstract LerpedFloat createoddities$getYaw();

    @Accessor("pitch")
    public abstract LerpedFloat createoddities$getPitch();

    @Accessor("wheelAngle")
    public abstract LerpedFloat createoddities$getWheelAngle();
}
