package dev.createoddities.content.track;

import com.simibubi.create.Create;
import com.simibubi.create.content.equipment.wrench.WrenchItem;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNode;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;
import com.simibubi.create.content.trains.track.BezierConnection;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackBlockEntity;
import com.simibubi.create.content.trains.track.TrackRenderer;
import com.simibubi.create.content.trains.track.TrackShape;
import dev.createoddities.CreateOddities;
import dev.createoddities.config.OdditiesServerConfig;
import dev.createoddities.network.CurveOutlineBox;
import dev.createoddities.network.WrenchSelectionSync;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.UUID;

/**
 * Wrench shortcut for removing one continuous section of track.
 *
 * <p>Right-click two aligned/static track blocks with Create's wrench, then
 * sneak-right-click air. The two selected blocks and every aligned or Bezier
 * track between them are removed; block and curve items are returned to the
 * player's inventory. On a loop the shortest arc is chosen.</p>
 *
 * <p>This feature is server-side and independent from the Distant Horizons
 * far-track renderer. It is disabled by its own server config entry.</p>
 */
@EventBusSubscriber(modid = CreateOddities.MODID)
public final class WrenchTrackRemoval {
    private static final String MESSAGE_PREFIX = "create_oddities.wrench_track_removal.";
    private static final Map<UUID, Selection> SELECTIONS = new HashMap<>();

    private WrenchTrackRemoval() {
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getLevel() instanceof ServerLevel level)
                || event.getHand() != InteractionHand.MAIN_HAND
                || !(event.getItemStack().getItem() instanceof WrenchItem)
                || !OdditiesServerConfig.isWrenchBatchRemovalEnabled()) {
            return;
        }
        ServerPlayer player = (ServerPlayer) event.getEntity();
        if (player.isShiftKeyDown()) {
            return;
        }
        BlockPos pos = event.getPos();
        if (!createoddities$isAlignedTrack(level.getBlockState(pos))) {
            return;
        }

        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);

        Selection current = SELECTIONS.get(player.getUUID());
        if (current != null && level.dimension().equals(current.dimension())
                && (pos.equals(current.first()) || pos.equals(current.second()))) {
            // Right-clicking an already selected track toggles it off. If two
            // tracks were selected, the other one stays as the first point so
            // a new second point can be picked without losing the first.
            BlockPos remaining = pos.equals(current.first()) ? current.second() : current.first();
            if (remaining == null) {
                SELECTIONS.remove(player.getUUID());
                createoddities$sendClear(level, player);
            } else {
                Selection selection = new Selection(current.dimension(), remaining, null);
                SELECTIONS.put(player.getUUID(), selection);
                createoddities$sendPreview(level, player, selection);
            }
            createoddities$tell(player, "deselected");
            return;
        }
        if (current == null || current.second() != null
                || !level.dimension().equals(current.dimension())) {
            Selection selection = new Selection(level.dimension(), pos, null);
            SELECTIONS.put(player.getUUID(), selection);
            createoddities$tell(player, "first");
            createoddities$sendPreview(level, player, selection);
        } else {
            Selection selection = new Selection(level.dimension(), current.first(), pos);
            SELECTIONS.put(player.getUUID(), selection);
            createoddities$tell(player, "second");
            createoddities$sendPreview(level, player, selection);
        }
    }

    @SubscribeEvent
    public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        if (!(event.getLevel() instanceof ServerLevel level)
                || event.getHand() != InteractionHand.MAIN_HAND
                || !(event.getItemStack().getItem() instanceof WrenchItem)
                || !OdditiesServerConfig.isWrenchBatchRemovalEnabled()) {
            return;
        }
        ServerPlayer player = (ServerPlayer) event.getEntity();
        Selection selection = SELECTIONS.get(player.getUUID());
        if (selection == null) {
            return;
        }

        BlockHitResult target = level.clip(new ClipContext(player.getEyePosition(),
                player.getEyePosition().add(player.getLookAngle().scale(player.blockInteractionRange())),
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        if (target.getType() != HitResult.Type.MISS) {
            return;
        }

        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        if (!player.isShiftKeyDown()) {
            SELECTIONS.remove(player.getUUID());
            createoddities$sendClear(level, player);
            createoddities$tell(player, "exited");
            return;
        }
        if (!level.dimension().equals(selection.dimension()) || selection.second() == null) {
            createoddities$tell(player, "incomplete");
            return;
        }

        RemovalPlan plan = createoddities$findRemovalPlan(level, selection.first(), selection.second());
        if (plan == null) {
            createoddities$tell(player, "no_path");
            return;
        }
        int equivalentTracks = plan.blocks.size();
        for (BezierConnection curve : plan.curves.values()) {
            // A Bezier curve counts as its span in track blocks (at least 1),
            // so a long curve cannot hide between two cheap endpoint blocks.
            equivalentTracks += Math.max(1, (int) Math.ceil(curve.getLength()));
        }
        int maxRemovedBlocks = OdditiesServerConfig.wrenchBatchRemovalMaxBlocks();
        if (equivalentTracks > maxRemovedBlocks) {
            player.displayClientMessage(Component.translatable(MESSAGE_PREFIX + "too_many",
                    plan.blocks.size(), plan.curves.size(), equivalentTracks, maxRemovedBlocks)
                    .withStyle(ChatFormatting.RED), true);
            return;
        }
        for (BlockPos pos : plan.blocks) {
            if (!level.hasChunkAt(pos)) {
                createoddities$tell(player, "unloaded");
                return;
            }
        }
        for (BezierConnection curve : plan.curves.values()) {
            if (!level.hasChunkAt(curve.bePositions.getFirst())
                    || !level.hasChunkAt(curve.bePositions.getSecond())) {
                createoddities$tell(player, "unloaded");
                return;
            }
        }

        int removedBlocks = createoddities$execute(level, player, plan);
        SELECTIONS.remove(player.getUUID());
        createoddities$sendClear(level, player);
        player.displayClientMessage(Component.translatable(MESSAGE_PREFIX + "removed", removedBlocks)
                .withStyle(ChatFormatting.GREEN), true);
    }

    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        SELECTIONS.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        Selection selection = SELECTIONS.get(player.getUUID());
        if (selection == null) {
            return;
        }
        if (!OdditiesServerConfig.isWrenchBatchRemovalEnabled()
                || !player.level().dimension().equals(selection.dimension())
                || !(player.getMainHandItem().getItem() instanceof WrenchItem)) {
            SELECTIONS.remove(player.getUUID());
            if (player.level() instanceof ServerLevel level) {
                createoddities$sendClear(level, player);
            }
            createoddities$tell(player, "exited");
            return;
        }
        // If either selected track block was removed (broken manually, by the
        // batch removal, explosions, another mod, etc.), cancel the selection
        // and clear the client highlight instead of keeping a stale preview.
        if (player.level() instanceof ServerLevel level) {
            boolean firstMissing = level.hasChunkAt(selection.first())
                    && !createoddities$isAlignedTrack(level.getBlockState(selection.first()));
            boolean secondMissing = selection.second() != null && level.hasChunkAt(selection.second())
                    && !createoddities$isAlignedTrack(level.getBlockState(selection.second()));
            if (firstMissing || secondMissing) {
                SELECTIONS.remove(player.getUUID());
                createoddities$sendClear(level, player);
                createoddities$tell(player, "deselected");
            }
        }
    }

    private static boolean createoddities$isAlignedTrack(BlockState state) {
        if (!(state.getBlock() instanceof TrackBlock)) {
            return false;
        }
        if (!state.hasProperty(TrackBlock.SHAPE)) {
            return false;
        }
        TrackShape shape = state.getValue(TrackBlock.SHAPE);
        return !shape.isJunction() && !shape.isPortal();
    }

    private static void createoddities$tell(ServerPlayer player, String key) {
        player.displayClientMessage(Component.translatable(MESSAGE_PREFIX + key), true);
    }

    private static void createoddities$sendPreview(ServerLevel level, ServerPlayer player, Selection selection) {
        List<BlockPos> blocks = new ArrayList<>();
        List<CurveOutlineBox> curveOutlines = new ArrayList<>();
        List<BezierConnection> removalCurves = new ArrayList<>();
        boolean singleSelection = selection.second() == null;
        RemovalPlan plan = null;
        if (selection.second() != null) {
            plan = createoddities$findRemovalPlan(level, selection.first(), selection.second());
            if (plan != null) {
                blocks.addAll(plan.blocks);
                int curveGroup = 0;
                for (BezierConnection curve : plan.curves.values()) {
                    removalCurves.add(curve);
                    // Close the highlighted path at a curve end that is not
                    // attached to a removed block (a curve pointing outside the
                    // selected range); ends touching removed blocks stay open.
                    boolean capBack = !plan.blocks.contains(curve.bePositions.getFirst());
                    boolean capForward = !plan.blocks.contains(curve.bePositions.getSecond());
                    createoddities$addCurveHighlight(curve, curveOutlines, curveGroup++,
                            capBack, capForward);
                }
            }
        }
        if (blocks.isEmpty()) {
            blocks.add(selection.first());
            if (selection.second() != null) {
                blocks.add(selection.second());
            }
        }
        List<Integer> blockStates = new ArrayList<>(blocks.size());
        for (BlockPos pos : blocks) {
            BlockState state = level.getBlockState(pos);
            blockStates.add(Block.BLOCK_STATE_REGISTRY.getId(state));
        }
        List<Integer> outlineModes = new ArrayList<>(blocks.size());
        List<Float> innerX = new ArrayList<>(blocks.size());
        List<Float> innerZ = new ArrayList<>(blocks.size());
        Set<BlockPos> selectedBlocks = new HashSet<>(blocks);
        for (BlockPos pos : blocks) {
            if (singleSelection) {
                outlineModes.add(0);
                innerX.add(0.0F);
                innerZ.add(0.0F);
            } else if ((pos.equals(selection.first()) || pos.equals(selection.second()))
                    && (plan == null || !createoddities$isCurveJunction(pos, plan, selectedBlocks))) {
                // A selected block keeps only its outer-facing crossbar/vertical
                // segments. A non-selected block inside the range (including a
                // curve endpoint inside the range) is handled by the mode-1
                // branch below and loses all crossbar/vertical segments.
                outlineModes.add(2);
                Vec3 inward = createoddities$inwardDirection(pos, selection.first(), selection.second(),
                        selectedBlocks, removalCurves);
                innerX.add((float) inward.x);
                innerZ.add((float) inward.z);
            } else {
                outlineModes.add(1);
                innerX.add(0.0F);
                innerZ.add(0.0F);
            }
        }
        PacketDistributor.sendToPlayer(player,
                new WrenchSelectionSync(level.dimension().location(), selection.first(), selection.second(),
                        List.copyOf(blocks), List.copyOf(blockStates),
                        List.copyOf(outlineModes), List.copyOf(innerX), List.copyOf(innerZ),
                        List.copyOf(curveOutlines)));
    }

    /**
     * A selected block that is an endpoint of a highlighted curve leading
     * outside the removed block set is an interior junction of the drawn path
     * (the curve continues through it), so all its transverse lines are hidden
     * and the far end of that curve closes the path instead.
     */
    private static boolean createoddities$isCurveJunction(BlockPos pos, RemovalPlan plan,
                                                          Set<BlockPos> selectedBlocks) {
        for (BezierConnection curve : plan.curves.values()) {
            BlockPos start = curve.bePositions.getFirst();
            BlockPos end = curve.bePositions.getSecond();
            if (pos.equals(start) && !selectedBlocks.contains(end)) {
                return true;
            }
            if (pos.equals(end) && !selectedBlocks.contains(start)) {
                return true;
            }
        }
        return false;
    }

    private static Vec3 createoddities$inwardDirection(BlockPos pos, BlockPos first, BlockPos second,
                                                       Set<BlockPos> selected, List<BezierConnection> curves) {
        BlockPos other = pos.equals(first) ? second : first;
        // If the selected block is an endpoint of a curve that is part of the
        // removal path, that curve tangent is authoritative. Neighbouring
        // blocks can belong to a different branch/type at a junction.
        for (BezierConnection curve : curves) {
            if (curve.bePositions.getFirst().equals(pos)) {
                Vec3 dir = curve.getPosition(Math.min(0.05, 1.0 / Math.max(8, curve.getSegmentCount())))
                        .subtract(curve.getPosition(0.0));
                dir = new Vec3(dir.x, 0.0, dir.z);
                if (dir.lengthSqr() > 1.0E-8) {
                    return dir.normalize();
                }
            }
            if (curve.bePositions.getSecond().equals(pos)) {
                Vec3 dir = curve.getPosition(Math.max(0.95, 1.0 - 1.0 / Math.max(8, curve.getSegmentCount())))
                        .subtract(curve.getPosition(1.0));
                dir = new Vec3(dir.x, 0.0, dir.z);
                if (dir.lengthSqr() > 1.0E-8) {
                    return dir.normalize();
                }
            }
        }
        Vec3 fallback = Vec3.ZERO;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dy == 0 && dz == 0) {
                        continue;
                    }
                    BlockPos neighbour = pos.offset(dx, dy, dz);
                    if (!selected.contains(neighbour)) {
                        continue;
                    }
                    Vec3 dir = Vec3.atCenterOf(neighbour).subtract(Vec3.atCenterOf(pos));
                    dir = new Vec3(dir.x, 0.0, dir.z);
                    if (dir.lengthSqr() < 1.0E-6) {
                        continue;
                    }
                    dir = dir.normalize();
                    if (!neighbour.equals(other)) {
                        return dir;
                    }
                    fallback = dir;
                }
            }
        }
        if (fallback.lengthSqr() > 1.0E-6) {
            return fallback;
        }
        if (other != null) {
            Vec3 dir = Vec3.atCenterOf(other).subtract(Vec3.atCenterOf(pos));
            dir = new Vec3(dir.x, 0.0, dir.z);
            if (dir.lengthSqr() > 1.0E-6) {
                return dir.normalize();
            }
        }
        return Vec3.ZERO;
    }

    private static void createoddities$sendClear(ServerLevel level, ServerPlayer player) {
        PacketDistributor.sendToPlayer(player,
                new WrenchSelectionSync(level.dimension().location(), null, null,
                        List.of(), List.of(), List.of(), List.of(), List.of(), List.of()));
    }

    private static final float[] TIE_MIN = {-0.872F, -0.191F, -0.109F};
    private static final float[] TIE_MAX = {1.872F, 0.078F, 0.609F};
    private static final float[] RAIL_MIN = {-0.13125F, 0.0F, 0.0F};
    private static final float[] RAIL_MAX = {0.13125F, 0.28358F, 0.5F};
    private static final int MAX_CURVE_BOX_SAMPLES = 64;

    private static void createoddities$addCurveHighlight(BezierConnection curve,
                                                         List<CurveOutlineBox> outlines,
                                                         int curveGroup,
                                                         boolean capBack, boolean capForward) {
        BezierConnection.SegmentAngles segments = curve.getBakedSegments();
        int length = segments.length;
        if (length <= 1) {
            return;
        }
        int samples = Math.min(length - 1, MAX_CURVE_BOX_SAMPLES);
        float stride = samples <= 1 ? 1.0F : (float) (length - 2) / (samples - 1);
        Vec3 origin = Vec3.atLowerCornerOf(curve.bePositions.getFirst());
        for (int sample = 0; sample < samples; sample++) {
            int index = samples == 1 ? 1
                    : 1 + Math.round(sample * (length - 2.0F) / (samples - 1));
            addOrientedBox(outlines, segments.tieTransform[index], TIE_MIN, TIE_MAX, stride, origin,
                    curveGroup, 0, capBack && sample == 0, capForward && sample == samples - 1);
        }
    }

    private static void addOrientedBox(List<CurveOutlineBox> boxes,
                                       com.mojang.blaze3d.vertex.PoseStack.Pose pose,
                                       float[] min, float[] max, float stride, Vec3 origin,
                                       int curveGroup, int part, boolean capBack, boolean capForward) {
        Matrix4f matrix = pose.pose();
        Vector3f localCenter = new Vector3f(
                (min[0] + max[0]) * 0.5F, (min[1] + max[1]) * 0.5F, (min[2] + max[2]) * 0.5F);
        float halfX = (max[0] - min[0]) * 0.5F;
        float halfY = (max[1] - min[1]) * 0.5F;
        float halfZ = (max[2] - min[2]) * 0.5F;
        Vector3f center = matrix.transformPosition(localCenter, new Vector3f());
        Vector3f axisX = matrix.transformPosition(
                new Vector3f(localCenter.x + halfX, localCenter.y, localCenter.z), new Vector3f()).sub(center);
        Vector3f axisY = matrix.transformPosition(
                new Vector3f(localCenter.x, localCenter.y + halfY, localCenter.z), new Vector3f()).sub(center);
        Vector3f axisZ = matrix.transformPosition(
                new Vector3f(localCenter.x, localCenter.y, localCenter.z + halfZ), new Vector3f()).sub(center);
        axisZ.mul(stride);
        center.add((float) origin.x, (float) origin.y, (float) origin.z);
        boxes.add(new CurveOutlineBox(
                center.x, center.y, center.z,
                axisX.x, axisX.y, axisX.z,
                axisY.x, axisY.y, axisY.z,
                axisZ.x, axisZ.y, axisZ.z,
                curveGroup, part, capBack, capForward));
    }

    private static int createoddities$execute(ServerLevel level, ServerPlayer player, RemovalPlan plan) {
        boolean returnItems = !player.isCreative();
        // Creative mode should remove without duplicating items.
        if (returnItems) {
            for (BezierConnection curve : plan.curves.values()) {
                curve.addItemsToPlayer(player);
            }
        }
        for (BezierConnection curve : plan.curves.values()) {
            BlockPos a = curve.bePositions.getFirst();
            BlockPos b = curve.bePositions.getSecond();
            if (level.getBlockEntity(a) instanceof TrackBlockEntity be) {
                be.removeConnection(b);
            }
            if (level.getBlockEntity(b) instanceof TrackBlockEntity be) {
                be.removeConnection(a);
            }
        }

        int removedBlocks = 0;
        for (BlockPos pos : plan.blocks) {
            BlockState state = level.getBlockState(pos);
            if (!(state.getBlock() instanceof TrackBlock)) {
                continue;
            }
            if (returnItems) {
                ItemStack item = new ItemStack(state.getBlock().asItem());
                if (!item.isEmpty()) {
                    player.getInventory().placeItemBackInInventory(item);
                }
            }
            removedBlocks++;
        }
        for (BlockPos pos : plan.blocks) {
            if (level.getBlockState(pos).getBlock() instanceof TrackBlock) {
                level.destroyBlock(pos, false);
            }
        }
        return removedBlocks;
    }

    private static RemovalPlan createoddities$findRemovalPlan(ServerLevel level, BlockPos first, BlockPos second) {
        if (first.equals(second) || Create.RAILWAYS.trackNetworks == null) {
            return null;
        }
        for (TrackGraph graph : Create.RAILWAYS.trackNetworks.values()) {
            ChainInfo a = createoddities$findChain(level, graph, first);
            if (a == null) {
                continue;
            }
            ChainInfo b = createoddities$findChain(level, graph, second);
            if (b == null) {
                continue;
            }
            RemovalPlan plan = createoddities$buildPlan(level, graph, a, b);
            if (plan != null) {
                return plan;
            }
        }
        return null;
    }

    private static ChainInfo createoddities$findChain(ServerLevel level, TrackGraph graph, BlockPos target) {
        for (TrackNodeLocation location : graph.getNodes()) {
            if (!level.dimension().equals(location.dimension)) {
                continue;
            }
            TrackNode node = graph.locateNode(location);
            Map<TrackNode, TrackEdge> connections = graph.getConnectionsFrom(node);
            int nodeHash = node.hashCode();
            for (Map.Entry<TrackNode, TrackEdge> entry : connections.entrySet()) {
                TrackNode other = entry.getKey();
                if (other.hashCode() > nodeHash) {
                    continue;
                }
                TrackEdge edge = entry.getValue();
                if (edge.getTurn() != null || edge.isInterDimensional()) {
                    continue;
                }
                ChainPlan plan = createoddities$planForEdge(node, other, edge);
                if (plan == null) {
                    continue;
                }
                Vec3 a = node.getLocation().getLocation();
                Vec3 b = other.getLocation().getLocation();
                TrackNode startNode = node;
                TrackNode endNode = other;
                if (b.subtract(a).dot(plan.step) < 0) {
                    Vec3 swap = a;
                    a = b;
                    b = swap;
                    TrackNode nodeSwap = startNode;
                    startNode = endNode;
                    endNode = nodeSwap;
                }
                List<BlockPos> blocks = createoddities$blocksBetween(a, b, plan.step);
                int index = blocks.indexOf(target);
                if (index >= 0) {
                    return new ChainInfo(graph, startNode, endNode, edge,
                            blocks, index, (float) plan.step.length());
                }
            }
        }
        return null;
    }

    private static RemovalPlan createoddities$buildPlan(ServerLevel level, TrackGraph graph,
                                                         ChainInfo from, ChainInfo to) {
        List<Candidate> candidates = new ArrayList<>();
        if (from.edge == to.edge) {
            int low = Math.min(from.index, to.index);
            int high = Math.max(from.index, to.index);
            if (low == high) {
                return null;
            }
            List<BlockPos> direct = from.blocks.subList(low, high + 1);
            candidates.add(Candidate.direct(direct, (high - low + 1) * from.stepLength));
        }

        List<Side> fromSides = createoddities$sides(from);
        List<Side> toSides = createoddities$sides(to);
        for (Side fromSide : fromSides) {
            for (Side toSide : toSides) {
                if (from.edge == to.edge && fromSide.node.equals(toSide.node)) {
                    continue;
                }
                PathResult path = createoddities$shortestPath(graph, fromSide.node, toSide.node,
                        from.edge, to.edge);
                if (path == null) {
                    continue;
                }
                double weight = fromSide.weight + toSide.weight + path.weight;
                candidates.add(Candidate.path(fromSide.blocks, toSide.blocks, path, weight));
            }
        }
        if (candidates.isEmpty()) {
            return null;
        }
        candidates.sort(Comparator.comparingDouble(Candidate::weight));
        Candidate best = candidates.get(0);

        Set<BlockPos> blocks = new LinkedHashSet<>();
        Map<CurveKey, BezierConnection> curves = new LinkedHashMap<>();
        if (best.directBlocks != null) {
            blocks.addAll(best.directBlocks);
        } else {
            blocks.addAll(best.fromBlocks);
            blocks.addAll(best.toBlocks);
            for (PathStep step : best.path.steps) {
                BezierConnection turn = step.edge.getTurn();
                if (turn != null) {
                    createoddities$addCurve(curves, blocks, turn);
                } else {
                    ChainPlan plan = createoddities$planForEdge(step.from, step.to, step.edge);
                    if (plan != null) {
                        blocks.addAll(plan.blocks);
                    }
                }
            }
        }

        // Any curve attached to a block being removed must also be detached.
        for (BlockPos pos : new ArrayList<>(blocks)) {
            if (level.getBlockEntity(pos) instanceof TrackBlockEntity be) {
                for (BezierConnection curve : be.getConnections().values()) {
                    createoddities$addCurve(curves, null, curve);
                }
            }
        }
        return new RemovalPlan(blocks, curves);
    }

    private static List<Side> createoddities$sides(ChainInfo info) {
        List<Side> sides = new ArrayList<>(2);
        int n = info.blocks.size();
        List<BlockPos> startSide = info.blocks.subList(0, info.index + 1);
        List<BlockPos> endSide = info.blocks.subList(info.index, n);
        sides.add(new Side(info.startNode, new ArrayList<>(startSide), startSide.size() * info.stepLength));
        sides.add(new Side(info.endNode, new ArrayList<>(endSide), endSide.size() * info.stepLength));
        return sides;
    }

    private static void createoddities$addCurve(Map<CurveKey, BezierConnection> curves,
                                                Set<BlockPos> blocks, BezierConnection curve) {
        curves.putIfAbsent(CurveKey.of(curve), curve);
        if (blocks != null) {
            blocks.add(curve.bePositions.getFirst());
            blocks.add(curve.bePositions.getSecond());
        }
    }

    private static PathResult createoddities$shortestPath(TrackGraph graph, TrackNode start, TrackNode target,
                                                           TrackEdge excludedA, TrackEdge excludedB) {
        if (start.equals(target)) {
            return new PathResult(List.of(), 0.0);
        }
        Map<TrackNode, Double> distance = new HashMap<>();
        Map<TrackNode, PathStep> previous = new HashMap<>();
        PriorityQueue<NodeDistance> queue = new PriorityQueue<>(Comparator.comparingDouble(NodeDistance::distance));
        distance.put(start, 0.0);
        queue.add(new NodeDistance(start, 0.0));
        while (!queue.isEmpty()) {
            NodeDistance current = queue.poll();
            if (current.distance > distance.getOrDefault(current.node, Double.MAX_VALUE)) {
                continue;
            }
            if (current.node.equals(target)) {
                break;
            }
            for (Map.Entry<TrackNode, TrackEdge> entry : graph.getConnectionsFrom(current.node).entrySet()) {
                TrackNode next = entry.getKey();
                TrackEdge edge = entry.getValue();
                if (edge == excludedA || edge == excludedB) {
                    continue;
                }
                double edgeWeight = createoddities$edgeWeight(current.node, next, edge);
                double nextDistance = current.distance + edgeWeight;
                if (nextDistance + 1.0E-6 < distance.getOrDefault(next, Double.MAX_VALUE)) {
                    distance.put(next, nextDistance);
                    previous.put(next, new PathStep(current.node, next, edge));
                    queue.add(new NodeDistance(next, nextDistance));
                }
            }
        }
        if (!distance.containsKey(target)) {
            return null;
        }
        List<PathStep> steps = new ArrayList<>();
        TrackNode cursor = target;
        while (!cursor.equals(start)) {
            PathStep step = previous.get(cursor);
            if (step == null) {
                return null;
            }
            steps.add(step);
            cursor = step.from;
        }
        Collections.reverse(steps);
        return new PathResult(steps, distance.get(target));
    }

    private static double createoddities$edgeWeight(TrackNode from, TrackNode to, TrackEdge edge) {
        BezierConnection turn = edge.getTurn();
        if (turn != null) {
            return Math.max(1.0, turn.getLength());
        }
        ChainPlan plan = createoddities$planForEdge(from, to, edge);
        return plan == null ? 1.0 : plan.step.length() * plan.blocks.size();
    }

    private static ChainPlan createoddities$planForEdge(TrackNode from, TrackNode to, TrackEdge edge) {
        Vec3 a = from.getLocation().getLocation();
        Vec3 b = to.getLocation().getLocation();
        return createoddities$planForEdge(a, b, edge.getTrackMaterial());
    }

    private static ChainPlan createoddities$planForEdge(Vec3 start, Vec3 end,
                                                         com.simibubi.create.content.trains.track.TrackMaterial material) {
        Vec3 direction = end.subtract(start);
        double length = direction.length();
        if (length < 1.0E-4) {
            return null;
        }
        Vec3 normalized = direction.scale(1.0 / length);
        Block block = material.getBlock();
        BlockState state;
        Vec3 step;
        if (block instanceof LongTrainTrackBlock) {
            state = block.defaultBlockState();
            if (state.hasProperty(TrackBlock.SHAPE)) {
                state = state.setValue(TrackBlock.SHAPE, TrackShape.PD);
            }
            if (state.hasProperty(TrackBlock.HAS_BE)) {
                state = state.setValue(TrackBlock.HAS_BE, false);
            }
            if (state.hasProperty(TrackBlock.WATERLOGGED)) {
                state = state.setValue(TrackBlock.WATERLOGGED, false);
            }
            Vec3 canonical = normalized.x < 0 || (normalized.x == 0 && normalized.z < 0)
                    ? normalized.scale(-1) : normalized;
            if (state.hasProperty(LongTrainTrackBlock.LONG_DIRECTION)) {
                state = state.setValue(LongTrainTrackBlock.LONG_DIRECTION,
                        LongTrainTrackBlock.directionIndex(canonical));
            }
            step = LongTrainTrackBlock.directionOf(state);
        } else if (block instanceof TrackBlock) {
            TrackShape shape = createoddities$shapeForDirection(normalized);
            if (shape == null) {
                return null;
            }
            state = block.defaultBlockState()
                    .setValue(TrackBlock.SHAPE, shape)
                    .setValue(TrackBlock.HAS_BE, false)
                    .setValue(TrackBlock.WATERLOGGED, false);
            List<Vec3> axes = shape.getAxes();
            if (axes.isEmpty()) {
                return null;
            }
            step = axes.get(0);
        } else {
            return null;
        }

        Vec3 a = start;
        Vec3 b = end;
        if (b.subtract(a).dot(step) < 0) {
            Vec3 swap = a;
            a = b;
            b = swap;
        }
        return new ChainPlan(createoddities$blocksBetween(a, b, step), step);
    }

    private static List<BlockPos> createoddities$blocksBetween(Vec3 a, Vec3 b, Vec3 step) {
        double length = a.distanceTo(b);
        int count = Math.max(1, (int) Math.round(length / step.length()));
        List<BlockPos> blocks = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            blocks.add(BlockPos.containing(a.add(step.scale(i + 0.5))));
        }
        return blocks;
    }

    private static TrackShape createoddities$shapeForDirection(Vec3 direction) {
        double ax = Math.abs(direction.x);
        double ay = Math.abs(direction.y);
        double az = Math.abs(direction.z);
        if (ay > 0.25) {
            if (ax > az) {
                return direction.x * direction.y > 0 ? TrackShape.AE : TrackShape.AW;
            }
            return direction.z * direction.y > 0 ? TrackShape.AS : TrackShape.AN;
        }
        if (ax < 0.15 && az > 0.15) {
            return TrackShape.ZO;
        }
        if (az < 0.15 && ax > 0.15) {
            return TrackShape.XO;
        }
        if (ax > 0.15 && az > 0.15
                && Math.abs(ax - az) < 0.35 * Math.max(ax, az)) {
            return direction.x * direction.z > 0 ? TrackShape.PD : TrackShape.ND;
        }
        return null;
    }

    private record Selection(ResourceKey<Level> dimension, BlockPos first, BlockPos second) {
    }

    private record ChainPlan(List<BlockPos> blocks, Vec3 step) {
    }

    private record ChainInfo(TrackGraph graph, TrackNode startNode, TrackNode endNode,
                             TrackEdge edge, List<BlockPos> blocks, int index, float stepLength) {
    }

    private record Side(TrackNode node, List<BlockPos> blocks, double weight) {
    }

    private record PathStep(TrackNode from, TrackNode to, TrackEdge edge) {
    }

    private record PathResult(List<PathStep> steps, double weight) {
    }

    private static final class Candidate {
        private final List<BlockPos> directBlocks;
        private final List<BlockPos> fromBlocks;
        private final List<BlockPos> toBlocks;
        private final PathResult path;
        private final double weight;

        private Candidate(List<BlockPos> directBlocks, List<BlockPos> fromBlocks,
                          List<BlockPos> toBlocks, PathResult path, double weight) {
            this.directBlocks = directBlocks;
            this.fromBlocks = fromBlocks;
            this.toBlocks = toBlocks;
            this.path = path;
            this.weight = weight;
        }

        private static Candidate direct(List<BlockPos> blocks, double weight) {
            return new Candidate(new ArrayList<>(blocks), List.of(), List.of(), null, weight);
        }

        private static Candidate path(List<BlockPos> from, List<BlockPos> to,
                                      PathResult path, double weight) {
            return new Candidate(null, from, to, path, weight);
        }

        private double weight() {
            return weight;
        }
    }

    private record RemovalPlan(Set<BlockPos> blocks, Map<CurveKey, BezierConnection> curves) {
    }

    private record CurveKey(long first, long second) {
        private static CurveKey of(BezierConnection curve) {
            long a = curve.bePositions.getFirst().asLong();
            long b = curve.bePositions.getSecond().asLong();
            return new CurveKey(Math.min(a, b), Math.max(a, b));
        }
    }

    private record NodeDistance(TrackNode node, double distance) {
    }
}
