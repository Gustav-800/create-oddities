package dev.createoddities.network;

import com.simibubi.create.Create;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageBogey;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.DimensionPalette;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Prototype far-carriage transport. Create's server-side Train/Carriage keeps
 * running without chunk entities; this listener only forwards its already
 * computed anchors and complete contraption NBT to nearby clients.
 */
public final class FarTrainServerSync {
    private static final double RANGE = 4096.0;
    private static final long STRUCTURE_REFRESH_TICKS = 20L;
    private static final Map<StructureKey, CachedStructure> STRUCTURES = new HashMap<>();
    private static long serverTicks;

    private record StructureKey(ResourceLocation dimension, UUID trainId, int carriageIndex) {
    }

    private record CachedStructure(int hash, CompoundTag tag, long sampledTick) {
    }

    private FarTrainServerSync() {
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server == null) {
            return;
        }
        serverTicks++;
        if (serverTicks % 4L != 0L) {
            return;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ServerLevel level = player.serverLevel();
            List<FarTrainSync.CarriageSnapshot> snapshots = new ArrayList<>();
            for (Train train : Create.RAILWAYS.trains.values()) {
                if (train.invalid || train.carriages == null) {
                    continue;
                }
                for (int index = 0; index < train.carriages.size(); index++) {
                    Carriage carriage = train.carriages.get(index);
                    var dimensional = carriage.getDimensionalIfPresent(level.dimension());
                    if (dimensional == null || dimensional.positionAnchor == null
                            || dimensional.rotationAnchors == null) {
                        continue;
                    }
                    Vec3 first = dimensional.rotationAnchors.getFirst();
                    Vec3 second = dimensional.rotationAnchors.getSecond();
                    if (first == null || second == null
                            || dimensional.positionAnchor.distanceToSqr(player.position()) > RANGE * RANGE) {
                        continue;
                    }
                    CachedStructure structure = structureFor(level, train, carriage, index);
                    if (structure == null) {
                        continue;
                    }
                    double dx = first.x - second.x;
                    double dy = first.y - second.y;
                    double dz = first.z - second.z;
                    float yaw = (float) (Math.atan2(dz, dx) * 180.0 / Math.PI) + 180.0F;
                    float pitch = (float) -(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)) * 180.0 / Math.PI);
                    List<FarTrainSync.BogeySnapshot> bogeys = new ArrayList<>(2);
                    addBogey(bogeys, carriage.bogeys.getFirst());
                    if (carriage.bogeys.getSecond() != null) {
                        addBogey(bogeys, carriage.bogeys.getSecond());
                    }
                    snapshots.add(new FarTrainSync.CarriageSnapshot(train.id, index,
                            dimensional.positionAnchor, yaw, pitch, structure.hash(), structure.tag(),
                            carriage.bogeySpacing, List.copyOf(bogeys)));
                }
            }
            PacketDistributor.sendToPlayer(player,
                    new FarTrainSync(level.dimension().location(), List.copyOf(snapshots)));
        }
    }

    private static void addBogey(List<FarTrainSync.BogeySnapshot> bogeys, CarriageBogey bogey) {
        if (bogey == null || bogey.getStyle() == null || bogey.getSize() == null) {
            return;
        }
        CompoundTag data = bogey.bogeyData == null ? new CompoundTag() : bogey.bogeyData.copy();
        float yaw = 0.0F;
        float pitch = 0.0F;
        try {
            if (bogey.carriage != null && bogey.carriage.train != null && bogey.carriage.train.graph != null) {
                Vec3 leading = bogey.leading().getPosition(bogey.carriage.train.graph);
                Vec3 trailing = bogey.trailing().getPosition(bogey.carriage.train.graph);
                double dx = leading.x - trailing.x;
                double dy = leading.y - trailing.y;
                double dz = leading.z - trailing.z;
                float angle = (float) Math.toDegrees(Math.atan2(dz, dx)) + 90.0F;
                yaw = -angle;
                pitch = (float) Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
            }
        } catch (Throwable ignored) {
        }
        bogeys.add(new FarTrainSync.BogeySnapshot(bogey.getStyle().id,
                bogey.getSize().id(), bogey.isUpsideDown(), data, yaw, pitch, 0.0F));
    }

    private static CachedStructure structureFor(ServerLevel level, Train train, Carriage carriage, int index) {
        StructureKey key = new StructureKey(level.dimension().location(), train.id, index);
        CachedStructure cached = STRUCTURES.get(key);
        if (cached != null && serverTicks - cached.sampledTick() < STRUCTURE_REFRESH_TICKS) {
            return cached;
        }
        CompoundTag contraption = readContraption(level, carriage);
        if (contraption == null) {
            return cached;
        }
        int hash = contraption.toString().hashCode();
        if (cached != null && cached.hash() == hash) {
            CachedStructure refreshed = new CachedStructure(hash, cached.tag(), serverTicks);
            STRUCTURES.put(key, refreshed);
            return refreshed;
        }
        CachedStructure created = new CachedStructure(hash, contraption.copy(), serverTicks);
        STRUCTURES.put(key, created);
        return created;
    }

    private static CompoundTag readContraption(ServerLevel level, Carriage carriage) {
        try {
            var dimensional = carriage.getDimensionalIfPresent(level.dimension());
            if (dimensional != null && dimensional.entity != null) {
                CarriageContraptionEntity entity = dimensional.entity.get();
                if (entity != null) {
                    Contraption contraption = entity.getContraption();
                    if (contraption != null) {
                        return contraption.writeNBT(level.registryAccess(), false);
                    }
                }
            }
            CompoundTag carriageTag = carriage.write(new DimensionPalette(), level.registryAccess());
            CompoundTag entityTag = carriageTag.getCompound("Entity");
            CompoundTag contraption = entityTag.getCompound("Contraption");
            return contraption.isEmpty() ? null : contraption.copy();
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static void onServerStopped(ServerStoppedEvent event) {
        STRUCTURES.clear();
        serverTicks = 0L;
    }
}
