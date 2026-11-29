package dev.createoddities.module.fence;

import dev.createoddities.config.OdditiesServerConfig;
import dev.createoddities.module.OddityModule;

/**
 * Conversion of fences and bars into the technical encased-shaft block.
 */
public final class FenceEncasedShaftModule implements OddityModule {
    public static final String ID = "fence_encased_shaft";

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
        return OdditiesServerConfig.isFenceEncasedShaftEnabled();
    }

    @Override
    public void initialize() {
        // Registration and the right-click handler are wired in CreateOddities.
    }
}
