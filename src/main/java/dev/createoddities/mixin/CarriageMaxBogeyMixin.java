package dev.createoddities.mixin;

import com.simibubi.create.content.trains.entity.CarriageContraption;
import dev.createoddities.config.OdditiesServerConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * Replaces Create's hard-coded per-carriage bogey limit (bogeys &gt; 2 in
 * CarriageContraption.assemble) with the configurable value from
 * {@link OdditiesServerConfig#maxBogeysPerCarriage()} (1-6, default 2).
 */
@Mixin(value = CarriageContraption.class, remap = false)
public abstract class CarriageMaxBogeyMixin {
    @ModifyConstant(method = "assemble", constant = @Constant(intValue = 2), remap = false)
    private int createoddities$maxBogeysPerCarriage(int original) {
        return OdditiesServerConfig.maxBogeysPerCarriage();
    }
}
