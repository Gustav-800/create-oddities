package dev.createoddities.config;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Client-only configuration: rendering, HUD and client preferences.
 *
 * Single-switch modules are plain booleans under their parent group, so
 * Catnip's config screen renders them as inline toggles instead of sub-menus.
 */
public final class OdditiesConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue TYPEWRITER_ENABLED;
    public static final ModConfigSpec.BooleanValue DISTANT_HORIZONS_FAR_TRAIN_RENDERING_ENABLED;
    public static final ModConfigSpec.EnumValue<FarRenderingPreset> FAR_RENDERING_PRESET;
    public static final ModConfigSpec.BooleanValue PLACEMENT_PREVIEW_OPTIMIZATION_ENABLED;
    public static final ModConfigSpec.BooleanValue ALIGNED_TRACK_COUNT_HUD_ENABLED;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();

        builder.push("modules");
        TYPEWRITER_ENABLED = builder
                .comment(
                        "Enable the wireless typewriter keyguard module.",
                        "启用无线红石打字机按键保护模块。",
                        "Requires Create: Aeronautics / Simulated. If Simulated is absent, this module stays inactive.",
                        "需要 Create: Aeronautics / Simulated；缺失时该模块自动停用。"
                )
                .define("typewriter_keyguard", true);

        DISTANT_HORIZONS_FAR_TRAIN_RENDERING_ENABLED = builder
                .comment(
                        "Client-side render switch for the DH far-distance train rendering optimization system.",
                        "DH远距离列车渲染优化系统的客户端渲染开关。",
                        "Controls whether this client draws far tracks, far carriages/bogeys/actors, couplings and smoke. The client also announces this preference to the server, so train snapshots are only sent while it wants them.",
                        "控制本客户端是否渲染远景轨道、远距车厢/转向架/机械结构、连接索与烟雾；并会把这个偏好告知服务端，只在该客户端需要时接收列车快照。",
                        "Far tracks come from this client's own Create track graph and need no server data; far trains additionally need server snapshots. Requires Distant Horizons 3.3.3+ on the client.",
                        "远景轨道来自客户端自身的 Create 轨道图、不依赖服务端数据；远距列车还需要服务端快照。客户端需要 Distant Horizons 3.3.3 或更高版本。"
                )
                .define("distant_horizons_far_train_rendering", true);

        FAR_RENDERING_PRESET = builder
                .comment(
                        "Far-rendering quality preset for Distant Horizons tracks and trains.",
                        "DH 远景轨道与列车的渲染质量预设。",
                        "PERFORMANCE simplifies earlier for the lowest cost; BALANCED is the default; QUALITY keeps real models and full effects out to the greatest distance. Extreme distances still fall back to simpler levels.",
                        "性能优先会更早简化以降低开销；平衡为默认；质量优先会以最长距离保留真实模型和完整效果。极端距离仍会退化到简化级别。",
                        "Changes apply immediately.",
                        "修改后立即生效。"
                )
                .defineEnum("distant_horizons_far_rendering_preset", FarRenderingPreset.BALANCED);

        builder.push("train_track_editing_experience");
        PLACEMENT_PREVIEW_OPTIMIZATION_ENABLED = builder
                .comment(
                        "Recolour the unaligned Bezier part of Create's assisted track placement preview and hide the overlapping endpoint caps at curve ends.",
                        "为轨道放置辅助预览中未对齐的贝塞尔段着色，并隐藏曲线两端重叠的端点色帽。",
                        "Client-side rendering only.",
                        "仅在客户端渲染生效。"
                )
                .define("placement_preview", true);

        ALIGNED_TRACK_COUNT_HUD_ENABLED = builder
                .comment(
                        "Show the number of aligned track blocks in the current assisted placement preview above the hotbar.",
                        "在快捷栏上方显示当前辅助放置预览中的对齐轨道数量。",
                        "Client-side only.",
                        "仅在客户端生效。"
                )
                .define("aligned_track_count_hud", true);
        builder.pop();
        builder.pop();

        SPEC = builder.build();
    }

    public static boolean isPlacementPreviewOptimizationEnabled() {
        try {
            return PLACEMENT_PREVIEW_OPTIMIZATION_ENABLED.get();
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    public static boolean isAlignedTrackCountHudEnabled() {
        try {
            return ALIGNED_TRACK_COUNT_HUD_ENABLED.get();
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    public static boolean isFarTrainRenderingEnabled() {
        try {
            return DISTANT_HORIZONS_FAR_TRAIN_RENDERING_ENABLED.get();
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    public static FarRenderingPreset farRenderingPreset() {
        try {
            FarRenderingPreset preset = FAR_RENDERING_PRESET.get();
            return preset == null ? FarRenderingPreset.BALANCED : preset;
        } catch (RuntimeException ignored) {
            return FarRenderingPreset.BALANCED;
        }
    }

    private OdditiesConfig() {
    }
}
