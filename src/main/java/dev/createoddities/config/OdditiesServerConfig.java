package dev.createoddities.config;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Server-side configuration for the velocity sensor unit behaviour.
 */
public final class OdditiesServerConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue SPEED_DISPLAY_ENABLED;
    public static final ModConfigSpec.EnumValue<SpeedUnit> SPEED_UNIT;
    public static final ModConfigSpec.BooleanValue FENCE_ENCASED_SHAFT_ENABLED;
    public static final ModConfigSpec.BooleanValue WRENCH_TRACK_REMOVAL_ENABLED;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();

        builder.push("modules");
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

        builder.push("fence_encased_shaft");
        FENCE_ENCASED_SHAFT_ENABLED = builder
                .comment(
                        "Allow right-clicking vanilla fences/bars or Create metal bars with a shaft to create an encased shaft.",
                        "允许手持传动杆右键原版栅栏/栏杆或机械动力的金属栏杆，生成包壳传动杆。",
                        "The technical block does not appear in the creative inventory.",
                        "该技术方块不会出现在创造模式物品栏中。"
                )
                .define("enabled", true);
        builder.pop();

        builder.push("wrench_track_removal");
        WRENCH_TRACK_REMOVAL_ENABLED = builder
                .comment(
                        "Allow selecting two aligned track blocks with Create's wrench, then sneak-right-clicking air to remove both blocks and every aligned/Bezier track between them, returning items to the inventory.",
                        "允许手持机械动力扳手右键两段对齐轨道，再蹲下对着空气右键，拆除两段轨道以及中间的所有对齐/贝塞尔轨道，并将物品返还背包。",
                        "Server-side and independent from Distant Horizons.",
                        "服务端功能，与 Distant Horizons 无关。"
                )
                .define("enabled", true);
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

    public static boolean isWrenchTrackRemovalEnabled() {
        try {
            return WRENCH_TRACK_REMOVAL_ENABLED.get();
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



    private OdditiesServerConfig() {
    }
}
