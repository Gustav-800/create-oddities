package dev.createoddities.content.fence;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.trains.track.TrackBlockItem;
import com.simibubi.create.content.trains.track.TrackMaterial;
import com.simibubi.create.content.trains.track.TrackMaterialFactory;
import dev.createoddities.CreateOddities;
import dev.createoddities.content.blueprint.TrackPlanningBlueprintItem;
import dev.createoddities.content.track.LongTrainTrackBlock;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Registry entries for the optional fence/railing encased shaft.
 *
 * <p>The block intentionally has no BlockItem. It is created by converting a
 * fence or bars with a Create shaft and drops its parts when broken.</p>
 */
public final class OdditiesBlocks {
    public static final DeferredRegister.Blocks BLOCKS =
            DeferredRegister.createBlocks(CreateOddities.MODID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, CreateOddities.MODID);
    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(Registries.ITEM, CreateOddities.MODID);

    public static final DeferredHolder<Block, FenceEncasedShaftBlock> FENCE_ENCASED_SHAFT =
            BLOCKS.register("fence_encased_shaft", FenceEncasedShaftBlock::new);
    public static final DeferredHolder<Block, BarEncasedShaftBlock> BAR_ENCASED_SHAFT =
            BLOCKS.register("bar_encased_shaft", BarEncasedShaftBlock::new);

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<FenceEncasedShaftBlockEntity>>
            FENCE_ENCASED_SHAFT_BE = BLOCK_ENTITIES.register("fence_encased_shaft",
            () -> BlockEntityType.Builder.of(FenceEncasedShaftBlockEntity::new,
                    FENCE_ENCASED_SHAFT.get(), BAR_ENCASED_SHAFT.get()).build(null));

    public static final DeferredHolder<Block, LongTrainTrackBlock> LONG_TRAIN_TRACK =
            BLOCKS.register("long_train_track",
                    () -> new LongTrainTrackBlock(
                            BlockBehaviour.Properties.ofFullCopy(AllBlocks.TRACK.get()),
                            LongTrainMaterial.MATERIAL));

    public static final DeferredHolder<Item, TrackBlockItem> LONG_TRAIN_TRACK_ITEM =
            ITEMS.register("long_train_track",
                    () -> new TrackBlockItem(LONG_TRAIN_TRACK.get(), new Item.Properties()));

    public static final DeferredHolder<Item, TrackPlanningBlueprintItem> TRACK_PLANNING_BLUEPRINT_ITEM =
            ITEMS.register("track_planning_blueprint",
                    () -> new TrackPlanningBlueprintItem(new Item.Properties().stacksTo(1)));

    /**
     * Kept in a nested holder so the material's lazy block supplier can refer
     * back to the DeferredHolder without an illegal forward reference.
     */
    private static final class LongTrainMaterial {
        private static final TrackMaterial MATERIAL = TrackMaterialFactory.make(
                        ResourceLocation.fromNamespaceAndPath(CreateOddities.MODID, "long_train_track"))
                .lang("Long Train Track")
                .block(() -> () -> LONG_TRAIN_TRACK.get())
                .particle(ResourceLocation.fromNamespaceAndPath("create",
                        "block/palettes/stone_types/polished/andesite_cut_polished"))
                .defaultModels()
                .noRecipeGen()
                .build();
    }

    private OdditiesBlocks() {
    }

    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
        ITEMS.register(modBus);
    }
}
