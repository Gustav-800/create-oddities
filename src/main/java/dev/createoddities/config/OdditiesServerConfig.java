package dev.createoddities.config;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Server-side configuration (synced to clients on join): server-authoritative
 * mechanics and limits.
 *
 * Single-switch modules are plain booleans under their parent group, so
 * Catnip's config screen renders them as inline toggles; modules with extra
 * options (speed_display, wrench_batch_removal) keep a sub-section.
 */
public final class OdditiesServerConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue SPEED_DISPLAY_ENABLED;
    public static final ModConfigSpec.EnumValue<SpeedUnit> SPEED_UNIT;
    public static final ModConfigSpec.BooleanValue FENCE_ENCASED_SHAFT_ENABLED;
    public static final ModConfigSpec.BooleanValue CABLE_BLUEPRINT_ENABLED;
    public static final ModConfigSpec.BooleanValue KEEP_START_CHUNK_LOADED_ENABLED;
    public static final ModConfigSpec.IntValue MAX_BOGEYS_PER_CARRIAGE;
    public static final ModConfigSpec.BooleanValue WRENCH_BATCH_REMOVAL_ENABLED;
    public static final ModConfigSpec.BooleanValue TRACK_PLANNING_BLUEPRINT_ENABLED;
    public static final ModConfigSpec.IntValue WRENCH_BATCH_REMOVAL_MAX_BLOCKS;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();

        builder.push("modules");
        FENCE_ENCASED_SHAFT_ENABLED = builder
                .comment(
                        "Allow right-clicking vanilla fences/bars or Create metal bars with a shaft to create an encased shaft.",
                        "允许手持传动杆右键原版栅栏/栏杆或机械动力的金属栏杆，生成包壳传动杆。",
                        "The technical block does not appear in the creative inventory.",
                        "该技术方块不会出现在创造模式物品栏中。"
                )
                .define("fence_encased_shaft", true);
        CABLE_BLUEPRINT_ENABLED = builder
                .comment(
                        "Keep Create: Crafts & Additions wire nodes when printing Create blueprints.",
                        "在使用 Create 蓝图打印时保留机械动力：创想附加的电线节点。",
                        "Requires Create: Crafts & Additions. If it is absent, this module stays inactive.",
                        "需要机械动力：创想附加；缺失时该模块自动停用。"
                )
                .define("cable_blueprint", true);
        builder.push("speed_display");
        SPEED_DISPLAY_ENABLED = builder
                .comment(
                        "Enable the velocity sensor unit selector on the server.",
                        "在服务端启用速度传感器单位选择器。",
                        "Requires Create: Aeronautics / Simulated. If Simulated is absent, this module stays inactive.",
                        "需要 Create: Aeronautics / Simulated；缺失时该模块自动停用。"
                )
                .define("enabled", true);
        SPEED_UNIT = builder
                .comment(
                        "Default unit for newly placed velocity sensors. Each sensor can override it with the side selector.",
                        "新放置速度传感器的默认单位；每个传感器可用侧面滑块单独覆盖。",
                        "METERS_PER_SECOND = m/s, KILOMETERS_PER_HOUR = km/h, KNOTS = knots.",
                        "METERS_PER_SECOND = 米/秒，KILOMETERS_PER_HOUR = 千米/时，KNOTS = 节。"
                )
                .defineEnum("default_unit", SpeedUnit.METERS_PER_SECOND);
        builder.pop();



        TRACK_PLANNING_BLUEPRINT_ENABLED = builder
                .comment(
                        "Enable the Track Planning Blueprint module: allow crafting the blueprint from Create's Schematic and Quill + Train Track (shapeless) and using it on the planning map.",
                        "启用轨道规划蓝图模块：允许用 Create 的蓝图与笔 + 列车轨道无序合成轨道规划蓝图，并使用它的规划地图。",
                        "When disabled, the blueprint cannot be crafted and existing items cannot be used (their data is kept). Recipe changes apply after re-entering the world / reloading datapacks.",
                        "关闭时无法合成该蓝图，已有物品也无法使用（数据保留）。配方变化需重新进入世界或重载数据包后生效。"
                )
                .define("track_planning_blueprint", true);

        // Standalone mechanical option, unrelated to the track-editing modules.
        MAX_BOGEYS_PER_CARRIAGE = builder
                .comment(
                        "Maximum number of bogey blocks a single Create train carriage may contain during assembly. Range 1-6, default 2 (Create's original hard-coded limit).",
                        "机械动力列车单节车厢在组装时允许包含的转向架方块数量上限。范围 1~6，默认 2（机械动力原版硬编码限制）。",
                        "Server-authoritative. Create's own train physics still only drives the leading and trailing bogey of each carriage.",
                        "服务端权威判定。机械动力自身的列车物理仍只驱动每节车厢的首尾两个转向架。"
                )
                .defineInRange("max_bogeys_per_carriage", 2, 1, 6);

        builder.push("train_track_editing_experience");
        KEEP_START_CHUNK_LOADED_ENABLED = builder
                .comment(
                        "Keep a 3x3 chunk area around the selected track start block loaded while connecting a track.",
                        "在连接轨道期间保持所选起点方块周围的 3x3 区块加载。",
                        "Server-side chunk tickets; the client preview also uses a fallback when those chunks are outside its view distance.",
                        "服务端区块票据；客户端预览也会在这些区块超出视距时使用回退处理。"
                )
                .define("keep_start_chunk_loaded", true);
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
                        "Maximum number of equivalent tracks a single wrench batch removal may remove: each track block counts 1, each Bezier curve counts its length in blocks (minimum 1). Range 0-128; 0 forbids any wrench batch removal.",
                        "单次扳手批量拆除允许拆除的最大等效轨道数量：每个轨道方块计 1，每条贝塞尔弯道按长度折算为轨道方块数（至少 1）。范围 0-128；设为 0 时禁止扳手批量拆除。",
                        "Must be an integer.",
                        "必须为整数。"
                )
                .defineInRange("max_removed_blocks", 64, 0, 128);
        builder.pop();
        builder.pop();
        builder.pop();

        SPEC = builder.build();
    }

    public static SpeedUnit defaultUnit() {
        try {
            return SPEED_UNIT.get();
        } catch (RuntimeException ignored) {
            return SpeedUnit.METERS_PER_SECOND;
        }
    }

    public static boolean isFenceEncasedShaftEnabled() {
        try {
            return FENCE_ENCASED_SHAFT_ENABLED.get();
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    public static boolean isSpeedDisplayEnabled() {
        try {
            return SPEED_DISPLAY_ENABLED.get();
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    public static boolean isCableBlueprintEnabled() {
        try {
            return CABLE_BLUEPRINT_ENABLED.get();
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

    public static boolean isTrackPlanningBlueprintEnabled() {
        try {
            return TRACK_PLANNING_BLUEPRINT_ENABLED.get();
        } catch (RuntimeException ignored) {
            // The server config is not loaded yet on the client title screen.
            // The module's documented default is enabled.
            return true;
        }
    }

    public static boolean isWrenchBatchRemovalEnabled() {
        try {
            return WRENCH_BATCH_REMOVAL_ENABLED.get();
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    public static int maxBogeysPerCarriage() {
        try {
            return MAX_BOGEYS_PER_CARRIAGE.get();
        } catch (RuntimeException ignored) {
            return 2;
        }
    }

    public static int wrenchBatchRemovalMaxBlocks() {
        try {
            return WRENCH_BATCH_REMOVAL_MAX_BLOCKS.get();
        } catch (RuntimeException ignored) {
            return 64;
        }
    }

    private OdditiesServerConfig() {
    }
}
