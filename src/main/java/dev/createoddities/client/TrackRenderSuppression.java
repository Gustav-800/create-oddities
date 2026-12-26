package dev.createoddities.client;

import com.simibubi.create.content.trains.track.TrackBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * While the unified aligned-track renderer owns TrackBlock geometry, normal
 * chunk rendering must not also emit the original block models.
 */
public final class TrackRenderSuppression {
    private static final ThreadLocal<Integer> BAKE_BYPASS = ThreadLocal.withInitial(() -> 0);
    private static volatile boolean farActive;
    private static final Logger DIAG_LOGGER = LoggerFactory.getLogger("Create Oddities");
    private static final AtomicInteger DIAG_LOGGED = new AtomicInteger();

    private TrackRenderSuppression() {
    }

    public static boolean shouldHide(BlockState state) {
        boolean hide = state.getBlock() instanceof TrackBlock && BAKE_BYPASS.get() <= 0
                && farActive;
        if (state.getBlock() instanceof TrackBlock && BAKE_BYPASS.get() <= 0 && farActive
                && DIAG_LOGGED.incrementAndGet() <= 12) {
            DIAG_LOGGER.info("Track suppression diag: block={} farActive={} hide={} thread={}",
                    state.getBlock(), farActive, hide, Thread.currentThread().getName());
        }
        return hide;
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
