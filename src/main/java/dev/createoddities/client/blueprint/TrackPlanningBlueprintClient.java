package dev.createoddities.client.blueprint;

import dev.createoddities.blueprint.BlueprintClientState;
import dev.createoddities.blueprint.TrackPlanningBlueprintData;
import dev.createoddities.config.OdditiesServerConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.UUID;

/** Client-only entry used when the blueprint item is used. */
public final class TrackPlanningBlueprintClient {
    private TrackPlanningBlueprintClient() {
    }

    public static void openFromUse(ItemStack stack) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            return;
        }
        if (!OdditiesServerConfig.isTrackPlanningBlueprintEnabled()) {
            mc.player.displayClientMessage(Component.translatable(
                    "message.create_oddities.track_planning_blueprint.disabled"), true);
            return;
        }
        TrackPlanningBlueprintData data = TrackPlanningBlueprintData.read(stack);
        if (data != null && data.dimension != null
                && !data.dimension.equals(mc.level.dimension().location())) {
            mc.player.displayClientMessage(Component.translatable(
                    "message.create_oddities.track_planning_blueprint.wrong_dimension"), true);
            return;
        }
        UUID id = data == null ? null : data.id;
        BlueprintClientState.resetForOpen(id);
        mc.setScreen(new TrackPlanningMapScreen(id));
    }
}
