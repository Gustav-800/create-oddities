package dev.createoddities.mixin.config;

import net.createmod.catnip.config.ui.ConfigScreen;
import net.createmod.catnip.config.ui.entries.ValueEntry;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(value = ValueEntry.class, remap = false)
public abstract class ConfigValueLabelMixin {
    @Shadow
    protected List<Component> labelTooltip;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void createoddities$translateTooltipTitle(CallbackInfo ci) {
        if (!"create_oddities".equals(ConfigScreen.modID)
                || labelTooltip == null || labelTooltip.isEmpty()) {
            return;
        }
        String key = ConfigLabelMixin.translationKeyFor(labelTooltip.get(0).getString());
        if (key != null) {
            labelTooltip.set(0, Component.translatable(key));
        }
    }
}
