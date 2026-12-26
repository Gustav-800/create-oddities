package dev.createoddities.config;

/** Maps Catnip's humanized config labels to our translation keys. */
public final class ConfigTranslationKeys {
    private ConfigTranslationKeys() {
    }

    public static String keyFor(String name) {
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
