package dev.createoddities.network;

import dev.createoddities.CreateOddities;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@EventBusSubscriber(modid = CreateOddities.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class OdditiesNetwork {
    private OdditiesNetwork() {
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(
                WrenchSelectionSync.TYPE,
                WrenchSelectionSync.STREAM_CODEC,
                (payload, context) -> {
                    context.enqueueWork(() -> WrenchSelectionState.accept(payload));
                });
        event.registrar("1").playToClient(
                FarTrainSync.TYPE,
                FarTrainSync.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> FarTrainState.accept(payload)));
        event.registrar("1").playToServer(
                FarTrainSubscription.TYPE,
                FarTrainSubscription.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof net.minecraft.server.level.ServerPlayer player) {
                        FarTrainServerSync.setClientWantsSync(player.getUUID(), payload.wantsSync());
                    }
                }));
        event.registrar("1").playToClient(
                BlueprintSyncPayload.TYPE,
                BlueprintSyncPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(
                        () -> dev.createoddities.blueprint.BlueprintClientState.acceptSync(payload.data())));
        event.registrar("1").playToClient(
                BlueprintStationListPayload.TYPE,
                BlueprintStationListPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(
                        () -> dev.createoddities.blueprint.BlueprintClientState.acceptStations(payload.stations())));
        event.registrar("1").playToServer(
                BlueprintActionPayload.TYPE,
                BlueprintActionPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof net.minecraft.server.level.ServerPlayer player) {
                        dev.createoddities.blueprint.BlueprintServer.handleAction(player, payload);
                    }
                }));
        event.registrar("1").playToServer(
                BlueprintPlanSavePayload.TYPE,
                BlueprintPlanSavePayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof net.minecraft.server.level.ServerPlayer player) {
                        dev.createoddities.blueprint.BlueprintServer.handleSavePlan(player, payload);
                    }
                }));
        event.registrar("1").playToClient(
                BlueprintPlanResultPayload.TYPE,
                BlueprintPlanResultPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() ->
                        dev.createoddities.blueprint.BlueprintClientState.acceptPlanResult(
                                payload.success(), payload.messageKey())));
    }
}
