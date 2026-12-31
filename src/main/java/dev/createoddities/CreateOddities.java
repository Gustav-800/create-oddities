package dev.createoddities;

import dev.createoddities.config.OdditiesConfig;
import dev.createoddities.config.OdditiesServerConfig;
import dev.createoddities.content.fence.FenceEncasedShaftHandler;
import dev.createoddities.content.fence.OdditiesBlocks;
import dev.createoddities.content.track.TrackPlacementChunkLoader;
import dev.createoddities.module.ModuleManager;
import dev.createoddities.network.FarTrainServerSync;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.fml.loading.FMLEnvironment;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;

/**
 * Create Oddities: a modular collection of fixes, tweaks and additions for
 * Create and its addons.
 *
 * <p>0.2.0 adds the module framework, a client typewriter module and a
 * server-synchronised unit selector for the Aeronautics velocity sensor.</p>
 */
@Mod(value = CreateOddities.MODID)
public final class CreateOddities {
    public static final String MODID = "create_oddities";

    public CreateOddities(ModContainer modContainer, IEventBus modEventBus) {
        OdditiesBlocks.register(modEventBus);
        dev.createoddities.blueprint.BlueprintConditions.register(modEventBus);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, true,
                FenceEncasedShaftHandler::onRightClick);
        NeoForge.EVENT_BUS.addListener(TrackPlacementChunkLoader::onServerTick);
        NeoForge.EVENT_BUS.addListener(TrackPlacementChunkLoader::onServerStopped);
        NeoForge.EVENT_BUS.addListener(FarTrainServerSync::onServerTick);
        NeoForge.EVENT_BUS.addListener(FarTrainServerSync::onServerStopped);
        NeoForge.EVENT_BUS.addListener(FarTrainServerSync::onPlayerLoggedOut);
        NeoForge.EVENT_BUS.addListener(dev.createoddities.blueprint.BlueprintServer::onServerTick);
        NeoForge.EVENT_BUS.addListener(dev.createoddities.blueprint.BlueprintServer::onServerStopped);
        NeoForge.EVENT_BUS.addListener(dev.createoddities.blueprint.BlueprintServer::onPlayerLoggedOut);
        NeoForge.EVENT_BUS.addListener(dev.createoddities.blueprint.BlueprintServer::onChunkLoad);
        modEventBus.addListener(CreateOddities::onBuildCreativeTabs);
        modContainer.registerConfig(ModConfig.Type.SERVER, OdditiesServerConfig.SPEC);
        if (FMLEnvironment.dist.isClient()) {
            modContainer.registerConfig(ModConfig.Type.CLIENT, OdditiesConfig.SPEC);
            modEventBus.addListener(this::onClientSetup);
        }
    }

    private void onClientSetup(FMLClientSetupEvent event) {
        // Config values are not safe to read until after config load.
        event.enqueueWork(ModuleManager::initialize);
    }

    private static void onBuildCreativeTabs(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().location()
                .equals(ResourceLocation.fromNamespaceAndPath("create", "base"))) {
            ItemStack longTrack = new ItemStack(OdditiesBlocks.LONG_TRAIN_TRACK_ITEM.get());
            ItemStack createTrack = new ItemStack(BuiltInRegistries.ITEM.get(
                    ResourceLocation.fromNamespaceAndPath("create", "track")));
            boolean inserted = false;
            if (!createTrack.isEmpty()) {
                try {
                    event.insertAfter(createTrack, longTrack,
                            CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
                    inserted = true;
                } catch (IllegalArgumentException ignored) {
                    // Fall back to appending if Create's entry is unavailable.
                }
            }
            if (!inserted) {
                event.accept(longTrack);
            }
            if (OdditiesServerConfig.isTrackPlanningBlueprintEnabled()) {
                event.accept(new ItemStack(OdditiesBlocks.TRACK_PLANNING_BLUEPRINT_ITEM.get()));
            }
        }
    }
}
