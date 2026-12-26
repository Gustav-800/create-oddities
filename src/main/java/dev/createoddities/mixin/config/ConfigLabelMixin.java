package dev.createoddities.mixin.config;

import net.createmod.catnip.config.ui.ConfigScreen;
import net.createmod.catnip.config.ui.ConfigScreenList.LabeledEntry;
import net.createmod.catnip.gui.element.TextStencilElement;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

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

    private void translate(String name) {
        if (!"create_oddities".equals(ConfigScreen.modID)) {
            return;
        }
        String key = translationKeyFor(name);
        if (key != null) {
            label.withText(Component.translatable(key));
        }
    }

    public static String translationKeyFor(String name) {
        return switch (name) {
            case "Speed Display" -> "create_oddities.config.modules.speed_display";
            case "Typewriter Keyguard" -> "create_oddities.config.modules.typewriter_keyguard";
            case "Default Unit" -> "create_oddities.config.modules.speed_display.default_unit";
            case "Distant Horizons Track LOD", "Distant Horizons Track Lod" ->
                    "create_oddities.config.modules.distant_horizons_track_lod";
            case "Cable Blueprint" -> "create_oddities.config.modules.cable_blueprint";
            case "Fence Encased Shaft" -> "create_oddities.config.modules.fence_encased_shaft";
            case "Wrench Track Removal", "Wrench Continuous Track Removal" ->
                    "create_oddities.config.modules.wrench_track_removal";
            case "METERS_PER_SECOND", "Meters Per Second" ->
                    "create_oddities.config.modules.speed_display.unit.METERS_PER_SECOND";
            case "KILOMETERS_PER_HOUR", "Kilometers Per Hour" ->
                    "create_oddities.config.modules.speed_display.unit.KILOMETERS_PER_HOUR";
            case "KNOTS", "Knots" ->
                    "create_oddities.config.modules.speed_display.unit.KNOTS";
            case "Enabled" -> "create_oddities.config.enabled";
            default -> null;
        };
    }
}
