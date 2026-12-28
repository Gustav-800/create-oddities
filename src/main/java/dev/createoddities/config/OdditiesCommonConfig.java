package dev.createoddities.config;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Configuration shared by both client and server.
 */
public final class OdditiesCommonConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue CABLE_BLUEPRINT_ENABLED;
    public static final ModConfigSpec.BooleanValue PLACEMENT_PREVIEW_OPTIMIZATION_ENABLED;
    public static final ModConfigSpec.BooleanValue ALIGNED_TRACK_COUNT_HUD_ENABLED;
    public static final ModConfigSpec.BooleanValue KEEP_START_CHUNK_LOADED_ENABLED;
    public static final ModConfigSpec.BooleanValue WRENCH_BATCH_REMOVAL_ENABLED;
    public static final ModConfigSpec.IntValue WRENCH_BATCH_REMOVAL_MAX_BLOCKS;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();

        builder.push("modules");
        builder.push("cable_blueprint");
        CABLE_BLUEPRINT_ENABLED = builder
                .comment(
                        "Keep Create: Crafts & Additions wire nodes when printing Create blueprints.",
                        "在使用 Create 蓝图打印时保留机械动力：创想附加的电线节点。",
                        "Requires Create: Crafts & Additions. If it is absent, this module stays inactive.",
                        "需要机械动力：创想附加；缺失时该模块自动停用。"
                )
                .define("enabled", true);
        builder.pop();

        builder.push("train_track_editing_experience");
        builder.push("placement_preview");
        PLACEMENT_PREVIEW_OPTIMIZATION_ENABLED = builder
                .comment(
                        "Recolour the unaligned Bezier part of Create's assisted track placement preview and hide the overlapping endpoint caps at curve ends.",
                        "为轨道放置辅助预览中未对齐的贝塞尔段着色，并隐藏曲线两端重叠的端点色帽。",
                        "Client-side rendering only.",
                        "仅在客户端渲染生效。"
                )
                .define("enabled", true);
        builder.pop();

        builder.push("aligned_track_count_hud");
        ALIGNED_TRACK_COUNT_HUD_ENABLED = builder
                .comment(
                        "Show the number of aligned track blocks in the current assisted placement preview above the hotbar.",
                        "在快捷栏上方显示当前辅助放置预览中的对齐轨道数量。",
                        "Client-side only.",
                        "仅在客户端生效。"
                )
                .define("enabled", true);
        builder.pop();

        builder.push("keep_start_chunk_loaded");
        KEEP_START_CHUNK_LOADED_ENABLED = builder
                .comment(
                        "Keep a 3x3 chunk area around the selected track start block loaded while connecting a track, and keep the placement preview working when those chunks are outside the client view distance.",
                        "在连接轨道期间保持所选起点方块周围的 3x3 区块加载，并在这些区块超出客户端视距时仍让放置预览正常工作。",
                        "Server-side chunk tickets plus a small client-side preview fallback.",
                        "服务端区块票据，附带客户端预览回退处理。"
                )
                .define("enabled", true);
        builder.pop();

        builder.push("wrench_batch_removal");
        WRENCH_BATCH_REMOVAL_ENABLED = builder
                .comment(
                        "Allow selecting two aligned track blocks with Create's wrench, then sneak-right-clicking air to remove both blocks and every aligned/Bezier track between them, returning items to the inventory.",
                        "允许手持机械动力扳手右键两段对齐轨道，再蹲下对着空气右键，拆除两段轨道以及中间的所有对齐/贝塞尔轨道，并将物品返还背包。",
                        "Server-authoritative; uses a server-sent client preview.",
                        "服务端权威判定，并下发客户端预览。"
                )
                .define("enabled", true);
        WRENCH_BATCH_REMOVAL_MAX_BLOCKS = builder
                .comment(
                        "Maximum number of track blocks a single wrench batch removal may remove. Range 0-128; 0 forbids any wrench batch removal.",
                        "单次扳手批量拆除允许拆除的最大轨道方块数量。范围 0-128；设为 0 时禁止扳手批量拆除。",
                        "Must be an integer.",
                        "必须为整数。"
                )
                .defineInRange("max_removed_blocks", 64, 0, 128);
        builder.pop();
        builder.pop();
        builder.pop();

        SPEC = builder.build();
    }

    public static boolean isCableBlueprintEnabled() {
        try {
            return CABLE_BLUEPRINT_ENABLED.get();
        } catch (RuntimeException ignored) {
            return false;
        }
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

    public static boolean isKeepStartChunkLoadedEnabled() {
        try {
            return KEEP_START_CHUNK_LOADED_ENABLED.get();
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    public static boolean isWrenchBatchRemovalEnabled() {
        try {
            return WRENCH_BATCH_REMOVAL_ENABLED.get();
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    public static int wrenchBatchRemovalMaxBlocks() {
        try {
            return WRENCH_BATCH_REMOVAL_MAX_BLOCKS.get();
        } catch (RuntimeException ignored) {
            return 64;
        }
    }

    private OdditiesCommonConfig() {
    }
}
