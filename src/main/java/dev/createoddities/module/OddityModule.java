package dev.createoddities.module;

/**
 * A single optional feature of Create Oddities.
 *
 * <p>Modules must not assume their optional integrations are installed. The
 * module manager checks {@link #isAvailable()} before calling
 * {@link #initialize()}, and module code must fail open at runtime.</p>
 */
public interface OddityModule {
    /** Stable id used in logs and (later) config keys. */
    String id();

    /** Whether the optional dependencies required by this module are present. */
    boolean isAvailable();

    /** Whether the user has enabled this module in the config. */
    boolean isEnabled();

    /** Called once after config load, on the client thread. */
    void initialize();

    /**
     * Content modules always register their items/blocks/recipes, because
     * registry entries cannot be unregistered at runtime. If disabling a
     * module would affect existing content, override this to {@code true} so
     * the enabled state is snapshotted on world entry and config changes take
     * effect after leaving and re-entering. Modules whose switch only gates
     * new conversions/acquisitions can keep the default {@code false}.
     */
    default boolean requiresWorldReload() {
        return false;
    }
}
