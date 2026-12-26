package dev.createoddities.config;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Client-only configuration for Create Oddities.
 */
public final class OdditiesConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue TYPEWRITER_ENABLED;
    public static final ModConfigSpec.BooleanValue DISTANT_HORIZONS_TRACK_LOD_ENABLED;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();

        builder.push("modules");
        builder.push("typewriter_keyguard");
        TYPEWRITER_ENABLED = builder
                .comment(
                        "Enable the wireless typewriter keyguard module.",
                        "启用无线红石打字机按键保护模块。",
                        "Requires Create: Aeronautics / Simulated. If Simulated is absent, this module stays inactive.",
                        "需要 Create: Aeronautics / Simulated；缺失时该模块自动停用。"
                )
                .define("enabled", true);
        builder.pop();

        builder.push("distant_horizons_track_lod");
        DISTANT_HORIZONS_TRACK_LOD_ENABLED = builder
                .comment(
                        "Render simplified long-distance LOD geometry for Create tracks when Distant Horizons is installed.",
                        "安装 Distant Horizons 时，为 Create 轨道渲染简化的远景 LOD 几何。",
                        "Client-side only; requires Distant Horizons 3.3.3+.",
                        "仅客户端生效；需要 Distant Horizons 3.3.3 或更高版本。"
                )
                .define("enabled", true);
        builder.pop();
        builder.pop();

        SPEC = builder.build();
    }

    public static boolean isDistantHorizonsTrackLodEnabled() {
        try {
            return DISTANT_HORIZONS_TRACK_LOD_ENABLED.get();
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private OdditiesConfig() {
    }
}
