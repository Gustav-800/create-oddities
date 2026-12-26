package dev.createoddities.client;

import com.simibubi.create.content.trains.track.TrackBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * While the unified aligned-track renderer owns TrackBlock geometry, normal
 * chunk rendering must not also emit the original block models.
 */
public final class TrackRenderSuppression {
    private static final ThreadLocal<Integer> BAKE_BYPASS = ThreadLocal.withInitial(() -> 0);
    private static volatile boolean farActive;

    private TrackRenderSuppression() {
    }

    public static boolean shouldHide(BlockState state) {
        return state.getBlock() instanceof TrackBlock && BAKE_BYPASS.get() <= 0
                && farActive;
    }

    /** Updated once per client tick on the render thread; safe for chunk workers. */
    public static void setFarActive(boolean active) {
        farActive = active;
    }

    public static boolean isFarActive() {
        return farActive;
    }

    public static void beginBake() {
        BAKE_BYPASS.set(BAKE_BYPASS.get() + 1);
    }

    public static void endBake() {
        BAKE_BYPASS.set(Math.max(0, BAKE_BYPASS.get() - 1));
    }
}
