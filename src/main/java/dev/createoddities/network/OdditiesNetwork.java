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
    }
}
