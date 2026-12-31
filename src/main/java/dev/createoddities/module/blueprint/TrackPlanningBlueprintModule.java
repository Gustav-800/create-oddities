package dev.createoddities.module.blueprint;

import dev.createoddities.config.OdditiesServerConfig;
import dev.createoddities.module.OddityModule;

/** Track Planning Blueprint content module (gated by a server config switch). */
public final class TrackPlanningBlueprintModule implements OddityModule {
    public static final String ID = "track_planning_blueprint";

    @Override
    public String id() {
        return ID;
    }

    @Override
    public boolean isAvailable() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return OdditiesServerConfig.isTrackPlanningBlueprintEnabled();
    }

    @Override
    public void initialize() {
        // Item/recipe/network are registered globally; the config switch gates crafting and use.
    }

    @Override
    public boolean requiresWorldReload() {
        return true;
    }
}
