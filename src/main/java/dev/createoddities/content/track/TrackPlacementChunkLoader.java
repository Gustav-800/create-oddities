package dev.createoddities.content.track;

import com.simibubi.create.AllDataComponents;
import com.simibubi.create.content.trains.track.TrackPlacement.ConnectingFrom;
import dev.createoddities.config.OdditiesCommonConfig;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Keeps the chunks around the selected start block loaded while a player is
 * connecting a track with a selected start point. Create's placement limit can
 * be raised to 1024 blocks, far beyond the player's view distance; without this
 * ticket the start chunk unloads and Create reports the original block missing.
 *
 * <p>The ticket is tied to the held item's ConnectingFrom component, not to a
 * permanent forced chunk. Moving the selection, clearing it, switching away
 * from the track item, placing the track, or leaving the server releases it.</p>
 */
public final class TrackPlacementChunkLoader {
    /** 3x3 chunk area around the selected start block. */
    private static final int CHUNK_RADIUS = 1;

    private static final TicketType<UUID> PLACEMENT_TICKET = TicketType.create(
            "create_oddities_track_placement",
            Comparator.comparingLong(UUID::getMostSignificantBits)
                    .thenComparingLong(UUID::getLeastSignificantBits));

    private static final Map<UUID, HeldChunks> HELD = new HashMap<>();

    private TrackPlacementChunkLoader() {
    }

    private record HeldChunks(ResourceKey<Level> dimension, ChunkPos center) {
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server == null) {
            return;
        }
        if (!OdditiesCommonConfig.isKeepStartChunkLoadedEnabled()) {
            // Release everything this feature holds when it is switched off.
            if (!HELD.isEmpty()) {
                for (UUID player : new ArrayList<>(HELD.keySet())) {
                    release(server, player);
                }
            }
            return;
        }

        Set<UUID> active = new HashSet<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ConnectingFrom selected = findSelection(player);
            if (selected == null) {
                continue;
            }

            active.add(player.getUUID());
            ServerLevel level = player.serverLevel();
            ChunkPos center = new ChunkPos(selected.pos());
            HeldChunks held = HELD.get(player.getUUID());
            if (held != null && held.dimension().equals(level.dimension()) && held.center().equals(center)) {
                continue;
            }

            release(server, player.getUUID());
            level.getChunkSource().addRegionTicket(PLACEMENT_TICKET, center, CHUNK_RADIUS, player.getUUID());
            HELD.put(player.getUUID(), new HeldChunks(level.dimension(), center));
        }

        for (UUID player : new ArrayList<>(HELD.keySet())) {
            if (!active.contains(player)) {
                release(server, player);
            }
        }
    }

    public static void onServerStopped(ServerStoppedEvent event) {
        // The server drops all region tickets when its chunk source closes.
        HELD.clear();
    }

    private static ConnectingFrom findSelection(ServerPlayer player) {
        ConnectingFrom mainHand = selectionOf(player.getMainHandItem());
        if (mainHand != null) {
            return mainHand;
        }
        return selectionOf(player.getOffhandItem());
    }

    private static ConnectingFrom selectionOf(ItemStack stack) {
        if (stack.isEmpty()) {
            return null;
        }
        return stack.get(AllDataComponents.TRACK_CONNECTING_FROM);
    }

    private static void release(MinecraftServer server, UUID player) {
        HeldChunks held = HELD.remove(player);
        if (held == null) {
            return;
        }
        ServerLevel level = server.getLevel(held.dimension());
        if (level != null) {
            level.getChunkSource().removeRegionTicket(PLACEMENT_TICKET, held.center(), CHUNK_RADIUS, player);
        }
    }
}
