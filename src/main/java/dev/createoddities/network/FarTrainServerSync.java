package dev.createoddities.network;

import com.simibubi.create.Create;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageBogey;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.DimensionPalette;
import dev.createoddities.config.OdditiesCommonConfig;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Prototype far-carriage transport. Create's server-side Train/Carriage keeps
 * running without chunk entities; this listener only forwards its already
 * computed anchors and complete contraption NBT to nearby clients.
 */
public final class FarTrainServerSync {
    private static final double RANGE = 4096.0;
    private static final long STRUCTURE_REFRESH_TICKS = 20L;
    private static final Method CARRIAGE_SERIALIZE = findCarriageSerialize();

    private static final Map<StructureKey, CachedStructure> STRUCTURES = new HashMap<>();
    private static final Map<UUID, Map<String, Integer>> SENT_STRUCTURES = new HashMap<>();
    private static final Map<WheelKey, WheelState> WHEEL_STATES = new HashMap<>();
    /** Players that told us their far-train rendering switch is off. */
    private static final Map<UUID, Boolean> CLIENTS_WITHOUT_SYNC = new HashMap<>();

    private record WheelKey(ResourceLocation dimension, UUID trainId, int carriageIndex, int bogeyIndex) {
    }

    private static final class WheelState {
        Vec3 lastCenter;
        float angle;
    }


    private static long serverTicks;

    public static void setClientWantsSync(UUID player, boolean wantsSync) {
        if (wantsSync) {
            CLIENTS_WITHOUT_SYNC.remove(player);
        } else {
            CLIENTS_WITHOUT_SYNC.put(player, Boolean.TRUE);
        }
    }

    private static boolean clientWantsSync(UUID player) {
        return !CLIENTS_WITHOUT_SYNC.containsKey(player);
    }

    private record StructureKey(ResourceLocation dimension, UUID trainId, int carriageIndex) {
    }

    private record CachedStructure(int hash, CompoundTag tag, long sampledTick, boolean fromLiveEntity) {
    }

    private FarTrainServerSync() {
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server == null) {
            return;
        }
        if (!OdditiesCommonConfig.isFarTrainRenderingEnabled()) {
            // Switching the system off must leave no cached train data behind.
            if (!STRUCTURES.isEmpty() || !SENT_STRUCTURES.isEmpty() || !WHEEL_STATES.isEmpty()) {
                STRUCTURES.clear();
                SENT_STRUCTURES.clear();
                WHEEL_STATES.clear();
            }
            return;
        }
        serverTicks++;
        // Pose snapshots are tiny (structure NBT is only sent on change).
        // Send them every tick so the client interpolation does not add a
        // full 4-tick packet interval of positional lag behind the train.
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!clientWantsSync(player.getUUID())) {
                continue;
            }
            ServerLevel level = player.serverLevel();
            Map<String, Integer> sent = SENT_STRUCTURES.computeIfAbsent(player.getUUID(), id -> new HashMap<>());
            List<FarTrainSync.CarriageSnapshot> snapshots = new ArrayList<>();
            for (Train train : Create.RAILWAYS.trains.values()) {
                if (train.invalid || train.carriages == null) {
                    continue;
                }
                for (int index = 0; index < train.carriages.size(); index++) {
                    Carriage carriage = train.carriages.get(index);
                    var dimensional = carriage.getDimensionalIfPresent(level.dimension());
                    if (dimensional == null) {
                        continue;
                    }
                    Vec3 posePosition = dimensional.positionAnchor;
                    float yaw = 0.0F;
                    float pitch = 0.0F;
                    boolean havePose = false;
                    // Prefer Create's already-maintained carriage anchors. The
                    // live bogey points are only a fallback for cases where
                    // rotationAnchors have not been initialised yet.
                    if (dimensional.positionAnchor != null && dimensional.rotationAnchors != null) {
                        Vec3 first = dimensional.rotationAnchors.getFirst();
                        Vec3 second = dimensional.rotationAnchors.getSecond();
                        if (first != null && second != null) {
                            double dx = first.x - second.x;
                            double dy = first.y - second.y;
                            double dz = first.z - second.z;
                            yaw = (float) (Math.atan2(dz, dx) * 180.0 / Math.PI) + 180.0F;
                            pitch = (float) -(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz))
                                    * 180.0 / Math.PI);
                            havePose = true;
                        }
                    }
                    if (!havePose && carriage.bogeys.getSecond() != null) {
                        try {
                            Vec3 lead = bogeyCenter(carriage.bogeys.getFirst());
                            Vec3 trail = bogeyCenter(carriage.bogeys.getSecond());
                            if (lead != null && trail != null && lead.distanceToSqr(trail) > 1.0E-8) {
                                if (posePosition == null) {
                                    posePosition = lead.add(trail).scale(0.5);
                                }
                                double dx = lead.x - trail.x;
                                double dy = lead.y - trail.y;
                                double dz = lead.z - trail.z;
                                yaw = (float) (Math.atan2(dz, dx) * 180.0 / Math.PI) + 180.0F;
                                pitch = (float) -(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz))
                                        * 180.0 / Math.PI);
                                havePose = true;
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                    if (!havePose || posePosition == null
                            || posePosition.distanceToSqr(player.position()) > RANGE * RANGE) {
                        continue;
                    }
                    CachedStructure structure = structureFor(level, train, carriage, index);
                    if (structure == null) {
                        continue;
                    }
                    List<FarTrainSync.BogeySnapshot> bogeys = new ArrayList<>(2);
                    addBogey(bogeys, carriage.bogeys.getFirst());
                    if (carriage.bogeys.getSecond() != null) {
                        addBogey(bogeys, carriage.bogeys.getSecond());
                    }
                    applyWheelAngles(level, train, index, carriage, bogeys);
                    String structureKey = level.dimension().location() + "|" + train.id + "|" + index;
                    CompoundTag structureTag = null;
                    if (!Objects.equals(sent.get(structureKey), structure.hash())) {
                        structureTag = structure.tag();
                        sent.put(structureKey, structure.hash());
                    }
                    snapshots.add(new FarTrainSync.CarriageSnapshot(train.id, index,
                            posePosition, yaw, pitch, structure.hash(), structureTag,
                            carriage.bogeySpacing, List.copyOf(bogeys)));
                }
            }
            PacketDistributor.sendToPlayer(player,
                    new FarTrainSync(level.dimension().location(), List.copyOf(snapshots)));
        }
    }

    private static Method findCarriageSerialize() {
        try {
            Method method = Carriage.class.getDeclaredMethod("serialize",
                    net.minecraft.world.entity.Entity.class);
            method.setAccessible(true);
            return method;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void rememberLiveStructure(Carriage carriage, CarriageContraptionEntity entity) {
        if (CARRIAGE_SERIALIZE == null) {
            return;
        }
        try {
            CARRIAGE_SERIALIZE.invoke(carriage, entity);
        } catch (Throwable ignored) {
        }
    }

    private static void applyWheelAngles(ServerLevel level, Train train, int carriageIndex,
                                         Carriage carriage, List<FarTrainSync.BogeySnapshot> snapshots) {
        Vec3 forward = null;
        var dimensional = carriage.getDimensionalIfPresent(level.dimension());
        if (dimensional != null && dimensional.rotationAnchors != null) {
            Vec3 first = dimensional.rotationAnchors.getFirst();
            Vec3 second = dimensional.rotationAnchors.getSecond();
            if (first != null && second != null && first.distanceToSqr(second) > 1.0E-8) {
                forward = first.subtract(second).normalize();
            }
        }
        for (int i = 0; i < snapshots.size(); i++) {
            CarriageBogey bogey = i == 0 ? carriage.bogeys.getFirst() : carriage.bogeys.getSecond();
            if (bogey == null || bogey.getStyle() == null || bogey.getSize() == null) {
                continue;
            }
            Vec3 center = bogeyCenter(bogey);
            if (center == null) {
                continue;
            }
            WheelKey key = new WheelKey(level.dimension().location(), train.id, carriageIndex, i);
            WheelState state = WHEEL_STATES.computeIfAbsent(key, id -> new WheelState());
            if (state.lastCenter != null) {
                Vec3 delta = center.subtract(state.lastCenter);
                double moved = forward == null ? delta.length() : delta.dot(forward);
                var block = bogey.getStyle().getBlockForSize(bogey.getSize());
                if (block != null && Math.abs(moved) > 1.0E-9) {
                    double radius = block.getWheelRadius();
                    if (radius > 1.0E-4) {
                        // In-game test shows the visual wheel axis requires the
                        // opposite sign to the forward displacement projection.
                        state.angle = (float) Mth.wrapDegrees(state.angle - Math.toDegrees(moved / radius));
                    }
                }
            }
            state.lastCenter = center;
            FarTrainSync.BogeySnapshot old = snapshots.get(i);
            snapshots.set(i, new FarTrainSync.BogeySnapshot(old.style(), old.size(), old.upsideDown(),
                    old.data(), old.yaw(), old.pitch(), state.angle));
        }
    }

    private static Vec3 bogeyCenter(CarriageBogey bogey) {
        if (bogey == null || bogey.carriage == null || bogey.carriage.train == null
                || bogey.carriage.train.graph == null) {
            return null;
        }
        Vec3 a = bogey.leading().getPosition(bogey.carriage.train.graph);
        Vec3 b = bogey.trailing().getPosition(bogey.carriage.train.graph);
        return a.add(b).scale(0.5);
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
                // CarriageBogey.updateAngles() computes localYaw as
                // atan2(dz,dx)+90 and then stores its NEGATION in bogey.yaw.
                // translateBogey reads that stored (negative) value.
                float localYaw = (float) Math.toDegrees(Math.atan2(dz, dx)) + 90.0F;
                yaw = -localYaw;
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
        if (cached != null && cached.fromLiveEntity()) {
            return cached;
        }
        CarriageContraptionEntity liveEntity = liveEntity(level, carriage);
        if (liveEntity != null) {
            Contraption live = liveEntity.getContraption();
            if (live != null) {
                CompoundTag freshTag = live.writeNBT(level.registryAccess(), false);
                rememberLiveStructure(carriage, liveEntity);
                int freshHash = freshTag.toString().hashCode();
                CachedStructure repaired = new CachedStructure(freshHash, freshTag.copy(), serverTicks, true);
                STRUCTURES.put(key, repaired);
                return repaired;
            }
        }
        if (cached != null) {
            return cached;
        }
        CompoundTag contraption = readContraption(level, carriage);
        if (contraption == null) {
            return null;
        }
        int hash = contraption.toString().hashCode();
        CachedStructure created = new CachedStructure(hash, contraption.copy(), serverTicks, false);
        STRUCTURES.put(key, created);
        return created;
    }

    private static CarriageContraptionEntity liveEntity(ServerLevel level, Carriage carriage) {
        try {
            var dimensional = carriage.getDimensionalIfPresent(level.dimension());
            if (dimensional != null && dimensional.entity != null) {
                return dimensional.entity.get();
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static CompoundTag readContraption(ServerLevel level, Carriage carriage) {
        try {
            var dimensional = carriage.getDimensionalIfPresent(level.dimension());
            if (dimensional != null && dimensional.entity != null) {
                CarriageContraptionEntity entity = dimensional.entity.get();
                if (entity != null) {
                    Contraption contraption = entity.getContraption();
                    if (contraption != null) {
                        CompoundTag structure = contraption.writeNBT(level.registryAccess(), false);
                        // Create normally serializes a carriage only when its
                        // entity is removed. Persist it as soon as we can read
                        // it, so a later far-away rejoin still has the
                        // complete Contraption even if the entity never ticked
                        // again in this session.
                        rememberLiveStructure(carriage, entity);
                        return structure;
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
        SENT_STRUCTURES.clear();
        WHEEL_STATES.clear();
        CLIENTS_WITHOUT_SYNC.clear();
        serverTicks = 0L;
    }

    public static void onPlayerLoggedOut(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        SENT_STRUCTURES.remove(event.getEntity().getUUID());
        CLIENTS_WITHOUT_SYNC.remove(event.getEntity().getUUID());
    }
}
