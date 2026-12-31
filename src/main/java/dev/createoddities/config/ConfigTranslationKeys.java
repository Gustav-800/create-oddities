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
            case "Cable Blueprint" -> "create_oddities.config.modules.cable_blueprint";
            case "Fence Encased Shaft" -> "create_oddities.config.modules.fence_encased_shaft";
            case "Distant Horizons Far Train Rendering",
                    "Distant Horizons Far Train Rendering Optimization",
                    "DH Far Train Rendering Optimization",
                    "DH Far-Distance Train Rendering Optimization" ->
                    "create_oddities.config.modules.distant_horizons_far_train_rendering";
            case "Distant Horizons Far Rendering Preset", "DH Far Rendering Preset",
                    "Far Rendering Preset", "Distant Horizons Far-Rendering Preset" ->
                    "create_oddities.config.modules.distant_horizons_far_rendering_preset";
            case "Performance", "PERFORMANCE" ->
                    "create_oddities.config.modules.distant_horizons_far_rendering_preset.performance";
            case "Balanced", "BALANCED" ->
                    "create_oddities.config.modules.distant_horizons_far_rendering_preset.balanced";
            case "Quality", "QUALITY" ->
                    "create_oddities.config.modules.distant_horizons_far_rendering_preset.quality";
            case "Train Track Editing Experience", "Train Track Editing Experience Optimization" ->
                    "create_oddities.config.modules.train_track_editing_experience";
            case "Placement Preview", "Track Placement Preview Optimization" ->
                    "create_oddities.config.modules.train_track_editing_experience.placement_preview";
            case "Aligned Track Count HUD", "Aligned Track Count Hud" ->
                    "create_oddities.config.modules.train_track_editing_experience.aligned_track_count_hud";
            case "Keep Start Chunk Loaded" ->
                    "create_oddities.config.modules.train_track_editing_experience.keep_start_chunk_loaded";
            case "Wrench Batch Removal", "Wrench Batch Track Removal" ->
                    "create_oddities.config.modules.train_track_editing_experience.wrench_batch_removal";
            case "Max Removed Blocks", "Max Removed Blocks per Removal", "Max Removed Blocks Per Removal" ->
                    "create_oddities.config.modules.train_track_editing_experience.wrench_batch_removal.max_removed_blocks";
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
