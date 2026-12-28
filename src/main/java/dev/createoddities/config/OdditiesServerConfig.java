package dev.createoddities.config;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Server-side configuration (synced to clients on join).
 */
public final class OdditiesServerConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue SPEED_DISPLAY_ENABLED;
    public static final ModConfigSpec.EnumValue<SpeedUnit> SPEED_UNIT;
    public static final ModConfigSpec.BooleanValue FENCE_ENCASED_SHAFT_ENABLED;
    public static final ModConfigSpec.BooleanValue DISTANT_HORIZONS_FAR_TRAIN_RENDERING_ENABLED;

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

        builder.push("distant_horizons_far_train_rendering");
        DISTANT_HORIZONS_FAR_TRAIN_RENDERING_ENABLED = builder
                .comment(
                        "Master switch for the DH far-distance train rendering optimization system.",
                        "DH远距离列车渲染优化系统的总开关。",
                        "One switch controls the whole system: Distant Horizons far tracks, far carriages/bogeys/actors, couplings and smoke, plus the server-side train snapshots that feed the client renderers. When disabled, every part stops and restores native rendering.",
                        "一个开关控制整套系统：Distant Horizons 远景轨道、远距车厢/转向架/机械结构、连接索与烟雾，以及为客户端渲染提供数据的服务端列车快照。禁用后所有部分停止运行并恢复原版渲染。",
                        "Server-side and synced to clients; requires Distant Horizons 3.3.3+ on the client.",
                        "服务端配置并同步到客户端；客户端需要 Distant Horizons 3.3.3 或更高版本。"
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

    public static boolean isSpeedDisplayEnabled() {
        try {
            return SPEED_DISPLAY_ENABLED.get();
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

    private OdditiesServerConfig() {
    }
}
