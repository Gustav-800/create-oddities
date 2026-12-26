package dev.createoddities.mixin.config;

import dev.createoddities.config.ConfigTranslationKeys;
import net.createmod.catnip.config.ui.ConfigScreen;
import net.createmod.catnip.config.ui.ConfigScreenList.LabeledEntry;
import net.createmod.catnip.gui.element.TextStencilElement;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.ArrayList;
import java.util.List;

/**
 * Translate only Create Oddities entries in Create's native config screen.
 * Catnip builds config labels from raw paths, so normal lang keys do not apply.
 */
@Mixin(value = LabeledEntry.class, remap = false)
public abstract class ConfigLabelMixin {
    @Shadow
    protected TextStencilElement label;

    @Inject(method = "<init>(Ljava/lang/String;)V", at = @At("RETURN"), remap = false)
    private void createoddities$translateSingle(String name, CallbackInfo ci) {
        translate(name);
    }

    @Inject(method = "<init>(Ljava/lang/String;Ljava/lang/String;)V", at = @At("RETURN"), remap = false)
    private void createoddities$translateWithUnit(String name, String unit, CallbackInfo ci) {
        translate(name);
    }

    @Inject(method = "getLabelTooltip", at = @At("RETURN"), cancellable = true, remap = false)
    private void createoddities$translateTooltipTitle(CallbackInfoReturnable<List<Component>> cir) {
        if (!"create_oddities".equals(ConfigScreen.modID)) {
            return;
        }
        List<Component> tooltip = cir.getReturnValue();
        if (tooltip == null || tooltip.isEmpty()) {
            return;
        }
        String key = ConfigTranslationKeys.keyFor(tooltip.get(0).getString());
        if (key != null) {
            ArrayList<Component> copy = new ArrayList<>(tooltip);
            copy.set(0, Component.translatable(key));
            cir.setReturnValue(copy);
        }
    }

    private void translate(String name) {
        if (!"create_oddities".equals(ConfigScreen.modID)) {
            return;
        }
        String key = ConfigTranslationKeys.keyFor(name);
        if (key != null) {
            label.withText(Component.translatable(key));
        }
    }
}
