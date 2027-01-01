package dev.createoddities.content.blueprint;

import dev.createoddities.blueprint.BlueprintServer;
import dev.createoddities.blueprint.TrackPlanningBlueprintData;
import dev.createoddities.config.OdditiesServerConfig;
import dev.createoddities.client.blueprint.TrackPlanningBlueprintClient;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** Track Planning Blueprint item: opens the planning map and holds the plan data. */
public final class TrackPlanningBlueprintItem extends Item {
    public TrackPlanningBlueprintItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide) {
            TrackPlanningBlueprintClient.openFromUse(stack.copy());
            return InteractionResultHolder.success(stack);
        }
        if (!OdditiesServerConfig.isTrackPlanningBlueprintEnabled()) {
            player.displayClientMessage(Component.translatable(
                    "message.create_oddities.track_planning_blueprint.disabled"), true);
            return InteractionResultHolder.fail(stack);
        }
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return InteractionResultHolder.pass(stack);
        }
        ResourceLocation dimension = serverPlayer.level().dimension().location();
        TrackPlanningBlueprintData data = TrackPlanningBlueprintData.read(stack);
        if (data == null) {
            data = TrackPlanningBlueprintData.createNew(dimension);
        }
        if (data.dimension == null) {
            data.dimension = dimension;
        }
        if (!data.dimension.equals(dimension)) {
            serverPlayer.displayClientMessage(Component.translatable(
                    "message.create_oddities.track_planning_blueprint.wrong_dimension"), true);
            return InteractionResultHolder.fail(stack);
        }
        data.ensureId();
        data.revision = Math.max(1, data.revision);
        data.write(stack);
        int slot = hand == InteractionHand.OFF_HAND ? 40 : serverPlayer.getInventory().selected;
        BlueprintServer.onBlueprintUsed(serverPlayer, stack, data, slot);
        return InteractionResultHolder.success(stack);
    }
}
