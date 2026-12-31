package dev.createoddities.blueprint;

import com.mojang.serialization.MapCodec;
import dev.createoddities.CreateOddities;
import dev.createoddities.config.OdditiesServerConfig;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.conditions.ICondition;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/** Recipe condition so the blueprint recipe disappears while its module is off. */
public final class BlueprintConditions {
    public static final DeferredRegister<MapCodec<? extends ICondition>> CODECS =
            DeferredRegister.create(NeoForgeRegistries.Keys.CONDITION_CODECS, CreateOddities.MODID);
    public static final DeferredHolder<MapCodec<? extends ICondition>, MapCodec<EnabledCondition>> ENABLED =
            CODECS.register("track_planning_blueprint_enabled", () -> MapCodec.unit(EnabledCondition.INSTANCE));

    private BlueprintConditions() {
    }

    public static void register(IEventBus modBus) {
        CODECS.register(modBus);
    }

    public static final class EnabledCondition implements ICondition {
        public static final EnabledCondition INSTANCE = new EnabledCondition();

        private EnabledCondition() {
        }

        @Override
        public boolean test(ICondition.IContext context) {
            return OdditiesServerConfig.isTrackPlanningBlueprintEnabled();
        }

        @Override
        public MapCodec<? extends ICondition> codec() {
            return ENABLED.get();
        }
    }
}
