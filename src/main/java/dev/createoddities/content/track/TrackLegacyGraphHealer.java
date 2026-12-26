package dev.createoddities.content.track;

import com.simibubi.create.content.trains.track.TrackBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

import java.util.HashSet;
import java.util.Set;

/**
 * Re-seeds Create's client/server railway graph for tracks saved by older
 * versions. TrackBlock.tick calls TrackPropagator.onRailAdded, the same path
 * a normal rail placement/update uses; one seed per loaded track section is
 * enough because propagator walks connected rails from that seed.
 */
public final class TrackLegacyGraphHealer {
    private static final Set<Long> SEEDED_SECTIONS = new HashSet<>();

    private TrackLegacyGraphHealer() {
    }

    @SubscribeEvent
    public static void onChunkLoad(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        int cx = event.getChunk().getPos().x;
        int cz = event.getChunk().getPos().z;
        LevelChunkSection[] sections = event.getChunk().getSections();
        for (int i = 0; i < sections.length; i++) {
            LevelChunkSection section = sections[i];
            if (section.hasOnlyAir() || !section.maybeHas(
                    state -> state.getBlock() instanceof TrackBlock)) {
                continue;
            }
            long key = BlockPos.asLong(cx, i, cz);
            if (!SEEDED_SECTIONS.add(key)) {
                continue;
            }
            int baseY = event.getChunk().getSectionYFromSectionIndex(i) << 4;
            boolean seeded = false;
            for (int y = 0; y < 16 && !seeded; y++) {
                for (int z = 0; z < 16 && !seeded; z++) {
                    for (int x = 0; x < 16; x++) {
                        BlockState state = section.getBlockState(x, y, z);
                        if (state.getBlock() instanceof TrackBlock) {
                            BlockPos pos = new BlockPos(cx << 4 | x, baseY | y, cz << 4 | z);
                            level.scheduleTick(pos, state.getBlock(), 1);
                            seeded = true;
                            break;
                        }
                    }
                }
            }
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        SEEDED_SECTIONS.clear();
    }
}
