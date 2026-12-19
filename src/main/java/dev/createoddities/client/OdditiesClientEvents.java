package dev.createoddities.client;

import dev.createoddities.CreateOddities;
import dev.createoddities.content.fence.FenceEncasedShaftRenderer;
import dev.createoddities.content.fence.OdditiesBlocks;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.RenderType;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

@EventBusSubscriber(modid = CreateOddities.MODID, value = Dist.CLIENT)
public final class OdditiesClientEvents {
    private OdditiesClientEvents() {
    }

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> ItemBlockRenderTypes.setRenderLayer(OdditiesBlocks.LONG_TRAIN_TRACK.get(),
                RenderType.cutoutMipped()));
    }

    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(OdditiesBlocks.FENCE_ENCASED_SHAFT_BE.get(),
                FenceEncasedShaftRenderer::new);
    }
}
