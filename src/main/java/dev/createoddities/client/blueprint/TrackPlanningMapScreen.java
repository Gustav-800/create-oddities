package dev.createoddities.client.blueprint;

import com.simibubi.create.CreateClient;
import com.simibubi.create.content.trains.track.BezierConnection;
import dev.createoddities.blueprint.BlueprintClientState;
import dev.createoddities.blueprint.CreateCurvePlacement;
import dev.createoddities.blueprint.StationEntry;
import dev.createoddities.blueprint.TrackCurveGeometry;
import dev.createoddities.blueprint.TrackPlan;
import dev.createoddities.blueprint.TrackPlanRange;
import dev.createoddities.blueprint.TrackPlanningBlueprintData;
import dev.createoddities.network.BlueprintActionPayload;
import dev.createoddities.network.BlueprintPlanSavePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import org.lwjgl.glfw.GLFW;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Track Planning Blueprint map screen.
 *
 * <p>M2 adds the straight-line planning tool: 16 horizontal directions
 * (8 Create ordinary directions + 8 2:1 long-track directions), grid snapping
 * to block centres, horizontal Y locking, node height editing, undo/redo,
 * selection/deletion and server-validated plan saving with a local cost
 * estimate. Other planning tools arrive in later milestones.</p>
 */
public final class TrackPlanningMapScreen extends Screen {
    private static final int PANEL_WIDTH = 190;
    private static final int MAP_X = 8;
    private static final int MAP_Y = 28;
    private static final double MAX_SCALE = 16.0;
    // Compact plan-tab layout measured in GUI pixels. The vanilla GUI can be
    // as short as ~278 units (5x scale on a 1392px window); everything must fit
    // above the three fixed bottom buttons (height - 64).
    private static final int HEIGHT_ROW_Y = 46;
    private static final int STEP_ROW_Y = 66;
    private static final int INFO1_Y = 88;
    private static final int INFO2_Y = 99;
    private static final int COST_Y = 112;
    private static final int STATE_Y = 123;
    private static final int PLAN_ERR_Y = 134;
    private static final int MSG_Y = 148;

    private enum Tab { STATIONS, PLAN }

    private enum Tool { STRAIGHT, CURVE, RAMP, SELECT }

    private record PendingStart(double x, double y, double z, double lockX, double lockZ) {
        PendingStart(double x, double y, double z) {
            this(x, y, z, 0.0, 0.0);
        }
    }

    /**
     * A curve endpoint candidate. A non-zero axis means the point snapped to a
     * straight-track node (existing or planned) or a planned curve endpoint;
     * zero axis means a free block-centre point.
     */
    private record CurveSnap(double x, double y, double z, double axisX, double axisZ) {
    }

    private record CurveEndpointSnap(double x, double y, double z,
                                     double axisX, double axisZ, UUID nodeId) {
    }

    private record CurvePreview(CurveSnap end, double startY, double endY, double distance,
                                CreateCurvePlacement.Result placement, String error) {
    }

    private record Preview(double x, double y, double z, TrackPlan.SegmentGeometry geometry, String error) {
    }

    private record HoverPoint(double x, double y, double z, boolean valid, boolean snapped) {
    }

    private final UUID openedWithId;
    private UUID blueprintId;

    // Station tab + common widgets
    private EditBox searchBox;
    private Button surveyButton;
    private Button cleanButton;
    private Button closeButton;
    private Button tabStationsButton;
    private Button tabPlanButton;

    // Plan tab widgets
    private Button toolStraightButton;
    private Button toolCurveButton;
    private Button toolRampButton;
    private Button toolSelectButton;
    private EditBox heightBox;
    private Button heightMinus1Button;
    private Button heightMinus01Button;
    private Button heightPlus01Button;
    private Button heightPlus1Button;
    private Button heightApplyButton;
    private Button undoButton;
    private Button redoButton;
    private Button deleteButton;
    private Button saveButton;

    private String query = "";
    private int stationScroll;
    private final List<RowHit> rowHits = new ArrayList<>();
    private boolean panning;
    private int panButton;
    private boolean panMoved;
    private double panStartX;
    private double panStartY;

    private double viewCenterX;
    private double viewCenterZ;
    private double scale;
    private boolean viewInitialized;
    private double viewSide;
    private double viewRangeCenterX;
    private double viewRangeCenterZ;
    private boolean requestedInitial;
    private int statsRevision = -1;
    private double statsSide;
    private double statsCenterX;
    private double statsCenterZ;
    private int statsMin;
    private int statsMax;
    private boolean statsHasTerrain;

    // Planning draft state
    private Tab tab = Tab.STATIONS;
    private Tool tool = Tool.STRAIGHT;
    private TrackPlanningBlueprintData draft;
    private int basePlanRevision;
    private CompoundTag savedPlanTag = new CompoundTag();
    private boolean dirty;
    private boolean pendingSave;
    private final Deque<TrackPlan> undoStack = new ArrayDeque<>();
    private final Deque<TrackPlan> redoStack = new ArrayDeque<>();
    private UUID selectedNodeId;
    private UUID selectedSegmentId;
    private UUID selectedCurveId;
    private PendingStart pendingStart;
    private CurveSnap curveStart;
    /** E/Q rotations of a free second endpoint's axis relative to the first endpoint (default 0 = same). */
    private int curveEndTurn;
    private UUID draggingNodeId;
    private boolean dragUndoPushed;
    private String heightTargetKey = "";
    private long lastSeenResultTime;
    private boolean straightDragging;
    private double straightPressX;
    private double straightPressY;
    private ClientRailMapData railData = ClientRailMapData.empty();
    private int railVersion = Integer.MIN_VALUE;
    private Object railLevel;
    private String localMessageKey = "";
    private long localMessageUntil;

    private record RowHit(int x, int y, int w, int h, StationEntry station, boolean added) {
    }

    public TrackPlanningMapScreen(UUID blueprintId) {
        super(Component.translatable("screen.create_oddities.track_planning_blueprint"));
        this.openedWithId = blueprintId;
        this.blueprintId = blueprintId;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        int panelX = width - PANEL_WIDTH - 8;
        tabStationsButton = Button.builder(Component.translatable(
                        "screen.create_oddities.track_planning_blueprint.tab.stations"),
                        b -> {
                            tab = Tab.STATIONS;
                            pendingStart = null;
                            curveStart = null;
                            straightDragging = false;
                            panning = false;
                            refreshHeightTarget(true);
                        })
                .bounds(panelX, 4, 92, 16).build();
        tabPlanButton = Button.builder(Component.translatable(
                        "screen.create_oddities.track_planning_blueprint.tab.plan"),
                        b -> {
                            tab = Tab.PLAN;
                            straightDragging = false;
                            curveStart = null;
                            panning = false;
                            refreshHeightTarget(true);
                        })
                .bounds(panelX + 98, 4, 92, 16).build();
        addRenderableWidget(tabStationsButton);
        addRenderableWidget(tabPlanButton);

        searchBox = new EditBox(font, panelX, MAP_Y, PANEL_WIDTH, 16,
                Component.translatable("screen.create_oddities.track_planning_blueprint.search"));
        searchBox.setMaxLength(64);
        searchBox.setHint(Component.translatable("screen.create_oddities.track_planning_blueprint.search"));
        searchBox.setResponder(text -> {
            query = text == null ? "" : text;
            stationScroll = 0;
        });
        addRenderableWidget(searchBox);

        surveyButton = Button.builder(
                        Component.translatable("screen.create_oddities.track_planning_blueprint.survey.start"),
                        button -> sendAction(BlueprintActionPayload.TOGGLE_SURVEY))
                .bounds(panelX, height - 64, PANEL_WIDTH, 18).build();
        cleanButton = Button.builder(
                        Component.translatable("screen.create_oddities.track_planning_blueprint.cleanup"),
                        button -> sendAction(BlueprintActionPayload.CLEAN_OUTSIDE))
                .bounds(panelX, height - 44, PANEL_WIDTH, 18).build();
        closeButton = Button.builder(
                        Component.translatable("screen.create_oddities.track_planning_blueprint.close"),
                        button -> onClose())
                .bounds(panelX, height - 24, PANEL_WIDTH, 18).build();
        addRenderableWidget(surveyButton);
        addRenderableWidget(cleanButton);
        addRenderableWidget(closeButton);

        // Plan tab widgets
        toolStraightButton = Button.builder(Component.empty(), b -> {
                    tool = Tool.STRAIGHT;
                    pendingStart = null;
                    curveStart = null;
                    straightDragging = false;
                    draggingNodeId = null;
                    refreshHeightTarget(true);
                })
                .bounds(panelX, 24, 28, 16).build();
        toolCurveButton = Button.builder(Component.empty(), b -> {
                    tool = Tool.CURVE;
                    pendingStart = null;
                    curveStart = null;
                    straightDragging = false;
                    draggingNodeId = null;
                    refreshHeightTarget(true);
                })
                .bounds(panelX + 30, 24, 28, 16).build();
        toolRampButton = Button.builder(Component.empty(), b -> {
                    tool = Tool.RAMP;
                    pendingStart = null;
                    curveStart = null;
                    straightDragging = false;
                    draggingNodeId = null;
                    refreshHeightTarget(true);
                })
                .bounds(panelX + 60, 24, 28, 16).build();
        toolSelectButton = Button.builder(Component.empty(), b -> {
                    tool = Tool.SELECT;
                    pendingStart = null;
                    curveStart = null;
                    straightDragging = false;
                    draggingNodeId = null;
                    refreshHeightTarget(true);
                })
                .bounds(panelX + 90, 24, 28, 16).build();
        undoButton = Button.builder(Component.empty(), b -> undo())
                .bounds(panelX + 120, 24, 33, 16).build();
        redoButton = Button.builder(Component.empty(), b -> redo())
                .bounds(panelX + 155, 24, 33, 16).build();
        addRenderableWidget(toolStraightButton);
        addRenderableWidget(toolCurveButton);
        addRenderableWidget(toolRampButton);
        addRenderableWidget(toolSelectButton);
        addRenderableWidget(undoButton);
        addRenderableWidget(redoButton);

        heightBox = new EditBox(font, panelX + 60, HEIGHT_ROW_Y, 56, 16,
                Component.translatable("screen.create_oddities.track_planning_blueprint.height.label"));
        heightBox.setMaxLength(12);
        addRenderableWidget(heightBox);
        heightApplyButton = Button.builder(Component.empty(), b -> applyHeightFromBox())
                .bounds(panelX + 120, HEIGHT_ROW_Y, 68, 16).build();
        heightMinus1Button = Button.builder(Component.literal("-1"), b -> stepHeight(-1.0))
                .bounds(panelX, STEP_ROW_Y, 44, 16).build();
        heightMinus01Button = Button.builder(Component.literal("-0.1"), b -> stepHeight(-0.1))
                .bounds(panelX + 48, STEP_ROW_Y, 44, 16).build();
        heightPlus01Button = Button.builder(Component.literal("+0.1"), b -> stepHeight(0.1))
                .bounds(panelX + 96, STEP_ROW_Y, 44, 16).build();
        heightPlus1Button = Button.builder(Component.literal("+1"), b -> stepHeight(1.0))
                .bounds(panelX + 144, STEP_ROW_Y, 44, 16).build();
        addRenderableWidget(heightApplyButton);
        addRenderableWidget(heightMinus1Button);
        addRenderableWidget(heightMinus01Button);
        addRenderableWidget(heightPlus01Button);
        addRenderableWidget(heightPlus1Button);

        int actionY = height - 88;
        deleteButton = Button.builder(Component.empty(), b -> deleteSelected())
                .bounds(panelX, actionY, 92, 16).build();
        saveButton = Button.builder(Component.empty(), b -> savePlan())
                .bounds(panelX + 98, actionY, 92, 16).build();
        addRenderableWidget(deleteButton);
        addRenderableWidget(saveButton);

        if (blueprintId != null && !requestedInitial) {
            requestedInitial = true;
            sendAction(BlueprintActionPayload.REQUEST_SYNC);
            sendAction(BlueprintActionPayload.REQUEST_STATIONS);
        }
        updateButtons(visibleData());
    }

    @Override
    public void tick() {
        if (blueprintId == null) {
            TrackPlanningBlueprintData data = BlueprintClientState.data();
            if (data != null && data.id != null) {
                blueprintId = data.id;
                if (!requestedInitial) {
                    requestedInitial = true;
                    sendAction(BlueprintActionPayload.REQUEST_SYNC);
                    sendAction(BlueprintActionPayload.REQUEST_STATIONS);
                }
            }
        }
        TrackPlanningBlueprintData data = visibleData();
        if (data != null) {
            syncDraftFromServer(data);
        }
        Minecraft minecraft = Minecraft.getInstance();
        int version = CreateClient.RAILWAYS == null ? -1 : CreateClient.RAILWAYS.version;
        if (minecraft.level != railLevel || version != railVersion) {
            railLevel = minecraft.level;
            railVersion = version;
            railData = ClientRailMapData.capture(minecraft.level);
        }
        long resultTime = BlueprintClientState.lastPlanMessageTime();
        if (resultTime > lastSeenResultTime) {
            lastSeenResultTime = resultTime;
            pendingSave = false;
            if (!BlueprintClientState.lastPlanSaveSuccess()
                    && BlueprintClientState.lastPlanMessageKey().endsWith("err.stale")) {
                sendAction(BlueprintActionPayload.REQUEST_SYNC);
            }
        }
        refreshHeightTarget(false);
        updateButtons(data);
    }

    private TrackPlanningBlueprintData visibleData() {
        TrackPlanningBlueprintData data = BlueprintClientState.data();
        if (data == null) {
            return null;
        }
        if (blueprintId == null) {
            return data;
        }
        return (data.id != null && blueprintId.equals(data.id)) ? data : null;
    }

    private void sendAction(int action) {
        sendAction(action, "");
    }

    private void sendAction(int action, String argument) {
        if (blueprintId == null) {
            return;
        }
        try {
            PacketDistributor.sendToServer(new BlueprintActionPayload(blueprintId, action,
                    argument == null ? "" : argument));
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------------------------------
    // Draft synchronisation / undo / validation helpers
    // ------------------------------------------------------------------

    private void syncDraftFromServer(TrackPlanningBlueprintData data) {
        if (data == null || blueprintId == null || data.id == null || !blueprintId.equals(data.id)) {
            return;
        }
        if (draft == null) {
            draft = data.copy();
            basePlanRevision = data.planRevision;
            savedPlanTag = draft.plan.toTag().copy();
            dirty = false;
            pendingSave = false;
            undoStack.clear();
            redoStack.clear();
            selectedNodeId = null;
            selectedSegmentId = null;
            pendingStart = null;
            straightDragging = false;
            heightTargetKey = "";
            return;
        }
        if (data.planRevision != basePlanRevision) {
            boolean wasDirty = dirty;
            boolean ownSave = pendingSave;
            draft = data.copy();
            basePlanRevision = data.planRevision;
            savedPlanTag = draft.plan.toTag().copy();
            dirty = false;
            pendingSave = false;
            undoStack.clear();
            redoStack.clear();
            selectedNodeId = null;
            selectedSegmentId = null;
            pendingStart = null;
            straightDragging = false;
            draggingNodeId = null;
            heightTargetKey = "";
            if (wasDirty && !ownSave) {
                localMessage(TrackPlan.errorKey("stale"));
            }
            return;
        }
        // Same plan: only copy world-derived data when the server sent a new revision.
        if (draft.revision == data.revision && draft.surveying == data.surveying) {
            return;
        }
        // Keep the local draft plan and update world-derived data.
        draft.revision = data.revision;
        draft.surveying = data.surveying;
        draft.terrain.clear();
        for (var entry : data.terrain.entrySet()) {
            draft.terrain.put(entry.getKey(), entry.getValue().clone());
        }
        draft.stations.clear();
        draft.stations.addAll(data.stations);
    }

    private void markDirty() {
        dirty = draft != null && !draft.plan.toTag().equals(savedPlanTag);
    }

    private void pushUndo() {
        if (draft == null) {
            return;
        }
        undoStack.push(draft.plan.copy());
        while (undoStack.size() > 100) {
            undoStack.removeLast();
        }
        redoStack.clear();
    }

    private void undo() {
        if (draft == null || undoStack.isEmpty()) {
            return;
        }
        redoStack.push(draft.plan.copy());
        draft.plan.replaceWith(undoStack.pop());
        clearTransientSelection();
        markDirty();
        refreshHeightTarget(true);
    }

    private void redo() {
        if (draft == null || redoStack.isEmpty()) {
            return;
        }
        undoStack.push(draft.plan.copy());
        draft.plan.replaceWith(redoStack.pop());
        clearTransientSelection();
        markDirty();
        refreshHeightTarget(true);
    }

    private void clearTransientSelection() {
        selectedNodeId = null;
        selectedSegmentId = null;
        selectedCurveId = null;
        pendingStart = null;
        curveStart = null;
        curveEndTurn = 0;
        straightDragging = false;
        draggingNodeId = null;
    }

    private void localMessage(String key) {
        localMessageKey = key == null ? "" : key;
        localMessageUntil = System.currentTimeMillis() + 5000L;
    }

    /** Returns a translation key for a validation error, or null when valid. */
    private String validateDraftPlan() {
        if (draft == null) {
            return TrackPlan.errorKey("invalid");
        }
        String token = draft.plan.firstErrorToken();
        if (token != null) {
            return TrackPlan.errorKey(token);
        }
        TrackPlanRange range = draft.range();
        if (range == null) {
            return "message.create_oddities.track_planning_blueprint.need_station";
        }
        for (TrackPlan.PlanNode node : draft.plan.nodes) {
            if (!range.contains(node.x, node.z)
                    || !isSurveyed((int) Math.floor(node.x), (int) Math.floor(node.z))) {
                return TrackPlan.errorKey("unsurveyed");
            }
        }
        for (TrackPlan.PlanSegment segment : draft.plan.segments) {
            TrackPlan.SegmentGeometry geometry = draft.plan.analyze(segment);
            if (!geometry.valid()) {
                return TrackPlan.errorKey(geometry.error());
            }
            TrackPlan.PlanNode from = draft.plan.findNode(segment.from);
            for (int[] block : TrackPlan.blockPositions(from, geometry)) {
                int bx = block[0];
                int bz = block[1];
                if (!range.contains(bx + 0.5, bz + 0.5) || !isSurveyed(bx, bz)) {
                    return TrackPlan.errorKey("unsurveyed");
                }
            }
        }
        for (TrackPlan.PlanCurve curve : draft.plan.curves) {
            TrackPlan.PlanNode from = draft.plan.findNode(curve.from);
            TrackPlan.PlanNode to = draft.plan.findNode(curve.to);
            TrackCurveGeometry.Info info = TrackCurveGeometry.analyze(curve, from, to);
            if (!info.valid()) {
                return TrackPlan.errorKey(info.error());
            }
            try {
                for (Vec3 point : TrackCurveGeometry.polyline(
                        TrackCurveGeometry.connection(curve, from, to),
                        from == null ? null : new Vec3(from.x, from.y, from.z),
                        to == null ? null : new Vec3(to.x, to.y, to.z))) {
                    int bx = (int) Math.floor(point.x);
                    int bz = (int) Math.floor(point.z);
                    if (!range.contains(point.x, point.z) || !isSurveyed(bx, bz)) {
                        return TrackPlan.errorKey("unsurveyed");
                    }
                }
            } catch (Throwable throwable) {
                return TrackPlan.errorKey("curve_invalid");
            }
        }
        return null;
    }

    private boolean isSurveyed(int blockX, int blockZ) {
        if (draft == null) {
            return false;
        }
        return draft.terrain.containsKey(ChunkPos.asLong(blockX >> 4, blockZ >> 4));
    }

    private Double terrainY(int blockX, int blockZ) {
        if (draft == null) {
            return null;
        }
        int[] heights = draft.terrain.get(ChunkPos.asLong(blockX >> 4, blockZ >> 4));
        if (heights == null) {
            return null;
        }
        int localX = Math.floorMod(blockX, 16);
        int localZ = Math.floorMod(blockZ, 16);
        return heights[(localX / 4) * 4 + (localZ / 4)] + 1.0;
    }

    private void savePlan() {
        if (draft == null || blueprintId == null || pendingSave) {
            return;
        }
        String errorKey = validateDraftPlan();
        if (errorKey != null) {
            localMessage(errorKey);
            return;
        }
        pendingSave = true;
        CompoundTag planTag = draft.plan.toTag();
        try {
            PacketDistributor.sendToServer(new BlueprintPlanSavePayload(blueprintId, basePlanRevision, planTag));
        } catch (Throwable throwable) {
            pendingSave = false;
            localMessage(TrackPlan.errorKey("invalid"));
        }
    }

    private void deleteSelected() {
        if (draft == null) {
            return;
        }
        boolean changed = false;
        if (selectedNodeId != null) {
            pushUndo();
            draft.plan.removeNode(selectedNodeId);
            draft.plan.pruneOrphanNodes();
            changed = true;
        } else if (selectedSegmentId != null) {
            pushUndo();
            draft.plan.removeSegment(selectedSegmentId);
            draft.plan.pruneOrphanNodes();
            changed = true;
        } else if (selectedCurveId != null) {
            pushUndo();
            draft.plan.removeCurve(selectedCurveId);
            draft.plan.pruneOrphanNodes();
            changed = true;
        }
        if (changed) {
            selectedNodeId = null;
            selectedSegmentId = null;
            selectedCurveId = null;
            pendingStart = null;
            curveStart = null;
            markDirty();
            refreshHeightTarget(true);
        }
    }

    // ------------------------------------------------------------------
    // Height editing
    // ------------------------------------------------------------------

    private TrackPlan.PlanNode selectedNode() {
        if (draft == null || selectedNodeId == null) {
            return null;
        }
        return draft.plan.findNode(selectedNodeId);
    }

    private TrackPlan.PlanNode heightTargetNode() {
        if (selectedNodeId != null) {
            return selectedNode();
        }
        if (selectedSegmentId != null && draft != null) {
            TrackPlan.PlanSegment segment = draft.plan.findSegment(selectedSegmentId);
            if (segment != null) {
                return draft.plan.findNode(segment.from);
            }
        }
        return null;
    }

    private String currentHeightTargetKey() {
        if (tool == Tool.RAMP && curveStart != null) {
            return "r:" + curveStart.x() + ":" + curveStart.y() + ":" + curveStart.z();
        }
        if (pendingStart != null) {
            return "p:" + pendingStart.x + ":" + pendingStart.y + ":" + pendingStart.z;
        }
        if (selectedNodeId != null) {
            return "n:" + selectedNodeId;
        }
        if (selectedSegmentId != null) {
            return "s:" + selectedSegmentId;
        }
        return "";
    }

    private Double currentHeightValue() {
        if (tool == Tool.RAMP && curveStart != null) {
            return curveStart.y();
        }
        if (pendingStart != null) {
            return pendingStart.y;
        }
        TrackPlan.PlanNode node = heightTargetNode();
        return node == null ? null : node.y;
    }

    private void refreshHeightTarget(boolean force) {
        if (heightBox == null) {
            return;
        }
        String key = currentHeightTargetKey();
        if (!force && key.equals(heightTargetKey)) {
            return;
        }
        heightTargetKey = key;
        Double y = currentHeightValue();
        heightBox.setValue(y == null ? "" : formatY(y));
    }

    private static String formatY(double y) {
        String text = String.format(Locale.ROOT, "%.2f", y);
        if (text.contains(".")) {
            text = text.replaceAll("0+$", "").replaceAll("\\.$", "");
        }
        return text;
    }

    private void applyHeightFromBox() {
        if (draft == null || heightBox == null) {
            return;
        }
        double value;
        try {
            value = Double.parseDouble(heightBox.getValue().trim());
        } catch (NumberFormatException exception) {
            localMessage(TrackPlan.errorKey("height"));
            refreshHeightTarget(true);
            return;
        }
        applyHeightValue(value);
    }

    private void stepHeight(double delta) {
        Double current = currentHeightValue();
        if (current == null) {
            localMessage("screen.create_oddities.track_planning_blueprint.height.no_target");
            return;
        }
        applyHeightValue(current + delta);
    }

    private void applyHeightValue(double value) {
        if (draft == null) {
            return;
        }
        if (!Double.isFinite(value) || value < -2048.0 || value > 4096.0) {
            localMessage(TrackPlan.errorKey("height"));
            refreshHeightTarget(true);
            return;
        }
        if (pendingStart != null) {
            pendingStart = new PendingStart(pendingStart.x, value, pendingStart.z,
                    pendingStart.lockX(), pendingStart.lockZ());
            refreshHeightTarget(true);
            return;
        }
        if (tool == Tool.RAMP && curveStart != null) {
            curveStart = new CurveSnap(curveStart.x(), value, curveStart.z(),
                    curveStart.axisX(), curveStart.axisZ());
            refreshHeightTarget(true);
            return;
        }
        TrackPlan.PlanNode target = heightTargetNode();
        if (target == null) {
            localMessage("screen.create_oddities.track_planning_blueprint.height.no_target");
            return;
        }
        pushUndo();
        setHeightPropagating(target.id, value);
        markDirty();
        refreshHeightTarget(true);
    }

    /**
     * Sets one node's Y and propagates it through all currently horizontal
     * straight segments connected to it (straight segments are locked to one
     * shared Y). A segment that was already non-horizontal is left invalid.
     */
    private void setHeightPropagating(UUID startId, double newY) {
        if (draft == null) {
            return;
        }
        TrackPlan.PlanNode start = draft.plan.findNode(startId);
        if (start == null) {
            return;
        }
        double oldY = start.y;
        start.y = newY;
        Deque<UUID> queue = new ArrayDeque<>();
        HashSet<UUID> visited = new HashSet<>();
        queue.add(startId);
        visited.add(startId);
        while (!queue.isEmpty()) {
            UUID current = queue.poll();
            for (TrackPlan.PlanSegment segment : draft.plan.segments) {
                UUID otherId;
                if (current.equals(segment.from)) {
                    otherId = segment.to;
                } else if (current.equals(segment.to)) {
                    otherId = segment.from;
                } else {
                    continue;
                }
                if (!visited.add(otherId)) {
                    continue;
                }
                TrackPlan.PlanNode other = draft.plan.findNode(otherId);
                if (other != null && Math.abs(other.y - oldY) < 1.0E-6) {
                    other.y = newY;
                    queue.add(otherId);
                }
            }
            for (TrackPlan.PlanCurve curve : draft.plan.curves) {
                UUID otherId;
                if (current.equals(curve.from)) {
                    otherId = curve.to;
                } else if (current.equals(curve.to)) {
                    otherId = curve.from;
                } else {
                    continue;
                }
                if (!visited.add(otherId)) {
                    continue;
                }
                TrackPlan.PlanNode other = draft.plan.findNode(otherId);
                if (other != null && Math.abs(other.y - oldY) < 1.0E-6) {
                    other.y = newY;
                    queue.add(otherId);
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // Map geometry / planning interaction helpers
    // ------------------------------------------------------------------

    private int mapSize() {
        int panelX = width - PANEL_WIDTH - 8;
        return Math.max(80, Math.min(panelX - 16 - 72, height - 56));
    }

    private double worldXAt(double screenX, int mapSize) {
        return viewCenterX + (screenX - (MAP_X + mapSize / 2.0)) / scale;
    }

    private double worldZAt(double screenY, int mapSize) {
        return viewCenterZ + (screenY - (MAP_Y + mapSize / 2.0)) / scale;
    }

    private double toScreenX(double worldX, int mapSize) {
        return MAP_X + mapSize / 2.0 + (worldX - viewCenterX) * scale;
    }

    private double toScreenZ(double worldZ, int mapSize) {
        return MAP_Y + mapSize / 2.0 + (worldZ - viewCenterZ) * scale;
    }

    private boolean insideMap(double mouseX, double mouseY) {
        int size = mapSize();
        return mouseX >= MAP_X && mouseX < MAP_X + size && mouseY >= MAP_Y && mouseY < MAP_Y + size;
    }

    private void clampView(TrackPlanRange range, int mapSize, double usedScale) {
        double half = mapSize / (2.0 * Math.max(1.0E-9, usedScale));
        if (range.side() <= 2.0 * half) {
            viewCenterX = range.centerX();
            viewCenterZ = range.centerZ();
        } else {
            viewCenterX = Mth.clamp(viewCenterX, range.minX() + half, range.maxX() - half);
            viewCenterZ = Mth.clamp(viewCenterZ, range.minZ() + half, range.maxZ() - half);
        }
    }

    private void updateView(TrackPlanRange range, int mapSize) {
        double minScale = mapSize / range.side();
        if (!viewInitialized || viewSide != range.side() || viewRangeCenterX != range.centerX()
                || viewRangeCenterZ != range.centerZ()) {
            viewInitialized = true;
            viewSide = range.side();
            viewRangeCenterX = range.centerX();
            viewRangeCenterZ = range.centerZ();
            viewCenterX = range.centerX();
            viewCenterZ = range.centerZ();
            scale = minScale;
        }
        double maxScale = Math.max(MAX_SCALE, minScale);
        scale = Mth.clamp(scale, minScale, maxScale);
        clampView(range, mapSize, scale);
    }

    private static int elevationColor(int height, int minHeight, int maxHeight) {
        double t = maxHeight > minHeight ? (height - minHeight) / (double) (maxHeight - minHeight) : 0.5;
        t = Mth.clamp(t, 0.0, 1.0);
        t = Math.round(t * 24.0) / 24.0;
        double r;
        double g;
        double b;
        if (t < 0.5) {
            double f = t / 0.5;
            r = 18 + (52 - 18) * f;
            g = 32 + (118 - 32) * f;
            b = 58 + (160 - 58) * f;
        } else {
            double f = (t - 0.5) / 0.5;
            r = 52 + (214 - 52) * f;
            g = 118 + (238 - 118) * f;
            b = 160 + (240 - 160) * f;
        }
        return 0xFF000000 | ((int) r << 16) | ((int) g << 8) | (int) b;
    }

    private void updateStats(TrackPlanningBlueprintData data, TrackPlanRange range) {
        if (statsRevision == data.revision && statsSide == range.side()
                && statsCenterX == range.centerX() && statsCenterZ == range.centerZ()) {
            return;
        }
        statsRevision = data.revision;
        statsSide = range.side();
        statsCenterX = range.centerX();
        statsCenterZ = range.centerZ();
        int[] heights = new int[data.terrain.size() * TrackPlanningBlueprintData.SAMPLES_PER_CHUNK];
        int count = 0;
        for (var entry : data.terrain.entrySet()) {
            long key = entry.getKey();
            if (!range.intersectsChunk(ChunkPos.getX(key), ChunkPos.getZ(key))) {
                continue;
            }
            int[] chunkHeights = entry.getValue();
            int chunkX = ChunkPos.getX(key);
            int chunkZ = ChunkPos.getZ(key);
            for (int sx = 0; sx < 4; sx++) {
                for (int sz = 0; sz < 4; sz++) {
                    if (!range.contains(chunkX * 16.0 + sx * 4.0 + 2.0, chunkZ * 16.0 + sz * 4.0 + 2.0)) {
                        continue;
                    }
                    if (count < heights.length) {
                        heights[count++] = chunkHeights[sx * 4 + sz];
                    }
                }
            }
        }
        if (count == 0) {
            statsHasTerrain = false;
            statsMin = 0;
            statsMax = 0;
            return;
        }
        java.util.Arrays.sort(heights, 0, count);
        statsMin = heights[(int) ((count - 1) * 0.05)];
        statsMax = heights[(int) ((count - 1) * 0.95)];
        if (statsMax - statsMin < 6) {
            statsMin -= 3;
            statsMax += 3;
        }
        statsHasTerrain = true;
    }

    private boolean blockInDraftRange(int blockX, int blockZ) {
        TrackPlanRange range = draft == null ? null : draft.range();
        return range != null && range.contains(blockX + 0.5, blockZ + 0.5) && isSurveyed(blockX, blockZ);
    }

    private UUID findNodeAt(double mouseX, double mouseY) {
        if (draft == null) {
            return null;
        }
        int mapSize = mapSize();
        UUID best = null;
        double bestDistance = 64.0; // 8 px radius
        for (TrackPlan.PlanNode node : draft.plan.nodes) {
            if (!insideMap(toScreenX(node.x, mapSize), toScreenZ(node.z, mapSize))) {
                continue;
            }
            double dx = toScreenX(node.x, mapSize) - mouseX;
            double dz = toScreenZ(node.z, mapSize) - mouseY;
            double distance = dx * dx + dz * dz;
            if (distance <= bestDistance) {
                bestDistance = distance;
                best = node.id;
            }
        }
        return best;
    }

    private static double pointSegmentDistanceSq(double px, double py, double ax, double ay,
                                                 double bx, double by) {
        double dx = bx - ax;
        double dy = by - ay;
        double lengthSq = dx * dx + dy * dy;
        if (lengthSq < 1.0E-9) {
            double ex = px - ax;
            double ey = py - ay;
            return ex * ex + ey * ey;
        }
        double t = ((px - ax) * dx + (py - ay) * dy) / lengthSq;
        t = Math.max(0.0, Math.min(1.0, t));
        double cx = ax + t * dx;
        double cy = ay + t * dy;
        double ex = px - cx;
        double ey = py - cy;
        return ex * ex + ey * ey;
    }

    private UUID findSegmentAt(double mouseX, double mouseY) {
        if (draft == null) {
            return null;
        }
        int mapSize = mapSize();
        UUID best = null;
        double bestDistance = 36.0; // 6 px radius
        for (TrackPlan.PlanSegment segment : draft.plan.segments) {
            TrackPlan.PlanNode a = draft.plan.findNode(segment.from);
            TrackPlan.PlanNode b = draft.plan.findNode(segment.to);
            if (a == null || b == null) {
                continue;
            }
            double ax = toScreenX(a.x, mapSize);
            double az = toScreenZ(a.z, mapSize);
            double bx = toScreenX(b.x, mapSize);
            double bz = toScreenZ(b.z, mapSize);
            double distance = pointSegmentDistanceSq(mouseX, mouseY, ax, az, bx, bz);
            if (distance <= bestDistance) {
                bestDistance = distance;
                best = segment.id;
            }
        }
        return best;
    }

    /**
     * The straight tool's persistent cursor point: free snapped to the nearest
     * block-centre grid, but if near a planned curve endpoint it snaps to that
     * endpoint (whose tangent then locks the straight line direction).
     */
    private HoverPoint computeHoverPoint(double mouseX, double mouseY) {
        if (draft == null || draft.range() == null || !insideMap(mouseX, mouseY)) {
            return null;
        }
        CurveEndpointSnap curveEnd = findCurveEndpointSnapAt(mouseX, mouseY);
        if (curveEnd != null) {
            boolean valid = draft.range().contains(curveEnd.x(), curveEnd.z())
                    && blockInDraftRange((int) Math.floor(curveEnd.x()), (int) Math.floor(curveEnd.z()));
            return new HoverPoint(curveEnd.x(), curveEnd.y(), curveEnd.z(), valid, true);
        }
        int mapSize = mapSize();
        double wx = worldXAt(mouseX, mapSize);
        double wz = worldZAt(mouseY, mapSize);
        double cx = Math.floor(wx) + 0.5;
        double cz = Math.floor(wz) + 0.5;
        int bx = (int) Math.floor(cx);
        int bz = (int) Math.floor(cz);
        Double y = terrainY(bx, bz);
        boolean valid = blockInDraftRange(bx, bz) && y != null;
        return new HoverPoint(cx, y == null ? 0.0 : y, cz, valid, false);
    }

    private PendingStart snapStartAt(double mouseX, double mouseY) {
        HoverPoint hover = computeHoverPoint(mouseX, mouseY);
        if (hover == null || !hover.valid()) {
            localMessage(TrackPlan.errorKey("unsurveyed"));
            return null;
        }
        CurveEndpointSnap curveEnd = findCurveEndpointSnapAt(mouseX, mouseY);
        if (curveEnd != null) {
            return new PendingStart(curveEnd.x(), curveEnd.y(), curveEnd.z(),
                    curveEnd.axisX(), curveEnd.axisZ());
        }
        return new PendingStart(hover.x(), hover.y(), hover.z());
    }

    private static boolean parallelAxes(double a1x, double a1z, double a2x, double a2z) {
        double l1 = Math.hypot(a1x, a1z);
        double l2 = Math.hypot(a2x, a2z);
        if (l1 < 1.0E-9 || l2 < 1.0E-9) {
            return true;
        }
        return Math.abs((a1x * a2z - a1z * a2x) / (l1 * l2)) < 1.0E-4;
    }

    private static TrackPlan.Direction lockedDirection(double axisX, double axisZ, double dx, double dz) {
        double len = Math.hypot(axisX, axisZ);
        if (len < 1.0E-9) {
            return null;
        }
        double ax = axisX / len;
        double az = axisZ / len;
        TrackPlan.Direction best = null;
        double bestProjection = -Double.MAX_VALUE;
        for (TrackPlan.Direction candidate : TrackPlan.DIRECTIONS) {
            double cLen = candidate.stepLength();
            double ux = candidate.stepX() / cLen;
            double uz = candidate.stepZ() / cLen;
            if (Math.abs(ux * ax + uz * az) < 1.0 - 1.0E-4) {
                continue;
            }
            double projection = ux * dx + uz * dz;
            if (projection > bestProjection) {
                bestProjection = projection;
                best = candidate;
            }
        }
        return best;
    }

    /**
     * Straight-tool preview. Free positions auto-snap to the nearest of the 16
     * directions. If the start (or the target) snaps to a planned curve
     * endpoint, the direction is locked parallel to that endpoint's tangent;
     * if both ends are curve endpoints their tangents must be parallel.
     */
    private Preview computePreview(double mouseX, double mouseY) {
        if (draft == null || pendingStart == null) {
            return null;
        }
        int mapSize = mapSize();
        double rawX = worldXAt(mouseX, mapSize);
        double rawZ = worldZAt(mouseY, mapSize);
        CurveEndpointSnap targetSnap = findCurveEndpointSnapAt(mouseX, mouseY);
        double targetX = targetSnap != null ? targetSnap.x() : rawX;
        double targetZ = targetSnap != null ? targetSnap.z() : rawZ;
        double dx = targetX - pendingStart.x;
        double dz = targetZ - pendingStart.z;
        boolean startLocked = Math.hypot(pendingStart.lockX(), pendingStart.lockZ()) > 1.0E-9;
        String lockedError = null;
        TrackPlan.Direction direction = null;
        if (startLocked || targetSnap != null) {
            double ax = startLocked ? pendingStart.lockX() : targetSnap.axisX();
            double az = startLocked ? pendingStart.lockZ() : targetSnap.axisZ();
            if (startLocked && targetSnap != null
                    && !parallelAxes(ax, az, targetSnap.axisX(), targetSnap.axisZ())) {
                lockedError = "direction_locked";
            } else {
                direction = lockedDirection(ax, az, dx, dz);
                if (direction == null) {
                    lockedError = "direction_locked";
                }
            }
        }
        double ex;
        double ez;
        if (lockedError == null && direction != null) {
            double squared = (double) direction.stepX() * direction.stepX()
                    + (double) direction.stepZ() * direction.stepZ();
            double projection = (dx * direction.stepX() + dz * direction.stepZ()) / squared;
            int steps = (int) Math.round(projection);
            if (steps < 0) {
                steps = 0;
            }
            ex = pendingStart.x + direction.stepX() * steps;
            ez = pendingStart.z + direction.stepZ() * steps;
            if (targetSnap != null && (Math.abs(ex - targetX) > 1.0E-6 || Math.abs(ez - targetZ) > 1.0E-6)) {
                lockedError = "direction_locked";
            }
        } else if (lockedError == null) {
            double horizontalLength = Math.hypot(dx, dz);
            if (horizontalLength < 1.0E-9) {
                TrackPlan.SegmentGeometry zero = TrackPlan.analyzePoints(
                        pendingStart.x, pendingStart.y, pendingStart.z,
                        pendingStart.x, pendingStart.y, pendingStart.z);
                return new Preview(pendingStart.x, pendingStart.y, pendingStart.z, zero, zero.error());
            }
            double bestDot = -Double.MAX_VALUE;
            for (int i = 0; i < TrackPlan.DIRECTIONS.size(); i++) {
                TrackPlan.Direction candidate = TrackPlan.DIRECTIONS.get(i);
                double dot = (dx * candidate.stepX() + dz * candidate.stepZ())
                        / (horizontalLength * candidate.stepLength());
                if (dot > bestDot) {
                    bestDot = dot;
                    direction = candidate;
                }
            }
            double squared = (double) direction.stepX() * direction.stepX()
                    + (double) direction.stepZ() * direction.stepZ();
            double projection = (dx * direction.stepX() + dz * direction.stepZ()) / squared;
            int steps = (int) Math.round(projection);
            if (steps < 0) {
                steps = 0;
            }
            ex = pendingStart.x + direction.stepX() * steps;
            ez = pendingStart.z + direction.stepZ() * steps;
        } else {
            ex = targetX;
            ez = targetZ;
        }
        double ey = pendingStart.y;
        TrackPlan.SegmentGeometry geometry = TrackPlan.analyzePoints(
                pendingStart.x, pendingStart.y, pendingStart.z, ex, ey, ez);
        String error = lockedError != null ? lockedError : (geometry.valid() ? null : geometry.error());
        if (error == null) {
            error = validateNewSegment(pendingStart.x, pendingStart.y, pendingStart.z, ex, ey, ez, geometry);
        }
        return new Preview(ex, ey, ez, geometry, error);
    }

    private String validateNewSegment(double ax, double ay, double az, double bx, double by, double bz,
                                      TrackPlan.SegmentGeometry geometry) {
        if (!geometry.valid()) {
            return geometry.error();
        }
        if (!blockInDraftRange((int) Math.floor(ax), (int) Math.floor(az))
                || !blockInDraftRange((int) Math.floor(bx), (int) Math.floor(bz))) {
            return "unsurveyed";
        }
        TrackPlan.PlanNode from = new TrackPlan.PlanNode(UUID.randomUUID(), ax, ay, az);
        for (int[] block : TrackPlan.blockPositions(from, geometry)) {
            if (!blockInDraftRange(block[0], block[1])) {
                return "unsurveyed";
            }
        }
        return null;
    }

    private UUID findPlanNodeIdAt(double x, double y, double z) {
        if (draft == null) {
            return null;
        }
        for (TrackPlan.PlanNode node : draft.plan.nodes) {
            if (Math.abs(node.x - x) < 1.0E-6 && Math.abs(node.z - z) < 1.0E-6
                    && Math.abs(node.y - y) < 1.0E-6) {
                return node.id;
            }
        }
        return null;
    }

    /**
     * Auto-snaps a node being dragged: the new block-centre must keep every
     * connected segment on the 16-direction horizontal grid at the same Y.
     * For a degree-1 node this is a ray snap; for a degree-2 bend it is an
     * intersection of grid lines through both neighbours (so both halves of
     * the polyline stay aligned); higher degrees are filtered the same way.
     */
    private double[] snapDraggedNode(UUID nodeId, double rawX, double rawZ) {
        if (draft == null) {
            return null;
        }
        TrackPlan.PlanNode node = draft.plan.findNode(nodeId);
        if (node == null) {
            return null;
        }
        List<TrackPlan.PlanNode> neighbours = new ArrayList<>();
        Set<UUID> seen = new LinkedHashSet<>();
        for (TrackPlan.PlanSegment segment : draft.plan.segments) {
            UUID otherId = null;
            if (nodeId.equals(segment.from)) {
                otherId = segment.to;
            } else if (nodeId.equals(segment.to)) {
                otherId = segment.from;
            }
            if (otherId != null && seen.add(otherId)) {
                TrackPlan.PlanNode other = draft.plan.findNode(otherId);
                if (other != null) {
                    neighbours.add(other);
                }
            }
        }
        if (neighbours.isEmpty()) {
            double cx = Math.floor(rawX) + 0.5;
            double cz = Math.floor(rawZ) + 0.5;
            return new double[]{cx, cz};
        }
        double[] best = {node.x, node.z};
        double[] bestDistance = {Double.MAX_VALUE};
        java.util.function.BiConsumer<Double, Double> consider = (x, z) -> {
            if (x == null || z == null || !Double.isFinite(x) || !Double.isFinite(z)) {
                return;
            }
            if (!blockInDraftRange((int) Math.floor(x), (int) Math.floor(z))) {
                return;
            }
            for (TrackPlan.PlanNode neighbour : neighbours) {
                TrackPlan.SegmentGeometry test = TrackPlan.analyzePoints(
                        neighbour.x, neighbour.y, neighbour.z, x, node.y, z);
                if (!test.valid()) {
                    return;
                }
            }
            double dx = x - rawX;
            double dz = z - rawZ;
            double distance = dx * dx + dz * dz;
            if (distance < bestDistance[0]) {
                bestDistance[0] = distance;
                best[0] = x;
                best[1] = z;
            }
        };
        consider.accept(node.x, node.z);
        // Single-neighbour ray snaps (also covers collinear bends).
        for (TrackPlan.PlanNode neighbour : neighbours) {
            for (TrackPlan.Direction direction : TrackPlan.DIRECTIONS) {
                double stepSquared = direction.stepX() * direction.stepX()
                        + direction.stepZ() * direction.stepZ();
                double projection = ((rawX - neighbour.x) * direction.stepX()
                        + (rawZ - neighbour.z) * direction.stepZ()) / stepSquared;
                int steps = (int) Math.round(projection);
                if (steps < 1) {
                    steps = 1;
                }
                consider.accept(neighbour.x + direction.stepX() * steps,
                        neighbour.z + direction.stepZ() * steps);
            }
        }
        // Intersections of grid lines through pairs of neighbours: both
        // connected segments stay aligned towards their own neighbour.
        for (int i = 0; i < neighbours.size(); i++) {
            TrackPlan.PlanNode a = neighbours.get(i);
            for (int j = i + 1; j < neighbours.size(); j++) {
                TrackPlan.PlanNode b = neighbours.get(j);
                double bx = b.x - a.x;
                double bz = b.z - a.z;
                for (TrackPlan.Direction da : TrackPlan.DIRECTIONS) {
                    for (TrackPlan.Direction db : TrackPlan.DIRECTIONS) {
                        double det = -da.stepX() * db.stepZ() + db.stepX() * da.stepZ();
                        if (Math.abs(det) < 1.0E-9) {
                            continue;
                        }
                        double s = (-bx * db.stepZ() + db.stepX() * bz) / det;
                        double t = (da.stepX() * bz - bx * da.stepZ()) / det;
                        double sr = Math.rint(s);
                        double tr = Math.rint(t);
                        if (sr < 1.0 || tr < 1.0 || Math.abs(s - sr) > 1.0E-6 || Math.abs(t - tr) > 1.0E-6) {
                            continue;
                        }
                        double x = a.x + da.stepX() * sr;
                        double z = a.z + da.stepZ() * sr;
                        if (Math.abs(x - (b.x + db.stepX() * tr)) > 1.0E-6
                                || Math.abs(z - (b.z + db.stepZ() * tr)) > 1.0E-6) {
                            continue;
                        }
                        consider.accept(x, z);
                    }
                }
            }
        }
        return best;
    }

    /**
     * Returns the existing plan node at this block centre, or creates one.
     * If the point is an interior block node of an existing planned straight
     * segment, that segment is split at the new node so the new connection
     * attaches to a real shared node without changing the track geometry.
     */
    // ------------------------------------------------------------------
    // Curve tool (M3): endpoints snap to existing/planned straight nodes
    // ------------------------------------------------------------------

    private boolean nodeHasStraight(UUID nodeId) {
        if (draft == null || nodeId == null) {
            return false;
        }
        for (TrackPlan.PlanSegment segment : draft.plan.segments) {
            if (nodeId.equals(segment.from) || nodeId.equals(segment.to)) {
                return true;
            }
        }
        return false;
    }

    private UUID findCurveAt(double mouseX, double mouseY) {
        if (draft == null) {
            return null;
        }
        int mapSize = mapSize();
        UUID best = null;
        double bestDistance = 36.0;
        for (TrackPlan.PlanCurve curve : draft.plan.curves) {
            TrackPlan.PlanNode from = draft.plan.findNode(curve.from);
            TrackPlan.PlanNode to = draft.plan.findNode(curve.to);
            if (from == null || to == null) {
                continue;
            }
            try {
                List<Vec3> points = TrackCurveGeometry.polyline(
                        TrackCurveGeometry.connection(curve, from, to),
                        new Vec3(from.x, from.y, from.z), new Vec3(to.x, to.y, to.z));
                for (int i = 0; i + 1 < points.size(); i++) {
                    Vec3 a = points.get(i);
                    Vec3 b = points.get(i + 1);
                    double distance = pointSegmentDistanceSq(mouseX, mouseY,
                            toScreenX(a.x, mapSize), toScreenZ(a.z, mapSize),
                            toScreenX(b.x, mapSize), toScreenZ(b.z, mapSize));
                    if (distance <= bestDistance) {
                        bestDistance = distance;
                        best = curve.id;
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return best;
    }

    /**
     * Nearest straight-track node within 10 GUI pixels. Candidates are every
     * block node of the world's aligned Create straight tracks and every block
     * node of planned straight segments. Both carry the straight line's
     * tangent axis; unsnapped mouse positions are not valid curve endpoints.
     */
    /** Raw Create lattice axes (cardinal length 1, diagonal sqrt2, long sqrt5). */
    private static final double[][] CURVE_AXES = {
            {1.0, 0.0}, {2.0, 1.0}, {1.0, 1.0}, {1.0, 2.0},
            {0.0, 1.0}, {-1.0, 2.0}, {-1.0, 1.0}, {-2.0, 1.0}};

    /** Finds a planned curve endpoint near the mouse; used by the straight tool. */
    private CurveEndpointSnap findCurveEndpointSnapAt(double mouseX, double mouseY) {
        if (draft == null || draft.range() == null || !insideMap(mouseX, mouseY)) {
            return null;
        }
        int mapSize = mapSize();
        double bestDistance = 100.0; // 10 GUI px squared
        CurveEndpointSnap best = null;
        for (TrackPlan.PlanCurve curve : draft.plan.curves) {
            for (int end = 0; end < 2; end++) {
                UUID nodeId = end == 0 ? curve.from : curve.to;
                TrackPlan.PlanNode node = draft.plan.findNode(nodeId);
                if (node == null) {
                    continue;
                }
                if (!blockInDraftRange((int) Math.floor(node.x), (int) Math.floor(node.z))) {
                    continue;
                }
                double dx = toScreenX(node.x, mapSize) - mouseX;
                double dz = toScreenZ(node.z, mapSize) - mouseY;
                double distance = dx * dx + dz * dz;
                if (distance <= bestDistance) {
                    bestDistance = distance;
                    best = new CurveEndpointSnap(node.x, node.y, node.z,
                            end == 0 ? curve.a1x : curve.a2x, end == 0 ? curve.a1z : curve.a2z, node.id);
                }
            }
        }
        return best;
    }

    /**
     * Curve endpoint candidate near the mouse. Priority 1: any straight-track
     * node (world aligned straight track, planned straight, or an existing
     * planned curve endpoint) within 10 GUI px, returning its tangent axis.
     * Priority 2: free placement on the block-centre grid (zero axis), which
     * lets a curve's two endpoints be set independently anywhere surveyed.
     */
    private CurveSnap findCurveSnapAt(double mouseX, double mouseY) {
        if (draft == null || draft.range() == null || !insideMap(mouseX, mouseY)) {
            return null;
        }
        TrackPlanRange range = draft.range();
        int mapSize = mapSize();
        double bestDistance = 100.0; // 10 GUI px squared
        CurveSnap best = null;
        for (ClientRailMapData.LineSnap snap : railData.lineSnaps()) {
            if (!range.contains(snap.x(), snap.z())) {
                continue;
            }
            int bx = (int) Math.floor(snap.x());
            int bz = (int) Math.floor(snap.z());
            if (!isSurveyed(bx, bz)) {
                continue;
            }
            double dx = toScreenX(snap.x(), mapSize) - mouseX;
            double dz = toScreenZ(snap.z(), mapSize) - mouseY;
            double distance = dx * dx + dz * dz;
            if (distance <= bestDistance) {
                bestDistance = distance;
                best = new CurveSnap(snap.x(), snap.y(), snap.z(), snap.axisX(), snap.axisZ());
            }
        }
        for (TrackPlan.PlanSegment segment : draft.plan.segments) {
            TrackPlan.PlanNode from = draft.plan.findNode(segment.from);
            TrackPlan.PlanNode to = draft.plan.findNode(segment.to);
            if (from == null || to == null) {
                continue;
            }
            TrackPlan.SegmentGeometry geometry = draft.plan.analyze(segment);
            if (!geometry.valid()) {
                continue;
            }
            TrackPlan.Direction dir = TrackPlan.DIRECTIONS.get(geometry.directionIndex());
            double axisX = dir.stepX();
            double axisZ = dir.stepZ();
            for (int i = 0; i <= geometry.steps(); i++) {
                double x = from.x + dir.stepX() * i;
                double z = from.z + dir.stepZ() * i;
                double t = i / (double) geometry.steps();
                double y = from.y + (to.y - from.y) * t;
                if (!range.contains(x, z) || !isSurveyed((int) Math.floor(x), (int) Math.floor(z))) {
                    continue;
                }
                double dx = toScreenX(x, mapSize) - mouseX;
                double dz = toScreenZ(z, mapSize) - mouseY;
                double distance = dx * dx + dz * dz;
                if (distance <= bestDistance) {
                    bestDistance = distance;
                    best = new CurveSnap(x, y, z, axisX, axisZ);
                }
            }
        }
        // Planned curve endpoints are aligned-track nodes too, so curves can chain.
        for (TrackPlan.PlanCurve curve : draft.plan.curves) {
            for (int end = 0; end < 2; end++) {
                UUID nodeId = end == 0 ? curve.from : curve.to;
                TrackPlan.PlanNode node = draft.plan.findNode(nodeId);
                if (node == null) {
                    continue;
                }
                if (!range.contains(node.x, node.z)
                        || !isSurveyed((int) Math.floor(node.x), (int) Math.floor(node.z))) {
                    continue;
                }
                double dx = toScreenX(node.x, mapSize) - mouseX;
                double dz = toScreenZ(node.z, mapSize) - mouseY;
                double distance = dx * dx + dz * dz;
                if (distance <= bestDistance) {
                    bestDistance = distance;
                    best = new CurveSnap(node.x, node.y, node.z,
                            end == 0 ? curve.a1x : curve.a2x, end == 0 ? curve.a1z : curve.a2z);
                }
            }
        }
        if (best != null) {
            return best;
        }
        double wx = worldXAt(mouseX, mapSize);
        double wz = worldZAt(mouseY, mapSize);
        double cx = Math.floor(wx) + 0.5;
        double cz = Math.floor(wz) + 0.5;
        int bx = (int) Math.floor(cx);
        int bz = (int) Math.floor(cz);
        Double y = terrainY(bx, bz);
        if (y == null || !range.contains(cx, cz) || !isSurveyed(bx, bz)) {
            return null;
        }
        return new CurveSnap(cx, y, cz, 0.0, 0.0);
    }

    private static double formatCoordValue(double value) {
        return Math.rint(value * 2.0) / 2.0;
    }

    /**
     * Auto-picks the tangent orientation at each endpoint (pointing from the
     * endpoint into the curve) and evaluates Create's curve rules. If both
     * straight lines are parallel, the end tangent is kept opposite so an
     * offset S-curve is formed instead of a straight line.
     */
    /**
     * Chooses tangent axes (inherited where snapped, otherwise the shortest
     * valid curve using aligned 16-way axes), then validates Create geometry,
     * distance limit and survey coverage. A free endpoint adopts the other
     * endpoint's Y so horizontal curves are easy to place between free points.
     */
    private boolean placementLeadInBlocksSurveyed(BlockPos pos, double rawAxisX, double rawAxisZ, int extent) {
        for (int i = 0; i <= extent; i++) {
            int bx = pos.getX() + (int) Math.round(rawAxisX * i);
            int bz = pos.getZ() + (int) Math.round(rawAxisZ * i);
            if (!blockInDraftRange(bx, bz)) {
                return false;
            }
        }
        return true;
    }

    /** Survey/range check for an actual Create placement result (lead-in blocks + whole curve). */
    private String placementSurveyError(CreateCurvePlacement.Result result) {
        if (draft == null || draft.range() == null) {
            return "unsurveyed";
        }
        TrackPlanRange range = draft.range();
        if (!placementLeadInBlocksSurveyed(result.pos1(), result.a1x(), result.a1z(), result.end1Extent())
                || !placementLeadInBlocksSurveyed(result.pos2(), result.a2x(), result.a2z(), result.end2Extent())) {
            return "unsurveyed";
        }
        try {
            Vec3 c1 = new Vec3(result.target1().getX() + 0.5, result.target1().getY(), result.target1().getZ() + 0.5);
            Vec3 c2 = new Vec3(result.target2().getX() + 0.5, result.target2().getY(), result.target2().getZ() + 0.5);
            for (Vec3 point : TrackCurveGeometry.polyline(result.curve(), c1, c2)) {
                int bx = (int) Math.floor(point.x);
                int bz = (int) Math.floor(point.z);
                if (!range.contains(point.x, point.z) || !isSurveyed(bx, bz)) {
                    return "unsurveyed";
                }
            }
        } catch (Throwable throwable) {
            return "curve_invalid";
        }
        return null;
    }

    /**
     * Curve preview built from Create's own placement algorithm (ported
     * TrackPlacement.tryConnect): axis flips, sharpness/turn limits, endpoint
     * extents (lead-in straight blocks) and the final BezierConnection.
     *
     * <p>Endpoints: free block centres or snapped straight/curve nodes. Free
     * endpoints choose an aligned lattice axis; Ctrl (maximiseTurn) reproduces
     * Create's smoothest-turn branch and, for free axes, prefers the largest
     * radius; otherwise the shortest valid curve is preferred. Holding Shift
     * while placing the second endpoint forces its axis equal to the first
     * endpoint's axis (parallel/S connection).</p>
     */
    /** Raw axis of the first endpoint (free first endpoint defaults to E-W). */
    private double[] firstAxis(CurveSnap start) {
        if (Math.hypot(start.axisX(), start.axisZ()) > 1.0E-9) {
            return new double[]{start.axisX(), start.axisZ()};
        }
        return new double[]{CURVE_AXES[0][0], CURVE_AXES[0][1]};
    }

    private int axisIndex(double x, double z) {
        double len = Math.hypot(x, z);
        if (len < 1.0E-9) {
            return 0;
        }
        for (int i = 0; i < CURVE_AXES.length; i++) {
            double cross = x * CURVE_AXES[i][1] - z * CURVE_AXES[i][0];
            if (Math.abs(cross) < 1.0E-6 * len) {
                return i;
            }
        }
        return 0;
    }

    /**
     * Direction of the second endpoint. If it snaps to a straight line (world
     * or planned) or a planned curve endpoint, that line's own axis is kept.
     * For a free point the default is the first endpoint's direction; each
     * E/Q key press rotates the free endpoint's axis by one aligned
     * orientation (8 undirected axes; Q previous, E next). Shift forces the default.
     */
    private double[] secondAxis(CurveSnap start, CurveSnap end) {
        if (Math.hypot(end.axisX(), end.axisZ()) > 1.0E-9) {
            return new double[]{end.axisX(), end.axisZ()};
        }
        double[] first = firstAxis(start);
        if (net.minecraft.client.gui.screens.Screen.hasShiftDown() || curveEndTurn == 0) {
            return first;
        }
        int base = axisIndex(first[0], first[1]);
        int index = ((base + curveEndTurn) % CURVE_AXES.length + CURVE_AXES.length) % CURVE_AXES.length;
        return new double[]{CURVE_AXES[index][0], CURVE_AXES[index][1]};
    }

    private static String axisLabel(double axisX, double axisZ) {
        double len = Math.hypot(axisX, axisZ);
        if (len < 1.0E-9) {
            return "-";
        }
        for (int i = 0; i < CURVE_AXES.length; i++) {
            double cross = axisX * CURVE_AXES[i][1] - axisZ * CURVE_AXES[i][0];
            if (Math.abs(cross) < 1.0E-6 * len) {
                return TrackPlan.DIRECTIONS.get(i).abbreviation();
            }
        }
        return "?";
    }

    /**
     * Curve preview built from Create's own placement algorithm (ported
     * TrackPlacement.tryConnect): axis flips, sharpness/turn limits, endpoint
     * extents (lead-in straight blocks) and the final BezierConnection.
     * Ctrl passes maximiseTurn (Create's smoothest-turn branch).
     */
    private CurvePreview computeCurvePreview(CurveSnap start, CurveSnap end) {
        if (start == null || end == null) {
            return null;
        }
        boolean startSnapped = Math.hypot(start.axisX(), start.axisZ()) > 1.0E-9;
        boolean endSnapped = Math.hypot(end.axisX(), end.axisZ()) > 1.0E-9;
        double startY = start.y();
        double endY = end.y();
        if (!startSnapped && endSnapped) {
            startY = endY;
        } else if (!endSnapped) {
            endY = startY;
        }
        int blockY1 = (int) Math.round(startY);
        int blockY2 = (int) Math.round(endY);
        BlockPos pos1 = new BlockPos((int) Math.floor(start.x()), blockY1, (int) Math.floor(start.z()));
        BlockPos pos2 = new BlockPos((int) Math.floor(end.x()), blockY2, (int) Math.floor(end.z()));
        double distance = Math.sqrt(pos1.distSqr(pos2));
        if (blockY1 != blockY2) {
            return new CurvePreview(end, blockY1, blockY2, distance, null, "curve_unequal_height");
        }
        if (Math.abs(startY - blockY1) > 1.0E-3 || Math.abs(endY - blockY2) > 1.0E-3) {
            return new CurvePreview(end, startY, endY, distance, null, "curve_height_grid");
        }
        boolean maximiseTurn = net.minecraft.client.gui.screens.Screen.hasControlDown();
        double[] axis1 = firstAxis(start);
        double[] axis2 = secondAxis(start, end);
        CreateCurvePlacement.Result result = CreateCurvePlacement.place(
                pos1, axis1[0], axis1[1], pos2, axis2[0], axis2[1], maximiseTurn);
        if (!result.valid() || result.curve() == null) {
            return new CurvePreview(end, blockY1, blockY2, distance, null,
                    result.error() == null ? "curve_invalid" : result.error());
        }
        String surveyError = placementSurveyError(result);
        if (surveyError != null) {
            return new CurvePreview(end, blockY1, blockY2, distance, null, surveyError);
        }
        return new CurvePreview(end, blockY1, blockY2, distance, result, null);
    }

    /** Uses the ramp preview when the ramp tool is active; the curve tool keeps equal heights. */
    private CurvePreview computeActivePreview(CurveSnap start, CurveSnap end) {
        return tool == Tool.RAMP ? computeRampPreview(start, end) : computeCurvePreview(start, end);
    }

    /**
     * Ramp preview: like the curve tool but the two endpoints may sit at different
     * integer block heights. Create's placement algorithm (ported in
     * CreateCurvePlacement) validates the slope and constructs the real Bezier
     * geometry (straight ramps become vertical curves, turns can ascend).
     */
    private CurvePreview computeRampPreview(CurveSnap start, CurveSnap end) {
        if (start == null || end == null) {
            return null;
        }
        double startY = start.y();
        double endY = end.y();
        int blockY1 = (int) Math.round(startY);
        int blockY2 = (int) Math.round(endY);
        BlockPos pos1 = new BlockPos((int) Math.floor(start.x()), blockY1, (int) Math.floor(start.z()));
        BlockPos pos2 = new BlockPos((int) Math.floor(end.x()), blockY2, (int) Math.floor(end.z()));
        double distance = Math.sqrt(pos1.distSqr(pos2));
        if (Math.abs(startY - blockY1) > 1.0E-3 || Math.abs(endY - blockY2) > 1.0E-3) {
            return new CurvePreview(end, startY, endY, distance, null, "curve_height_grid");
        }
        boolean maximiseTurn = net.minecraft.client.gui.screens.Screen.hasControlDown();
        double[] axis1 = firstAxis(start);
        double[] axis2 = secondAxis(start, end);
        CreateCurvePlacement.Result result = CreateCurvePlacement.place(
                pos1, axis1[0], axis1[1], pos2, axis2[0], axis2[1], maximiseTurn);
        if (!result.valid() || result.curve() == null) {
            return new CurvePreview(end, blockY1, blockY2, distance, null,
                    result.error() == null ? "curve_invalid" : result.error());
        }
        String surveyError = placementSurveyError(result);
        if (surveyError != null) {
            return new CurvePreview(end, blockY1, blockY2, distance, null, surveyError);
        }
        return new CurvePreview(end, blockY1, blockY2, distance, result, null);
    }

    /** 千分比坡度：ΔY ÷ 两节点水平距离 × 1000‰，并区分上坡/下坡/平坡。 */
    private String slopeText(double fromY, double toY, double horizontalDistance) {
        if (horizontalDistance < 1.0E-9) {
            return tr("screen.create_oddities.track_planning_blueprint.ramp.slope.level");
        }
        double permille = (toY - fromY) / horizontalDistance * 1000.0;
        if (Math.abs(permille) < 0.05) {
            return tr("screen.create_oddities.track_planning_blueprint.ramp.slope.level");
        }
        String value = formatNum(Math.abs(permille));
        return permille > 0.0
                ? tr("screen.create_oddities.track_planning_blueprint.ramp.slope.up", value)
                : tr("screen.create_oddities.track_planning_blueprint.ramp.slope.down", value);
    }

    /** 水平投影是否为直线（直线坡道不显示半径）。 */
    private static boolean isHorizontalProjectionStraight(BezierConnection connection, Vec3 center1, Vec3 center2) {
        if (connection == null || center1 == null || center2 == null) {
            return false;
        }
        double dx = center2.x - center1.x;
        double dz = center2.z - center1.z;
        double length = Math.hypot(dx, dz);
        if (length < 1.0E-9) {
            return false;
        }
        for (Vec3 point : TrackCurveGeometry.sample(connection, 64)) {
            double px = point.x - center1.x;
            double pz = point.z - center1.z;
            double perpendicular = Math.abs(px * dz - pz * dx) / length;
            if (perpendicular > 0.05) {
                return false;
            }
        }
        return true;
    }

    /** Preview text for a valid ramp: distance/limit, slope, and radius only for turning ramps. */
    private String rampPreviewText(CurvePreview preview) {
        CreateCurvePlacement.Result placement = preview.placement();
        BlockPos t1 = placement.target1();
        BlockPos t2 = placement.target2();
        double horizontal = Math.hypot(t2.getX() - t1.getX(), t2.getZ() - t1.getZ());
        String slope = slopeText(t1.getY(), t2.getY(), horizontal);
        Vec3 c1 = new Vec3(t1.getX() + 0.5, t1.getY(), t1.getZ() + 0.5);
        Vec3 c2 = new Vec3(t2.getX() + 0.5, t2.getY(), t2.getZ() + 0.5);
        if (isHorizontalProjectionStraight(placement.curve(), c1, c2)) {
            return tr("screen.create_oddities.track_planning_blueprint.ramp.preview_straight",
                    formatNum(preview.distance()), TrackCurveGeometry.maxPlacementLength(), slope);
        }
        return tr("screen.create_oddities.track_planning_blueprint.ramp.preview_turn",
                formatNum(preview.distance()), TrackCurveGeometry.maxPlacementLength(),
                formatRadius(placement.info().radius()), slope);
    }

    private boolean plannedStraightCovers(double cx, double cy, double cz, double rawAxisX, double rawAxisZ) {
        for (TrackPlan.PlanSegment segment : draft.plan.segments) {
            TrackPlan.PlanNode from = draft.plan.findNode(segment.from);
            if (from == null || Math.abs(from.y - cy) > 1.0E-6) {
                continue;
            }
            TrackPlan.SegmentGeometry geometry = draft.plan.analyze(segment);
            if (!geometry.valid()) {
                continue;
            }
            TrackPlan.Direction dir = TrackPlan.DIRECTIONS.get(geometry.directionIndex());
            if (Math.abs((double) dir.stepX() * rawAxisZ - (double) dir.stepZ() * rawAxisX) > 1.0E-6) {
                continue;
            }
            double t;
            if (dir.stepX() != 0) {
                t = (cx - from.x) / dir.stepX();
            } else {
                if (Math.abs(cx - from.x) > 1.0E-6) {
                    continue;
                }
                t = (cz - from.z) / dir.stepZ();
            }
            double rounded = Math.rint(t);
            if (rounded < -1.0E-6 || rounded > geometry.steps() + 1.0E-6 || Math.abs(t - rounded) > 1.0E-6) {
                continue;
            }
            if (Math.abs(cx - (from.x + dir.stepX() * rounded)) > 1.0E-6
                    || Math.abs(cz - (from.z + dir.stepZ() * rounded)) > 1.0E-6) {
                continue;
            }
            return true;
        }
        return false;
    }

    private boolean worldStraightCovers(double cx, double cz, double rawAxisX, double rawAxisZ) {
        for (ClientRailMapData.LineSnap snap : railData.lineSnaps()) {
            if (Math.abs(snap.x() - cx) > 1.0E-6 || Math.abs(snap.z() - cz) > 1.0E-6) {
                continue;
            }
            if (Math.abs(snap.axisX() * rawAxisZ - snap.axisZ() * rawAxisX) > 1.0E-6) {
                continue;
            }
            return true;
        }
        return false;
    }

    private boolean curveLeadInCovered(BlockPos pos, double rawAxisX, double rawAxisZ, int extent) {
        for (int i = 1; i <= extent; i++) {
            double cx = pos.getX() + 0.5 + rawAxisX * i;
            double cz = pos.getZ() + 0.5 + rawAxisZ * i;
            if (!plannedStraightCovers(cx, pos.getY(), cz, rawAxisX, rawAxisZ)
                    && !worldStraightCovers(cx, cz, rawAxisX, rawAxisZ)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Adds planned straight lead-in blocks that Create's placement would lay
     * between the clicked block and the shifted curve endpoint block. When the
     * existing world track or an already planned straight line covers the
     * whole lead-in, nothing is added.
     */
    private void ensureCurveLeadIn(BlockPos pos, BlockPos target, double rawAxisX, double rawAxisZ, int extent) {
        if (extent <= 0 || pos.equals(target)) {
            return;
        }
        if (curveLeadInCovered(pos, rawAxisX, rawAxisZ, extent)) {
            return;
        }
        TrackPlan.PlanNode from = resolveOrCreatePlanNode(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
        TrackPlan.PlanNode to = resolveOrCreatePlanNode(target.getX() + 0.5, target.getY(), target.getZ() + 0.5);
        if (from != null && to != null && !from.id.equals(to.id)
                && !draft.plan.hasDuplicateSegment(from.id, to.id)) {
            draft.plan.connect(from.id, to.id);
        }
    }

    private void commitCurveClick(double mouseX, double mouseY) {
        if (draft == null || curveStart == null) {
            return;
        }
        CurveSnap end = findCurveSnapAt(mouseX, mouseY);
        if (end == null) {
            localMessage(TrackPlan.errorKey("unsurveyed"));
            return;
        }
        CurvePreview preview = computeActivePreview(curveStart, end);
        if (preview == null) {
            return;
        }
        if (preview.error() != null || preview.placement() == null) {
            localMessage(TrackPlan.errorKey(preview.error() == null ? "curve_invalid" : preview.error()));
            return;
        }
        CreateCurvePlacement.Result placement = preview.placement();
        pushUndo();
        try {
            ensureCurveLeadIn(placement.pos1(), placement.target1(), placement.a1x(), placement.a1z(),
                    placement.end1Extent());
            ensureCurveLeadIn(placement.pos2(), placement.target2(), placement.a2x(), placement.a2z(),
                    placement.end2Extent());
            TrackPlan.PlanNode from = resolveOrCreatePlanNode(placement.target1().getX() + 0.5,
                    placement.target1().getY(), placement.target1().getZ() + 0.5);
            TrackPlan.PlanNode to = resolveOrCreatePlanNode(placement.target2().getX() + 0.5,
                    placement.target2().getY(), placement.target2().getZ() + 0.5);
            if (from == null || to == null || from.id.equals(to.id)) {
                if (!undoStack.isEmpty()) {
                    draft.plan.replaceWith(undoStack.pop());
                }
                localMessage(TrackPlan.errorKey("zero_length"));
                refreshHeightTarget(true);
                return;
            }
            TrackPlan.PlanCurve curve = draft.plan.addCurve(from.id, to.id,
                    placement.a1x(), placement.a1z(), placement.a2x(), placement.a2z());
            curveStart = null;
            curveEndTurn = 0;
            selectedCurveId = curve.id;
            selectedSegmentId = null;
            selectedNodeId = null;
            markDirty();
            refreshHeightTarget(true);
        } catch (Throwable throwable) {
            if (!undoStack.isEmpty()) {
                draft.plan.replaceWith(undoStack.pop());
            }
            localMessage(TrackPlan.errorKey("curve_invalid"));
            refreshHeightTarget(true);
        }
    }

    private TrackPlan.PlanNode resolveOrCreatePlanNode(double x, double y, double z) {
        if (draft == null) {
            return null;
        }
        for (TrackPlan.PlanNode node : draft.plan.nodes) {
            if (Math.abs(node.x - x) < 1.0E-6 && Math.abs(node.z - z) < 1.0E-6
                    && Math.abs(node.y - y) < 1.0E-6) {
                return node;
            }
        }
        for (int index = 0; index < draft.plan.segments.size(); index++) {
            TrackPlan.PlanSegment segment = draft.plan.segments.get(index);
            TrackPlan.PlanNode from = draft.plan.findNode(segment.from);
            TrackPlan.PlanNode to = draft.plan.findNode(segment.to);
            TrackPlan.SegmentGeometry geometry = draft.plan.analyze(segment);
            if (from == null || to == null || !geometry.valid()) {
                continue;
            }
            if (Math.abs(y - from.y) > 1.0E-6) {
                continue;
            }
            TrackPlan.Direction direction = TrackPlan.DIRECTIONS.get(geometry.directionIndex());
            double t;
            if (direction.stepX() != 0) {
                t = (x - from.x) / direction.stepX();
            } else {
                if (Math.abs(x - from.x) > 1.0E-6) {
                    continue;
                }
                t = (z - from.z) / direction.stepZ();
            }
            double rounded = Math.rint(t);
            if (rounded <= 0.0 || rounded >= geometry.steps() || Math.abs(t - rounded) > 1.0E-6) {
                continue;
            }
            if (Math.abs(x - (from.x + direction.stepX() * rounded)) > 1.0E-6
                    || Math.abs(z - (from.z + direction.stepZ() * rounded)) > 1.0E-6) {
                continue;
            }
            draft.plan.segments.remove(index);
            TrackPlan.PlanNode middle = draft.plan.addNode(x, y, z);
            draft.plan.connect(from.id, middle.id);
            draft.plan.connect(middle.id, to.id);
            return middle;
        }
        return draft.plan.addNode(x, y, z);
    }

    private void commitStraightClick(double mouseX, double mouseY) {
        if (draft == null || pendingStart == null) {
            return;
        }
        Preview preview = computePreview(mouseX, mouseY);
        if (preview == null) {
            return;
        }
        if (preview.error() != null) {
            localMessage(TrackPlan.errorKey(preview.error()));
            return;
        }
        if (preview.geometry() == null || !preview.geometry().valid() || preview.geometry().steps() < 1) {
            localMessage(TrackPlan.errorKey("zero_length"));
            return;
        }
        UUID existingFrom = findPlanNodeIdAt(pendingStart.x, pendingStart.y, pendingStart.z);
        UUID existingTo = findPlanNodeIdAt(preview.x(), preview.y(), preview.z());
        if (existingFrom != null && existingTo != null) {
            if (existingFrom.equals(existingTo)) {
                localMessage(TrackPlan.errorKey("zero_length"));
                return;
            }
            if (draft.plan.hasDuplicateSegment(existingFrom, existingTo)) {
                localMessage(TrackPlan.errorKey("duplicate"));
                return;
            }
        }
        pushUndo();
        TrackPlan.PlanNode from = resolveOrCreatePlanNode(pendingStart.x, pendingStart.y, pendingStart.z);
        TrackPlan.PlanNode to = resolveOrCreatePlanNode(preview.x(), preview.y(), preview.z());
        if (from == null || to == null || from.id.equals(to.id)) {
            if (!undoStack.isEmpty()) {
                draft.plan.replaceWith(undoStack.pop());
            }
            localMessage(TrackPlan.errorKey("zero_length"));
            refreshHeightTarget(true);
            return;
        }
        if (draft.plan.hasDuplicateSegment(from.id, to.id)) {
            if (!undoStack.isEmpty()) {
                draft.plan.replaceWith(undoStack.pop());
            }
            localMessage(TrackPlan.errorKey("duplicate"));
            refreshHeightTarget(true);
            return;
        }
        TrackPlan.PlanSegment segment = draft.plan.connect(from.id, to.id);
        pendingStart = null;
        straightDragging = false;
        selectedSegmentId = segment.id;
        selectedNodeId = null;
        selectedCurveId = null;
        markDirty();
        refreshHeightTarget(true);
    }

    private void cancelPendingOrSelection() {
        if (curveStart != null) {
            curveStart = null;
            curveEndTurn = 0;
            refreshHeightTarget(true);
            return;
        }
        if (pendingStart != null) {
            pendingStart = null;
            straightDragging = false;
            refreshHeightTarget(true);
            return;
        }
        selectedNodeId = null;
        selectedSegmentId = null;
        selectedCurveId = null;
        draggingNodeId = null;
        refreshHeightTarget(true);
    }

    // ------------------------------------------------------------------
    // Widget state
    // ------------------------------------------------------------------

    private void updateButtons(TrackPlanningBlueprintData data) {
        if (surveyButton == null) {
            return;
        }
        boolean hasData = data != null && blueprintId != null;
        boolean hasStations = hasData && !data.stations.isEmpty() && data.range() != null;
        surveyButton.setMessage(Component.translatable(data != null && data.surveying
                ? "screen.create_oddities.track_planning_blueprint.survey.stop"
                : "screen.create_oddities.track_planning_blueprint.survey.start"));
        surveyButton.active = hasStations;
        boolean hasOutside = false;
        if (data != null) {
            TrackPlanRange range = data.range();
            if (range != null) {
                for (long key : data.terrain.keySet()) {
                    if (!range.intersectsChunk(ChunkPos.getX(key), ChunkPos.getZ(key))) {
                        hasOutside = true;
                        break;
                    }
                }
            }
        }
        cleanButton.active = hasData && hasOutside;
        closeButton.active = true;

        tabStationsButton.setMessage(Component.literal(
                (tab == Tab.STATIONS ? "● " : "") + tr("screen.create_oddities.track_planning_blueprint.tab.stations")));
        tabPlanButton.setMessage(Component.literal(
                (tab == Tab.PLAN ? "● " : "") + tr("screen.create_oddities.track_planning_blueprint.tab.plan")));
        tabStationsButton.visible = hasData;
        tabPlanButton.visible = hasData;
        searchBox.setVisible(tab == Tab.STATIONS);

        boolean planVisible = tab == Tab.PLAN && hasStations && draft != null;
        toolStraightButton.setMessage(Component.literal(
                (tool == Tool.STRAIGHT ? "●" : "") + tr("screen.create_oddities.track_planning_blueprint.tool.straight")));
        toolCurveButton.setMessage(Component.literal(
                (tool == Tool.CURVE ? "●" : "") + tr("screen.create_oddities.track_planning_blueprint.tool.curve")));
        toolRampButton.setMessage(Component.literal(
                (tool == Tool.RAMP ? "●" : "") + tr("screen.create_oddities.track_planning_blueprint.tool.ramp")));
        toolSelectButton.setMessage(Component.literal(
                (tool == Tool.SELECT ? "●" : "") + tr("screen.create_oddities.track_planning_blueprint.tool.select")));
        undoButton.setMessage(Component.translatable("screen.create_oddities.track_planning_blueprint.action.undo"));
        redoButton.setMessage(Component.translatable("screen.create_oddities.track_planning_blueprint.action.redo"));
        deleteButton.setMessage(Component.translatable("screen.create_oddities.track_planning_blueprint.action.delete"));
        saveButton.setMessage(Component.translatable(pendingSave
                ? "screen.create_oddities.track_planning_blueprint.save.saving"
                : "screen.create_oddities.track_planning_blueprint.action.save"));
        heightApplyButton.setMessage(Component.translatable(
                "screen.create_oddities.track_planning_blueprint.height.apply"));

        setPlanWidgetVisible(toolStraightButton, planVisible);
        setPlanWidgetVisible(toolCurveButton, planVisible);
        setPlanWidgetVisible(toolRampButton, planVisible);
        setPlanWidgetVisible(toolSelectButton, planVisible);
        setPlanWidgetVisible(undoButton, planVisible);
        setPlanWidgetVisible(redoButton, planVisible);
        setPlanWidgetVisible(heightBox, planVisible);
        setPlanWidgetVisible(heightApplyButton, planVisible);
        setPlanWidgetVisible(heightMinus1Button, planVisible);
        setPlanWidgetVisible(heightMinus01Button, planVisible);
        setPlanWidgetVisible(heightPlus01Button, planVisible);
        setPlanWidgetVisible(heightPlus1Button, planVisible);
        setPlanWidgetVisible(deleteButton, planVisible);
        setPlanWidgetVisible(saveButton, planVisible);

        if (planVisible) {
            toolStraightButton.active = true;
            toolCurveButton.active = true;
            toolRampButton.active = true;
            toolSelectButton.active = true;
            undoButton.active = !undoStack.isEmpty();
            redoButton.active = !redoStack.isEmpty();
            deleteButton.active = selectedNodeId != null || selectedSegmentId != null || selectedCurveId != null;
            saveButton.active = dirty && !pendingSave && pendingStart == null && curveStart == null;
            boolean canEditHeight = currentHeightValue() != null;
            heightBox.setEditable(canEditHeight);
            heightBox.active = canEditHeight;
            heightApplyButton.active = canEditHeight;
            heightMinus1Button.active = canEditHeight;
            heightMinus01Button.active = canEditHeight;
            heightPlus01Button.active = canEditHeight;
            heightPlus1Button.active = canEditHeight;
        }
    }

    private static void setPlanWidgetVisible(Button button, boolean visible) {
        button.visible = visible;
    }

    private static void setPlanWidgetVisible(EditBox box, boolean visible) {
        box.setVisible(visible);
    }

    private static String tr(String key, Object... args) {
        return Component.translatable(key, args).getString();
    }

    private static String formatNum(double value) {
        if (!Double.isFinite(value)) {
            return "?";
        }
        String text = String.format(Locale.ROOT, "%.1f", value);
        if (text.endsWith(".0")) {
            text = text.substring(0, text.length() - 2);
        }
        return text;
    }

    /** Create reports radius 0 for S-shaped curves, which have no single turning radius. */
    private static String formatRadius(double radius) {
        if (!Double.isFinite(radius)) {
            return "?";
        }
        if (radius <= 0.0) {
            return tr("screen.create_oddities.track_planning_blueprint.curve.radius_infinite");
        }
        return formatNum(radius);
    }

    private static String formatCoord(double value) {
        return formatNum(formatCoordValue(value));
    }

    private TrackPlan.CostEstimate fullCostEstimate(TrackPlan plan) {
        int curveBlocks = 0;
        int invalidCurves = 0;
        for (TrackPlan.PlanCurve curve : plan.curves) {
            TrackPlan.PlanNode from = plan.findNode(curve.from);
            TrackPlan.PlanNode to = plan.findNode(curve.to);
            TrackCurveGeometry.Info info = TrackCurveGeometry.analyze(curve, from, to);
            if (info.valid()) {
                // Overlapping existing world rail is not counted as new track; the
                // curve itself is still drawn in full.
                BezierConnection connection = TrackCurveGeometry.connection(curve, from, to);
                curveBlocks += curvedTrackCostExcludingWorld(connection, info.length(), info.trackCost());
            } else {
                invalidCurves++;
            }
        }
        // Straight plan blocks covered by existing world aligned tracks are not
        // built again, so they are excluded from the cost estimate. Blocks are
        // de-duplicated across segments exactly like TrackPlan.cost().
        int normal = 0;
        int longBlocks = 0;
        int invalidSegments = 0;
        Set<Long> counted = new HashSet<>();
        for (TrackPlan.PlanSegment segment : plan.segments) {
            TrackPlan.PlanNode from = plan.findNode(segment.from);
            TrackPlan.SegmentGeometry geometry = plan.analyze(segment);
            if (from == null || !geometry.valid()) {
                invalidSegments++;
                continue;
            }
            TrackPlan.Direction dir = TrackPlan.DIRECTIONS.get(geometry.directionIndex());
            // Track-block centres: from + dir * k for k = 0..steps (steps + 1 blocks).
            for (int k = 0; k <= geometry.steps(); k++) {
                double cx = from.x + dir.stepX() * (double) k;
                double cz = from.z + dir.stepZ() * (double) k;
                long key = ((long) (int) Math.floor(cx) << 32) ^ ((int) Math.floor(cz) & 0xFFFFFFFFL);
                if (!counted.add(key)) {
                    continue;
                }
                if (worldStraightCovers(cx, cz, dir.stepX(), dir.stepZ())) {
                    continue;
                }
                if (geometry.longTrack()) {
                    longBlocks++;
                } else {
                    normal++;
                }
            }
        }
        return new TrackPlan.CostEstimate(normal + curveBlocks, longBlocks, invalidSegments + invalidCurves);
    }

    /**
     * Cost of a planned curve's own track blocks, excluding the length that
     * overlaps existing world track (straight or curved). The curve is still
     * drawn in full; only the quantity estimate removes the shared part. This
     * also covers S curves (two ordinary bends) by sampling the whole Create
     * Bezier and measuring how much of it lies on an existing world rail
     * polyline.
     */
    private int curvedTrackCostExcludingWorld(BezierConnection connection, double length, int trackCost) {
        if (connection == null || trackCost <= 0 || railData.polylines().isEmpty()) {
            return Math.max(0, trackCost);
        }
        int steps = Math.max(24, Math.min(400, (int) Math.ceil(length * 2.0)));
        Vec3 previous = null;
        double totalLength = 0.0;
        double overlapLength = 0.0;
        for (int i = 0; i <= steps; i++) {
            Vec3 point;
            try {
                point = connection.getPosition(i / (double) steps);
            } catch (Throwable ignored) {
                point = null;
            }
            if (point == null || !Double.isFinite(point.x) || !Double.isFinite(point.z)) {
                continue;
            }
            if (previous != null) {
                double segment = Math.hypot(point.x - previous.x, point.z - previous.z);
                if (segment > 1.0E-9) {
                    totalLength += segment;
                    if (isNearExistingRail((previous.x + point.x) * 0.5, (previous.z + point.z) * 0.5, 0.6)) {
                        overlapLength += segment;
                    }
                }
            }
            previous = point;
        }
        if (totalLength <= 0.0 || overlapLength <= 0.0) {
            return trackCost;
        }
        double overlapFraction = Mth.clamp(overlapLength / totalLength, 0.0, 1.0);
        int covered = (int) Math.round(trackCost * overlapFraction);
        return Math.max(0, trackCost - covered);
    }

    /** Whether the horizontal point is within tolerance blocks of any existing world rail polyline. */
    private boolean isNearExistingRail(double x, double z, double tolerance) {
        double toleranceSq = tolerance * tolerance;
        for (ClientRailMapData.Polyline line : railData.polylines()) {
            List<Vec3> points = line.points();
            for (int i = 0; i + 1 < points.size(); i++) {
                Vec3 a = points.get(i);
                Vec3 b = points.get(i + 1);
                if (x < Math.min(a.x, b.x) - tolerance || x > Math.max(a.x, b.x) + tolerance
                        || z < Math.min(a.z, b.z) - tolerance || z > Math.max(a.z, b.z) + tolerance) {
                    continue;
                }
                if (pointSegmentDistanceSq(x, z, a.x, a.z, b.x, b.z) <= toleranceSq) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Blocks of aligned straight track that Create's end1Extent/end2Extent
     * would additionally place for this curve, split into {normal, long}.
     * Blocks already present in the saved plan or covered by existing world
     * aligned straight track do not count as new blocks; both ends are
     * de-duplicated against each other.
     */
    private int[] alignedExtentBlocks(CreateCurvePlacement.Result placement) {
        int[] result = new int[2];
        if (placement == null) {
            return result;
        }
        Set<Long> counted = new HashSet<>();
        for (TrackPlan.PlanSegment segment : draft.plan.segments) {
            TrackPlan.PlanNode from = draft.plan.findNode(segment.from);
            TrackPlan.SegmentGeometry geometry = draft.plan.analyze(segment);
            if (from == null || !geometry.valid()) {
                continue;
            }
            TrackPlan.Direction dir = TrackPlan.DIRECTIONS.get(geometry.directionIndex());
            for (int k = 0; k <= geometry.steps(); k++) {
                counted.add(blockKey(from.x + dir.stepX() * (double) k, from.z + dir.stepZ() * (double) k));
            }
        }
        addAlignedExtentBlocks(placement.pos1(), placement.a1x(), placement.a1z(),
                placement.end1Extent(), counted, result);
        addAlignedExtentBlocks(placement.pos2(), placement.a2x(), placement.a2z(),
                placement.end2Extent(), counted, result);
        return result;
    }

    private void addAlignedExtentBlocks(BlockPos pos, double rawAxisX, double rawAxisZ, int extent,
                                        Set<Long> counted, int[] result) {
        if (pos == null || extent <= 0) {
            return;
        }
        TrackPlan.Direction dir = directionOfRawAxis(rawAxisX, rawAxisZ);
        if (dir == null) {
            return;
        }
        // Create lays extent + 1 aligned blocks from the endpoint block through the curve end block.
        for (int k = 0; k <= extent; k++) {
            double cx = pos.getX() + 0.5 + dir.stepX() * (double) k;
            double cz = pos.getZ() + 0.5 + dir.stepZ() * (double) k;
            if (!counted.add(blockKey(cx, cz))) {
                continue;
            }
            if (worldStraightCovers(cx, cz, dir.stepX(), dir.stepZ())) {
                continue;
            }
            result[dir.longTrack() ? 1 : 0]++;
        }
    }

    private static TrackPlan.Direction directionOfRawAxis(double rawAxisX, double rawAxisZ) {
        for (TrackPlan.Direction dir : TrackPlan.DIRECTIONS) {
            if (Math.abs(dir.stepX() - rawAxisX) < 1.0E-6 && Math.abs(dir.stepZ() - rawAxisZ) < 1.0E-6) {
                return dir;
            }
        }
        return null;
    }

    private static long blockKey(double cx, double cz) {
        return ((long) (int) Math.floor(cx) << 32) ^ ((int) Math.floor(cz) & 0xFFFFFFFFL);
    }

    private void drawCurvePolyline(GuiGraphics graphics, int mapSize, TrackPlan.PlanCurve curve,
                                   TrackPlan.PlanNode from, TrackPlan.PlanNode to,
                                   int color, int thickness, boolean selected) {
        try {
            List<Vec3> points = TrackCurveGeometry.polyline(
                    TrackCurveGeometry.connection(curve, from, to),
                    new Vec3(from.x, from.y, from.z), new Vec3(to.x, to.y, to.z));
            // Selection uses the same stroke width and geometry center (white
            // instead of a halo), so there is no offset outline.
            drawWorldPolyline(graphics, mapSize, points, selected ? 0xFFFFFFFF : color, thickness);
        } catch (Throwable ignored) {
        }
    }

    /**
     * Draws a planned straight run starting at a track-block centre and stepping
     * by Create's raw lattice axis for {@code steps} blocks. Any part that lies
     * on an existing world aligned straight track is removed from the planned
     * line (the existing rail represents it and it is not counted in the cost);
     * block granularity: a covered block centre removes its half on each side.
     */
    private void drawPlannedStraightExcludingWorld(GuiGraphics graphics, int mapSize,
                                                   double fromX, double fromZ, int stepX, int stepZ,
                                                   int steps, int color, int thickness) {
        for (int k = 0; k < steps; k++) {
            double ax = fromX + stepX * (double) k;
            double az = fromZ + stepZ * (double) k;
            double bx = ax + stepX;
            double bz = az + stepZ;
            boolean coveredA = worldStraightCovers(ax, az, stepX, stepZ);
            boolean coveredB = worldStraightCovers(bx, bz, stepX, stepZ);
            if (coveredA && coveredB) {
                continue;
            }
            double t0 = coveredA ? 0.5 : 0.0;
            double t1 = coveredB ? 0.5 : 1.0;
            if (t1 <= t0) {
                continue;
            }
            drawClippedLine(graphics,
                    toScreenX(ax + (bx - ax) * t0, mapSize), toScreenZ(az + (bz - az) * t0, mapSize),
                    toScreenX(ax + (bx - ax) * t1, mapSize), toScreenZ(az + (bz - az) * t1, mapSize),
                    mapSize, color, thickness);
        }
    }

    private void drawWorldPolyline(GuiGraphics graphics, int mapSize, List<Vec3> points,
                                   int color, int thickness) {
        for (int i = 0; i + 1 < points.size(); i++) {
            Vec3 a = points.get(i);
            Vec3 b = points.get(i + 1);
            drawClippedLine(graphics, toScreenX(a.x, mapSize), toScreenZ(a.z, mapSize),
                    toScreenX(b.x, mapSize), toScreenZ(b.z, mapSize), mapSize, color, thickness);
        }
    }

    /** Current live station entry (renames / track point refreshes) matched by station id. */
    private static StationEntry liveStation(StationEntry station) {
        for (StationEntry candidate : BlueprintClientState.stations()) {
            if (candidate.id() != null && candidate.id().equals(station.id())) {
                return candidate;
            }
        }
        return station;
    }

    // ------------------------------------------------------------------
    // Rendering
    // ------------------------------------------------------------------

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        TrackPlanningBlueprintData data = visibleData();
        if (blueprintId == null && data != null) {
            blueprintId = data.id;
        }
        updateButtons(data);
        super.render(graphics, mouseX, mouseY, partialTick);

        int panelX = width - PANEL_WIDTH - 8;
        int mapSize = mapSize();
        rowHits.clear();
        graphics.fill(MAP_X, MAP_Y, MAP_X + mapSize, MAP_Y + mapSize, 0xFF0E1318);

        TrackPlanRange range = data == null ? null : data.range();
        boolean hasStations = data != null && !data.stations.isEmpty() && range != null;
        int hoverMinHeight = 0;
        int hoverMaxHeight = 0;
        boolean hoverHasTerrain = false;
        boolean xeroMap = false;
        if (data == null) {
            graphics.drawCenteredString(font, Component.translatable(
                    "screen.create_oddities.track_planning_blueprint.loading"),
                    MAP_X + mapSize / 2, MAP_Y + mapSize / 2 - 8, 0xFFCCD6DD);
        } else if (!hasStations) {
            graphics.drawCenteredString(font, Component.translatable(
                    "screen.create_oddities.track_planning_blueprint.no_stations"),
                    MAP_X + mapSize / 2, MAP_Y + mapSize / 2 - 8, 0xFFFFFFFF);
        } else {
            updateView(range, mapSize);
            updateStats(data, range);
            int minHeight = statsMin;
            int maxHeight = statsMax;
            hoverHasTerrain = statsHasTerrain;
            hoverMinHeight = minHeight;
            hoverMaxHeight = maxHeight;
            graphics.enableScissor(MAP_X, MAP_Y, MAP_X + mapSize, MAP_Y + mapSize);
            xeroMap = XeroMapBridge.render(graphics, viewCenterX, viewCenterZ, scale, MAP_X, MAP_Y, mapSize,
                    data.terrain.keySet());
            if (!xeroMap) {
                for (var entry : data.terrain.entrySet()) {
                    long key = entry.getKey();
                    int chunkX = ChunkPos.getX(key);
                    int chunkZ = ChunkPos.getZ(key);
                    if (!range.intersectsChunk(chunkX, chunkZ)) {
                        continue;
                    }
                    double chunkScreenX1 = toScreenX(chunkX * 16.0, mapSize);
                    double chunkScreenX2 = toScreenX(chunkX * 16.0 + 16.0, mapSize);
                    double chunkScreenZ1 = toScreenZ(chunkZ * 16.0, mapSize);
                    double chunkScreenZ2 = toScreenZ(chunkZ * 16.0 + 16.0, mapSize);
                    if (chunkScreenX2 < MAP_X || chunkScreenX1 > MAP_X + mapSize
                            || chunkScreenZ2 < MAP_Y || chunkScreenZ1 > MAP_Y + mapSize) {
                        continue;
                    }
                    int[] heights = entry.getValue();
                    for (int sx = 0; sx < 4; sx++) {
                        for (int sz = 0; sz < 4; sz++) {
                            double wx = chunkX * 16.0 + sx * 4.0;
                            double wz = chunkZ * 16.0 + sz * 4.0;
                            int x1 = (int) Math.floor(toScreenX(wx, mapSize));
                            int x2 = (int) Math.ceil(toScreenX(wx + 4.0, mapSize));
                            int z1 = (int) Math.floor(toScreenZ(wz, mapSize));
                            int z2 = (int) Math.ceil(toScreenZ(wz + 4.0, mapSize));
                            if (x2 <= MAP_X || x1 >= MAP_X + mapSize || z2 <= MAP_Y || z1 >= MAP_Y + mapSize) {
                                continue;
                            }
                            graphics.fill(x1, z1, Math.max(x1 + 1, x2), Math.max(z1 + 1, z2),
                                    elevationColor(heights[sx * 4 + sz], minHeight, maxHeight));
                        }
                    }
                }
            }
            // Actual square range outline.
            int rx1 = (int) Math.round(toScreenX(range.minX(), mapSize));
            int rx2 = (int) Math.round(toScreenX(range.maxX(), mapSize));
            int rz1 = (int) Math.round(toScreenZ(range.minZ(), mapSize));
            int rz2 = (int) Math.round(toScreenZ(range.maxZ(), mapSize));
            graphics.fill(rx1, rz1, rx2, rz1 + 1, 0xFFB8CEDC);
            graphics.fill(rx1, rz2 - 1, rx2, rz2, 0xFFB8CEDC);
            graphics.fill(rx1, rz1, rx1 + 1, rz2, 0xFFB8CEDC);
            graphics.fill(rx2 - 1, rz1, rx2, rz2, 0xFFB8CEDC);
            // Existing Create tracks (only in surveyed range chunks), behind planned lines.
            drawExistingRailOverlay(graphics, mapSize);
            // Station markers.
            for (StationEntry station : data.stations) {
                StationEntry liveStation = liveStation(station);
                double wx = liveStation.trackX();
                double wz = liveStation.trackZ();
                int sx = (int) Math.round(toScreenX(wx, mapSize));
                int sz = (int) Math.round(toScreenZ(wz, mapSize));
                if (sx < MAP_X - 8 || sx > MAP_X + mapSize + 8 || sz < MAP_Y - 8 || sz > MAP_Y + mapSize + 8) {
                    continue;
                }
                graphics.fill(sx - 3, sz - 3, sx + 4, sz + 4, 0xFFFFD966);
                graphics.fill(sx - 1, sz - 1, sx + 2, sz + 2, 0xFF5A4A16);
                String name = liveStation.name() == null ? "" : liveStation.name();
                if (!name.isEmpty()) {
                    graphics.drawString(font, name, sx + 6, sz - 4, 0xFFFFE9A8, true);
                }
            }
            // Planned tracks, nodes and the current straight-tool preview.
            drawPlanOverlay(graphics, mapSize, mouseX, mouseY);
            // Current player position and facing direction.
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.player != null) {
                double rawX = toScreenX(minecraft.player.getX(), mapSize);
                double rawZ = toScreenZ(minecraft.player.getZ(), mapSize);
                double markerX = Mth.clamp(rawX, MAP_X + 4, MAP_X + mapSize - 4);
                double markerZ = Mth.clamp(rawZ, MAP_Y + 4, MAP_Y + mapSize - 4);
                int px = (int) Math.round(markerX);
                int pz = (int) Math.round(markerZ);
                double yaw = Math.toRadians(minecraft.player.getYRot());
                double dirX = -Math.sin(yaw);
                double dirZ = Math.cos(yaw);
                for (int step = 4; step <= 11; step++) {
                    int ax = (int) Math.round(px + dirX * step);
                    int az = (int) Math.round(pz + dirZ * step);
                    graphics.fill(ax - 1, az - 1, ax + 1, az + 1, 0xFF1A1A1A);
                }
                for (int step = 4; step <= 10; step++) {
                    int ax = (int) Math.round(px + dirX * step);
                    int az = (int) Math.round(pz + dirZ * step);
                    graphics.fill(ax, az, ax + 1, az + 1, 0xFFFF3B30);
                }
                graphics.fill(px - 4, pz - 4, px + 5, pz + 5, 0xFFFFFFFF);
                graphics.fill(px - 3, pz - 3, px + 4, pz + 4, 0xFFFF3B30);
            }
            graphics.disableScissor();
            graphics.renderOutline(MAP_X, MAP_Y, mapSize, mapSize, 0xFF6B7A86);

            int legendX = MAP_X + mapSize + 10;
            if (hoverHasTerrain && !xeroMap) {
                graphics.drawString(font, Component.translatable(
                                "screen.create_oddities.track_planning_blueprint.surface"),
                        legendX, MAP_Y, 0xFFCBD6DF, true);
                int barLeft = legendX;
                int barTop = MAP_Y + 14;
                int barBottom = MAP_Y + 134;
                int steps = 12;
                for (int i = 0; i < steps; i++) {
                    int y1 = barTop + (barBottom - barTop) * i / steps;
                    int y2 = barTop + (barBottom - barTop) * (i + 1) / steps;
                    int h = (int) Math.round(maxHeight - (maxHeight - minHeight) * i / (double) (steps - 1));
                    graphics.fill(barLeft, y1, barLeft + 8, y2, elevationColor(h, minHeight, maxHeight));
                }
                graphics.drawString(font, String.valueOf(maxHeight), barLeft + 11, barTop - 4, 0xFFCBD6DF, true);
                graphics.drawString(font, String.valueOf(minHeight), barLeft + 11, barBottom - 5, 0xFFCBD6DF, true);
            }
            // Hover readout.
            String status = "";
            if (insideMap(mouseX, mouseY)) {
                double wx = worldXAt(mouseX, mapSize);
                double wz = worldZAt(mouseY, mapSize);
                if (range.contains(wx, wz)) {
                    int blockX = (int) Math.floor(wx);
                    int blockZ = (int) Math.floor(wz);
                    int chunkX = blockX >> 4;
                    int chunkZ = blockZ >> 4;
                    int[] heights = data.terrain.get(ChunkPos.asLong(chunkX, chunkZ));
                    if (xeroMap) {
                        if (heights != null) {
                            status = String.format("X %d  Z %d", blockX, blockZ);
                        } else {
                            status = String.format("X %d  Z %d  |  %s", blockX, blockZ,
                                    tr("screen.create_oddities.track_planning_blueprint.unsurveyed"));
                        }
                    } else if (heights != null) {
                        int localX = Math.floorMod(blockX, 16);
                        int localZ = Math.floorMod(blockZ, 16);
                        int h = heights[(localX / 4) * 4 + (localZ / 4)];
                        status = String.format("X %d  Z %d  |  %s %d", blockX, blockZ,
                                tr("screen.create_oddities.track_planning_blueprint.surface"), h);
                    } else {
                        status = String.format("X %d  Z %d  |  %s", blockX, blockZ,
                                tr("screen.create_oddities.track_planning_blueprint.unsurveyed"));
                    }
                } else {
                    status = String.format("%s  (%.0f, %.0f)",
                            tr("screen.create_oddities.track_planning_blueprint.outside"), wx, wz);
                }
            }
            if (!status.isEmpty()) {
                graphics.drawString(font, status, MAP_X + 2, MAP_Y + mapSize + 4, 0xFFCCD6DD, true);
            }
            if (data.surveying) {
                graphics.drawString(font, Component.translatable(
                                "screen.create_oddities.track_planning_blueprint.survey.hint"),
                        MAP_X + 2, MAP_Y + mapSize + 15, 0xFFFFD27F, true);
            }
        }

        if (tab == Tab.STATIONS) {
            renderStationPanel(graphics, data, panelX);
        } else {
            renderPlanPanel(graphics, data, panelX, mouseX, mouseY);
        }
    }

    private void renderStationPanel(GuiGraphics graphics, TrackPlanningBlueprintData data, int panelX) {
        int listTop = MAP_Y + 22;
        int listBottom = Math.max(listTop + 12, height - 68);
        int rowHeight = 12;
        int visibleRows = Math.max(1, (listBottom - listTop) / rowHeight);
        List<StationEntry> available = BlueprintClientState.stations();
        String q = query.trim().toLowerCase(Locale.ROOT);
        List<StationEntry> filtered = new ArrayList<>();
        for (StationEntry station : available) {
            String name = station.name() == null ? "" : station.name();
            if (q.isEmpty() || name.toLowerCase(Locale.ROOT).contains(q)) {
                filtered.add(station);
            }
        }
        stationScroll = Mth.clamp(stationScroll, 0, Math.max(0, filtered.size() - visibleRows));
        for (int i = 0; i < visibleRows; i++) {
            int index = stationScroll + i;
            if (index >= filtered.size()) {
                break;
            }
            StationEntry station = filtered.get(index);
            int y = listTop + i * rowHeight;
            boolean added = data != null && data.stations.stream().anyMatch(s -> s.id().equals(station.id()));
            String name = station.name() == null || station.name().isEmpty() ? "(unnamed)" : station.name();
            int maxNameWidth = PANEL_WIDTH - 42;
            if (font.width(name) > maxNameWidth) {
                name = font.plainSubstrByWidth(name, maxNameWidth - 6) + "..";
            }
            graphics.drawString(font, name, panelX, y, added ? 0xFF9BD7A8 : 0xFFE6EDF3, false);
            String tag = tr(added
                    ? "screen.create_oddities.track_planning_blueprint.remove"
                    : "screen.create_oddities.track_planning_blueprint.add");
            graphics.drawString(font, tag, panelX + PANEL_WIDTH - font.width(tag), y,
                    added ? 0xFFFFC66D : 0xFF8FD3FF, false);
            rowHits.add(new RowHit(panelX, y - 1, PANEL_WIDTH, rowHeight, station, added));
        }
        if (filtered.isEmpty()) {
            graphics.drawString(font, Component.translatable(
                    "screen.create_oddities.track_planning_blueprint.no_match"),
                    panelX, listTop, 0xFF8A949B, false);
        }
    }

    private void renderPlanPanel(GuiGraphics graphics, TrackPlanningBlueprintData data, int panelX,
                                 int mouseX, int mouseY) {
        if (draft == null) {
            return;
        }
        boolean hasStations = !draft.stations.isEmpty() && draft.range() != null;
        graphics.drawString(font, tr("screen.create_oddities.track_planning_blueprint.height.label"),
                panelX, HEIGHT_ROW_Y + 4, 0xFFBFD4E2, false);
        if (!hasStations) {
            graphics.drawString(font, tr("screen.create_oddities.track_planning_blueprint.no_stations"),
                    panelX, INFO1_Y, 0xFFB8C4CC, false);
            return;
        }
        // The right panel always shows the current tool's usage hint, whether or
        // not a node/segment/curve is selected or a preview is active.
        String toolHint = tr(tool == Tool.STRAIGHT
                ? "screen.create_oddities.track_planning_blueprint.line.hint.straight"
                : tool == Tool.CURVE
                ? "screen.create_oddities.track_planning_blueprint.line.hint.curve"
                : tool == Tool.RAMP
                ? "screen.create_oddities.track_planning_blueprint.line.hint.ramp"
                : "screen.create_oddities.track_planning_blueprint.line.hint.select");
        List<String> toolHintLines = wrapText(toolHint, PANEL_WIDTH);
        int hintLineHeight = 11;
        for (int i = 0; i < toolHintLines.size(); i++) {
            graphics.drawString(font, toolHintLines.get(i), panelX, INFO1_Y + i * hintLineHeight,
                    0xFFBFD4E2, false);
        }
        int hintExtra = Math.max(0, toolHintLines.size() - 1) * hintLineHeight;
        TrackPlan.PlanNode selNode = selectedNode();
        TrackPlan.PlanSegment selSegment = selectedSegmentId == null ? null : draft.plan.findSegment(selectedSegmentId);
        TrackPlan.PlanCurve selCurve = selectedCurveId == null ? null : draft.plan.findCurve(selectedCurveId);
        String info1;
        String info2 = "";
        // info1/info2 are shown as a floating label near the node/segment they
        // describe (or near the cursor while previewing), not in this panel.
        double infoAnchorX = mouseX;
        double infoAnchorY = mouseY;
        int infoMapSize = mapSize();
        // Tool usage hints stay in the right panel; object/preview information
        // follows the node/segment/cursor as a floating label on the map.
        boolean infoIsHint = false;
        CurvePreview activeCurvePreview = null;
        int[] activeAlignedCost = null;
        if (pendingStart != null) {
            info1 = tr("screen.create_oddities.track_planning_blueprint.line.pending",
                    (int) Math.floor(pendingStart.x), (int) Math.floor(pendingStart.z), pendingStart.y);
            if (insideMap(mouseX, mouseY)) {
                Preview preview = computePreview(mouseX, mouseY);
                if (preview != null) {
                    info1 = info1 + tr("screen.create_oddities.track_planning_blueprint.line.end",
                            (int) Math.floor(preview.x()), (int) Math.floor(preview.z()), preview.y());
                    if (preview.error() != null) {
                        info2 = tr("screen.create_oddities.track_planning_blueprint.line.preview_invalid",
                                tr(TrackPlan.errorKey(preview.error())));
                    } else {
                        TrackPlan.Direction pdir = TrackPlan.DIRECTIONS.get(
                                preview.geometry().directionIndex());
                        String ptype = tr(pdir.longTrack()
                                ? "screen.create_oddities.track_planning_blueprint.type.longshort"
                                : "screen.create_oddities.track_planning_blueprint.type.ordinary");
                        info2 = tr("screen.create_oddities.track_planning_blueprint.line.preview",
                                pdir.abbreviation(), ptype, Math.round(preview.geometry().length()),
                                preview.geometry().steps());
                    }
                }
            }
        } else if ((tool == Tool.CURVE || tool == Tool.RAMP) && curveStart != null) {
            CurveSnap hoverSnap = insideMap(mouseX, mouseY) ? findCurveSnapAt(mouseX, mouseY) : null;
            double[] endAxisNow = hoverSnap == null ? firstAxis(curveStart) : secondAxis(curveStart, hoverSnap);
            info1 = tr("screen.create_oddities.track_planning_blueprint.curve.pending",
                    formatCoord(curveStart.x()), formatCoord(curveStart.z()), axisLabel(endAxisNow[0], endAxisNow[1]));
            if (insideMap(mouseX, mouseY)) {
                CurveSnap snap = hoverSnap;
                if (snap == null) {
                    info2 = tr("screen.create_oddities.track_planning_blueprint.curve.snap_hint");
                } else {
                    CurvePreview preview = computeActivePreview(curveStart, snap);
                    if (preview != null) {
                        if (preview.error() != null) {
                            info2 = tr("screen.create_oddities.track_planning_blueprint.curve.preview_invalid",
                                    tr(TrackPlan.errorKey(preview.error())));
                        } else {
                            if (tool == Tool.RAMP) {
                                info2 = rampPreviewText(preview);
                            } else {
                                info2 = tr("screen.create_oddities.track_planning_blueprint.curve.preview",
                                        formatNum(preview.distance()), TrackCurveGeometry.maxPlacementLength(),
                                        formatRadius(preview.placement().info().radius()));
                            }
                            activeCurvePreview = preview;
                            activeAlignedCost = alignedExtentBlocks(preview.placement());
                            if (preview.placement().end1Extent() + preview.placement().end2Extent() > 0) {
                                info2 = info2 + tr("screen.create_oddities.track_planning_blueprint.curve.aligned",
                                        activeAlignedCost[0] + activeAlignedCost[1]);
                            }
                        }
                    }
                }
            }
        } else if (selCurve != null) {
            TrackPlan.PlanNode cf = draft.plan.findNode(selCurve.from);
            TrackPlan.PlanNode ct = draft.plan.findNode(selCurve.to);
            if (cf != null && ct != null) {
                infoAnchorX = toScreenX((cf.x + ct.x) * 0.5, infoMapSize);
                infoAnchorY = toScreenZ((cf.z + ct.z) * 0.5, infoMapSize);
            }
            TrackCurveGeometry.Info ci = TrackCurveGeometry.analyze(selCurve, cf, ct);
            if (ci.valid()) {
                if (cf != null && ct != null && Math.abs(cf.y - ct.y) > 1.0E-6) {
                    double dx = ct.x - cf.x;
                    double dz = ct.z - cf.z;
                    double horizontal = Math.hypot(dx, dz);
                    double distance3d = Math.sqrt(horizontal * horizontal + (ct.y - cf.y) * (ct.y - cf.y));
                    String slope = slopeText(cf.y, ct.y, horizontal);
                    boolean straight = isHorizontalProjectionStraight(
                            TrackCurveGeometry.connection(selCurve, cf, ct),
                            new Vec3(cf.x, cf.y, cf.z), new Vec3(ct.x, ct.y, ct.z));
                    info1 = tr("screen.create_oddities.track_planning_blueprint.ramp.info1",
                            Math.round(ci.length()), ci.trackCost());
                    if (straight) {
                        info2 = tr("screen.create_oddities.track_planning_blueprint.ramp.preview_straight",
                                formatNum(distance3d), TrackCurveGeometry.maxPlacementLength(), slope);
                    } else {
                        info2 = tr("screen.create_oddities.track_planning_blueprint.ramp.preview_turn",
                                formatNum(distance3d), TrackCurveGeometry.maxPlacementLength(),
                                formatRadius(ci.radius()), slope);
                    }
                } else {
                    info1 = tr("screen.create_oddities.track_planning_blueprint.curve.info1",
                            Math.round(ci.length()), ci.trackCost());
                    info2 = tr("screen.create_oddities.track_planning_blueprint.curve.info2",
                            formatRadius(ci.radius()), formatNum(Math.hypot(ct.x - cf.x, ct.z - cf.z)),
                            TrackCurveGeometry.maxPlacementLength());
                }
            } else {
                info1 = tr("screen.create_oddities.track_planning_blueprint.curve.selected_invalid",
                        tr(TrackPlan.errorKey(ci.error())));
            }
        } else if (selNode != null) {
            infoAnchorX = toScreenX(selNode.x, infoMapSize);
            infoAnchorY = toScreenZ(selNode.z, infoMapSize);
            info1 = tr("screen.create_oddities.track_planning_blueprint.line.node",
                    (int) Math.floor(selNode.x), (int) Math.floor(selNode.z), selNode.y);
        } else if (selSegment != null) {
            TrackPlan.PlanNode segFrom = draft.plan.findNode(selSegment.from);
            TrackPlan.PlanNode segTo = draft.plan.findNode(selSegment.to);
            if (segFrom != null && segTo != null) {
                infoAnchorX = toScreenX((segFrom.x + segTo.x) * 0.5, infoMapSize);
                infoAnchorY = toScreenZ((segFrom.z + segTo.z) * 0.5, infoMapSize);
            }
            TrackPlan.SegmentGeometry geometry = draft.plan.analyze(selSegment);
            if (geometry.valid()) {
                TrackPlan.PlanNode from = draft.plan.findNode(selSegment.from);
                TrackPlan.Direction dir = TrackPlan.DIRECTIONS.get(geometry.directionIndex());
                String type = tr(dir.longTrack()
                        ? "screen.create_oddities.track_planning_blueprint.type.long"
                        : "screen.create_oddities.track_planning_blueprint.type.ordinary");
                info1 = tr("screen.create_oddities.track_planning_blueprint.line.segment",
                        dir.abbreviation(), type, geometry.steps(), (double) Math.round(geometry.length()),
                        from == null ? 0.0 : from.y);
            } else {
                info1 = tr("screen.create_oddities.track_planning_blueprint.line.segment_invalid",
                        tr(TrackPlan.errorKey(geometry.error())));
            }
        } else {
            infoIsHint = true;
            info1 = tr(tool == Tool.STRAIGHT
                    ? "screen.create_oddities.track_planning_blueprint.line.hint.straight"
                    : tool == Tool.CURVE
                    ? "screen.create_oddities.track_planning_blueprint.line.hint.curve"
                    : tool == Tool.RAMP
                    ? "screen.create_oddities.track_planning_blueprint.line.hint.ramp"
                    : "screen.create_oddities.track_planning_blueprint.line.hint.select");
        }
        if (!infoIsHint) {
            drawTrackInfoOverlay(graphics, info1, info2, infoAnchorX, infoAnchorY, infoMapSize);
        }

        TrackPlan.CostEstimate baseCost = fullCostEstimate(draft.plan);
        TrackPlan.CostEstimate cost = baseCost;
        if (activeCurvePreview != null && activeAlignedCost != null) {
            CreateCurvePlacement.Result placement = activeCurvePreview.placement();
            int previewCurve = curvedTrackCostExcludingWorld(placement.curve(),
                    placement.info().length(), placement.info().trackCost());
            cost = new TrackPlan.CostEstimate(
                    baseCost.normalBlocks() + previewCurve + activeAlignedCost[0],
                    baseCost.longBlocks() + activeAlignedCost[1],
                    baseCost.invalidSegments());
        }
        graphics.drawString(font, tr("screen.create_oddities.track_planning_blueprint.cost",
                cost.normalBlocks(), cost.longBlocks()), panelX, COST_Y + hintExtra, 0xFFD9E8F2, false);
        String stateText;
        int stateColor;
        if (pendingSave) {
            stateText = tr("screen.create_oddities.track_planning_blueprint.save.saving");
            stateColor = 0xFFFFD27F;
        } else if (dirty) {
            stateText = tr("screen.create_oddities.track_planning_blueprint.state.dirty", draft.planRevision);
            stateColor = 0xFFFFC66D;
        } else {
            stateText = tr("screen.create_oddities.track_planning_blueprint.state.clean", draft.planRevision);
            stateColor = 0xFF9BD7A8;
        }
        graphics.drawString(font, stateText, panelX, STATE_Y + hintExtra, stateColor, false);

        String planError = validateDraftPlan();
        if (planError != null) {
            graphics.drawString(font, font.plainSubstrByWidth(tr(planError), PANEL_WIDTH),
                    panelX, PLAN_ERR_Y + hintExtra, 0xFFFF6B6B, false);
        }

        String message = "";
        int messageColor = 0xFFBFD4E2;
        long now = System.currentTimeMillis();
        if (!localMessageKey.isEmpty() && now < localMessageUntil) {
            message = tr(localMessageKey);
            messageColor = 0xFFFFC66D;
        }
        long resultTime = BlueprintClientState.lastPlanMessageTime();
        if (resultTime > 0 && now - resultTime < 6000L && !BlueprintClientState.lastPlanMessageKey().isEmpty()) {
            message = tr(BlueprintClientState.lastPlanMessageKey());
            messageColor = BlueprintClientState.lastPlanSaveSuccess() ? 0xFF9BD7A8 : 0xFFFF6B6B;
        }
        if (!message.isEmpty()) {
            graphics.drawString(font, font.plainSubstrByWidth(message, PANEL_WIDTH),
                    panelX, MSG_Y + hintExtra, messageColor, false);
        }
    }

    /**
     * Shows the current node / segment / curve / preview information as a small
     * floating label next to the node or track segment it belongs to (or next
     * to the cursor while previewing), instead of stacking it in the side panel.
     * The label is clamped so it always stays on screen.
     */
    private void drawTrackInfoOverlay(GuiGraphics graphics, String line1, String line2,
                                      double rawAnchorX, double rawAnchorY, int mapSize) {
        boolean has1 = line1 != null && !line1.isEmpty();
        boolean has2 = line2 != null && !line2.isEmpty();
        if (!has1 && !has2) {
            return;
        }
        int mapMinX = MAP_X;
        int mapMinY = MAP_Y;
        int mapMaxX = MAP_X + mapSize;
        int mapMaxY = MAP_Y + mapSize;
        // The cursor anchor (preview) is clamped to the map rectangle, so moving
        // the mouse outside the map keeps the label parked at the map edge
        // instead of wandering over the side panel.
        double anchorX = Mth.clamp(rawAnchorX, mapMinX, mapMaxX);
        double anchorY = Mth.clamp(rawAnchorY, mapMinY, mapMaxY);
        int padX = 5;
        int padY = 3;
        int lineHeight = 10;
        int maxInnerWidth = Math.max(24, mapSize - 8 - padX * 2);
        List<String> wrapped = new ArrayList<>();
        List<String> wrappedFirst = new ArrayList<>();
        if (has1) {
            wrappedFirst = wrapText(line1, maxInnerWidth);
            wrapped.addAll(wrappedFirst);
        }
        if (has2) {
            wrapped.addAll(wrapText(line2, maxInnerWidth));
        }
        if (wrapped.isEmpty()) {
            return;
        }
        int maxTextWidth = 0;
        for (String part : wrapped) {
            maxTextWidth = Math.max(maxTextWidth, font.width(part));
        }
        int boxWidth = Math.min(maxTextWidth + padX * 2, Math.max(16, mapSize - 8));
        int boxHeight = padY * 2 + wrapped.size() * lineHeight;
        int boxX = (int) Math.round(anchorX) + 10;
        int boxY = (int) Math.round(anchorY) + 8;
        if (boxX + boxWidth > mapMaxX - 4) {
            boxX = (int) Math.round(anchorX) - boxWidth - 10;
        }
        boxX = Mth.clamp(boxX, mapMinX + 4, Math.max(mapMinX + 4, mapMaxX - 4 - boxWidth));
        if (boxY + boxHeight > mapMaxY - 4) {
            boxY = (int) Math.round(anchorY) - boxHeight - 8;
        }
        boxY = Mth.clamp(boxY, mapMinY + 4, Math.max(mapMinY + 4, mapMaxY - 4 - boxHeight));
        graphics.fill(boxX - 1, boxY - 1, boxX + boxWidth + 1, boxY + boxHeight + 1, 0x6E0A1016);
        graphics.fill(boxX, boxY, boxX + boxWidth, boxY + boxHeight, 0x560E1318);
        int textX = boxX + padX;
        int textY = boxY + padY;
        for (int i = 0; i < wrapped.size(); i++) {
            int color = i < wrappedFirst.size() ? 0xFFE3EEF7 : 0xFFCFDDE8;
            graphics.drawString(font, wrapped.get(i), textX, textY + i * lineHeight, color, true);
        }
    }

    /**
     * Splits text into lines that fit maxWidth pixels, breaking after spaces or
     * Chinese/English punctuation when possible and otherwise between characters.
     * Keeps long hint/info text fully visible instead of truncating it.
     */
    private List<String> wrapText(String text, int maxWidth) {
        List<String> lines = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return lines;
        }
        int widthLimit = Math.max(8, maxWidth);
        int start = 0;
        int length = text.length();
        while (start < length) {
            int end = start + 1;
            int lastBreak = -1;
            while (end <= length && font.width(text.substring(start, end)) <= widthLimit) {
                char c = text.charAt(end - 1);
                if (c == ' ' || c == '\uff0c' || c == '\uff1b' || c == '\u3002' || c == ',' || c == ';' || c == '\u3001') {
                    lastBreak = end;
                }
                end++;
            }
            int cut;
            if (end > length) {
                cut = length;
            } else if (lastBreak > start) {
                cut = lastBreak;
            } else {
                cut = Math.max(start + 1, end - 1);
            }
            String part = text.substring(start, cut).trim();
            if (!part.isEmpty()) {
                lines.add(part);
            }
            start = cut;
            while (start < length && text.charAt(start) == ' ') {
                start++;
            }
        }
        return lines;
    }

    private void drawExistingRailOverlay(GuiGraphics graphics, int mapSize) {
        if (draft == null || draft.range() == null || railData.polylines().isEmpty()) {
            return;
        }
        TrackPlanRange range = draft.range();
        for (ClientRailMapData.Polyline line : railData.polylines()) {
            List<Vec3> points = line.points();
            for (int i = 0; i + 1 < points.size(); i++) {
                Vec3 a = points.get(i);
                Vec3 b = points.get(i + 1);
                double midX = (a.x + b.x) * 0.5;
                double midZ = (a.z + b.z) * 0.5;
                int bx = (int) Math.floor(midX);
                int bz = (int) Math.floor(midZ);
                if (!range.contains(midX, midZ)
                        || !draft.terrain.containsKey(ChunkPos.asLong(bx >> 4, bz >> 4))) {
                    continue;
                }
                double ax = toScreenX(a.x, mapSize);
                double az = toScreenZ(a.z, mapSize);
                double bx2 = toScreenX(b.x, mapSize);
                double bz2 = toScreenZ(b.z, mapSize);
                drawClippedLine(graphics, ax, az, bx2, bz2, mapSize, 0xFFD0D8E0, 2);
            }
        }
    }

    private void drawPlanOverlay(GuiGraphics graphics, int mapSize, int mouseX, int mouseY) {
        if (draft == null || draft.stations.isEmpty() || draft.range() == null) {
            return;
        }
        TrackPlanRange range = draft.range();
        // Planned Bezier curves (drawn with Create's own curve geometry).
        for (TrackPlan.PlanCurve curve : draft.plan.curves) {
            TrackPlan.PlanNode a = draft.plan.findNode(curve.from);
            TrackPlan.PlanNode b = draft.plan.findNode(curve.to);
            if (a == null || b == null) {
                continue;
            }
            if (!range.contains(a.x, a.z) && !range.contains(b.x, b.z)) {
                continue;
            }
            TrackCurveGeometry.Info info = TrackCurveGeometry.analyze(curve, a, b);
            int color = info.valid() ? 0xFFFF7FC0 : 0xFFFF4040;
            drawCurvePolyline(graphics, mapSize, curve, a, b, color, 2, curve.id.equals(selectedCurveId));
        }
        // Draw segments (valid = pink/unbuilt-non-aligned for now; invalid = red).
        for (TrackPlan.PlanSegment segment : draft.plan.segments) {
            TrackPlan.PlanNode a = draft.plan.findNode(segment.from);
            TrackPlan.PlanNode b = draft.plan.findNode(segment.to);
            if (a == null || b == null) {
                continue;
            }
            if (!range.contains(a.x, a.z) && !range.contains(b.x, b.z)) {
                continue;
            }
            TrackPlan.SegmentGeometry geometry = draft.plan.analyze(segment);
            int color = geometry.valid() ? 0xFF66E08A : 0xFFFF4040;
            int drawColor = segment.id.equals(selectedSegmentId) ? 0xFFFFFFFF : color;
            if (geometry.valid()) {
                TrackPlan.Direction dir = TrackPlan.DIRECTIONS.get(geometry.directionIndex());
                drawPlannedStraightExcludingWorld(graphics, mapSize, a.x, a.z,
                        dir.stepX(), dir.stepZ(), geometry.steps(), drawColor, 2);
            } else {
                double ax = toScreenX(a.x, mapSize);
                double az = toScreenZ(a.z, mapSize);
                double bx = toScreenX(b.x, mapSize);
                double bz = toScreenZ(b.z, mapSize);
                drawClippedLine(graphics, ax, az, bx, bz, mapSize, drawColor, 2);
            }
        }
        // Straight track block centres are nodes implicitly (every block of an
        // aligned line is snappable), so no endpoint markers are drawn. Only
        // the explicitly selected node gets a temporary highlight.
        TrackPlan.PlanNode selectedNode = selectedNodeId == null ? null : draft.plan.findNode(selectedNodeId);
        if (selectedNode != null && range.contains(selectedNode.x, selectedNode.z)) {
            int sx = (int) Math.round(toScreenX(selectedNode.x, mapSize));
            int sz = (int) Math.round(toScreenZ(selectedNode.z, mapSize));
            if (sx >= MAP_X - 4 && sx <= MAP_X + mapSize + 4
                    && sz >= MAP_Y - 4 && sz <= MAP_Y + mapSize + 4) {
                graphics.fill(sx - 5, sz - 5, sx + 5, sz + 5, 0xCC000000);
                graphics.fill(sx - 4, sz - 4, sx + 4, sz + 4, 0xFFFFFF66);
            }
        }
        // Pending start marker
        if (pendingStart != null) {
            int sx = (int) Math.round(toScreenX(pendingStart.x, mapSize));
            int sz = (int) Math.round(toScreenZ(pendingStart.z, mapSize));
            if (sx >= MAP_X - 4 && sx <= MAP_X + mapSize + 4 && sz >= MAP_Y - 4 && sz <= MAP_Y + mapSize + 4) {
                graphics.fill(sx - 5, sz - 5, sx + 5, sz + 5, 0xCC000000);
                graphics.fill(sx - 4, sz - 4, sx + 4, sz + 4, 0xFFFFD966);
            }
            if (insideMap(mouseX, mouseY)) {
                Preview preview = computePreview(mouseX, mouseY);
                if (preview != null) {
                    double px = toScreenX(pendingStart.x, mapSize);
                    double pz = toScreenZ(pendingStart.z, mapSize);
                    double ex = toScreenX(preview.x(), mapSize);
                    double ez = toScreenZ(preview.z(), mapSize);
                    int color = preview.error() == null ? 0xFF8CF0A8 : 0xFFFF3030;
                    drawClippedLine(graphics, px, pz, ex, ez, mapSize, color, 2);
                    int sx2 = (int) Math.round(ex);
                    int sz2 = (int) Math.round(ez);
                    if (sx2 >= MAP_X - 4 && sx2 <= MAP_X + mapSize + 4
                            && sz2 >= MAP_Y - 4 && sz2 <= MAP_Y + mapSize + 4) {
                        graphics.fill(sx2 - 3, sz2 - 3, sx2 + 3, sz2 + 3, 0xCC000000);
                        graphics.fill(sx2 - 2, sz2 - 2, sx2 + 2, sz2 + 2, color);
                    }
                }
            }
        } else if (tab == Tab.PLAN && tool == Tool.STRAIGHT && insideMap(mouseX, mouseY)) {
            // Persistent cursor planning point: follows the mouse and snaps to
            // any existing/planned aligned-track node; clicking uses this point.
            HoverPoint hover = computeHoverPoint(mouseX, mouseY);
            if (hover != null) {
                int sx = (int) Math.round(toScreenX(hover.x(), mapSize));
                int sz = (int) Math.round(toScreenZ(hover.z(), mapSize));
                int color = !hover.valid() ? 0xFFFF5A5A : (hover.snapped() ? 0xFF66E0FF : 0xFFFFE07A);
                graphics.fill(sx - 4, sz - 4, sx + 5, sz + 5, 0xCC000000);
                graphics.fill(sx - 3, sz - 3, sx + 4, sz + 4, color);
            }
        }
        if (tab == Tab.PLAN && (tool == Tool.CURVE || tool == Tool.RAMP) && insideMap(mouseX, mouseY)) {
            CurveSnap snap = findCurveSnapAt(mouseX, mouseY);
            if (curveStart != null) {
                int ssx = (int) Math.round(toScreenX(curveStart.x(), mapSize));
                int ssz = (int) Math.round(toScreenZ(curveStart.z(), mapSize));
                graphics.fill(ssx - 5, ssz - 5, ssx + 5, ssz + 5, 0xCC000000);
                graphics.fill(ssx - 4, ssz - 4, ssx + 4, ssz + 4, 0xFF66E0FF);
                if (snap != null) {
                    CurvePreview preview = computeActivePreview(curveStart, snap);
                    if (preview != null) {
                        int ex = (int) Math.round(toScreenX(snap.x(), mapSize));
                        int ez = (int) Math.round(toScreenZ(snap.z(), mapSize));
                        if (preview.error() == null && preview.placement() != null) {
                            CreateCurvePlacement.Result placement = preview.placement();
                            try {
                                // Lead-in straight blocks (Create's aligned extents): green,
                                // with parts already present as existing world rails removed.
                                if (placement.end1Extent() > 0) {
                                    drawPlannedStraightExcludingWorld(graphics, mapSize,
                                            placement.pos1().getX() + 0.5, placement.pos1().getZ() + 0.5,
                                            (int) Math.round(placement.a1x()), (int) Math.round(placement.a1z()),
                                            placement.end1Extent(), 0xFF66E08A, 2);
                                }
                                if (placement.end2Extent() > 0) {
                                    drawPlannedStraightExcludingWorld(graphics, mapSize,
                                            placement.pos2().getX() + 0.5, placement.pos2().getZ() + 0.5,
                                            (int) Math.round(placement.a2x()), (int) Math.round(placement.a2z()),
                                            placement.end2Extent(), 0xFF66E08A, 2);
                                }
                                Vec3 c1 = new Vec3(placement.target1().getX() + 0.5,
                                        placement.target1().getY(), placement.target1().getZ() + 0.5);
                                Vec3 c2 = new Vec3(placement.target2().getX() + 0.5,
                                        placement.target2().getY(), placement.target2().getZ() + 0.5);
                                drawWorldPolyline(graphics, mapSize,
                                        TrackCurveGeometry.polyline(placement.curve(), c1, c2),
                                        0xFFFF9BCB, 2);
                            } catch (Throwable ignored) {
                            }
                            graphics.fill(ex - 4, ez - 4, ex + 5, ez + 5, 0xCC000000);
                            graphics.fill(ex - 3, ez - 3, ex + 4, ez + 4, 0xFFFF9BCB);
                        } else {
                            graphics.fill(ex - 4, ez - 4, ex + 5, ez + 5, 0xCC000000);
                            graphics.fill(ex - 3, ez - 3, ex + 4, ez + 4, 0xFFFF3030);
                        }
                    }
                }
            } else if (snap != null) {
                int sx = (int) Math.round(toScreenX(snap.x(), mapSize));
                int sz = (int) Math.round(toScreenZ(snap.z(), mapSize));
                boolean snapped = Math.hypot(snap.axisX(), snap.axisZ()) > 1.0E-9;
                int hoverColor = snapped ? 0xFF66E0FF : 0xFFFFE07A;
                graphics.fill(sx - 5, sz - 5, sx + 6, sz + 6, 0xCC000000);
                graphics.fill(sx - 4, sz - 4, sx + 5, sz + 5, hoverColor);
                graphics.fill(sx - 1, sz - 1, sx + 2, sz + 2, 0xFF14323C);
            }
        }
    }

    private static void drawClippedLine(GuiGraphics graphics, double x0, double y0, double x1, double y1,
                                        int mapSize, int color, int thickness) {
        double minX = MAP_X;
        double minY = MAP_Y;
        double maxX = MAP_X + mapSize;
        double maxY = MAP_Y + mapSize;
        double dx = x1 - x0;
        double dy = y1 - y0;
        double t0 = 0.0;
        double t1 = 1.0;
        double[] p = {-dx, dx, -dy, dy};
        double[] q = {x0 - minX, maxX - x0, y0 - minY, maxY - y0};
        for (int i = 0; i < 4; i++) {
            if (Math.abs(p[i]) < 1.0E-9) {
                if (q[i] < 0.0) {
                    return;
                }
            } else {
                double r = q[i] / p[i];
                if (p[i] < 0.0) {
                    t0 = Math.max(t0, r);
                } else {
                    t1 = Math.min(t1, r);
                }
            }
        }
        if (t0 > t1) {
            return;
        }
        int sx0 = (int) Math.round(x0 + t0 * dx);
        int sy0 = (int) Math.round(y0 + t0 * dy);
        int sx1 = (int) Math.round(x0 + t1 * dx);
        int sy1 = (int) Math.round(y0 + t1 * dy);
        drawLine(graphics, sx0, sy0, sx1, sy1, color, thickness);
    }

    private static void drawLine(GuiGraphics graphics, int x0, int y0, int x1, int y1, int color, int thickness) {
        int dx = Math.abs(x1 - x0);
        int dy = Math.abs(y1 - y0);
        int steps = Math.max(dx, dy);
        if (steps == 0) {
            int half = thickness / 2;
            graphics.fill(x0 - half, y0 - half, x0 - half + thickness, y0 - half + thickness, color);
            return;
        }
        for (int i = 0; i <= steps; i++) {
            double t = i / (double) steps;
            int x = (int) Math.round(x0 + (x1 - x0) * t);
            int y = (int) Math.round(y0 + (y1 - y0) * t);
            int half = thickness / 2;
            graphics.fill(x - half, y - half, x - half + thickness, y - half + thickness, color);
        }
    }

    // ------------------------------------------------------------------
    // Input handling
    // ------------------------------------------------------------------

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        TrackPlanningBlueprintData data = visibleData();
        if (data == null || draft == null) {
            return false;
        }
        // Range validation only concerns map interactions. A blueprint with no
        // station yet has range() == null, but its station list on the right
        // must stay clickable so the first station can be added at all.
        boolean hasRange = data.range() != null;
        if (hasRange && insideMap(mouseX, mouseY) && (button == 1 || button == 2)) {
            panning = true;
            panButton = button;
            panMoved = false;
            panStartX = mouseX;
            panStartY = mouseY;
            return true;
        }
        if (button != 0) {
            return false;
        }
        if (hasRange && insideMap(mouseX, mouseY)) {
            if (tab == Tab.STATIONS) {
                panning = true;
                panButton = 0;
                panMoved = false;
                panStartX = mouseX;
                panStartY = mouseY;
                return true;
            }
            if (tab == Tab.PLAN && draft.stations.isEmpty()) {
                return true;
            }
            if (tab == Tab.PLAN) {
                if (tool == Tool.SELECT) {
                    UUID nodeHit = findNodeAt(mouseX, mouseY);
                    if (nodeHit != null) {
                        selectedNodeId = nodeHit;
                        selectedSegmentId = null;
                        selectedCurveId = null;
                        // Curve-only anchors on existing tracks stay fixed; nodes shared
                        // with planned straight segments keep the existing 16-way drag.
                        draggingNodeId = nodeHasStraight(nodeHit) ? nodeHit : null;
                        dragUndoPushed = false;
                        refreshHeightTarget(true);
                        return true;
                    }
                    UUID segmentHit = findSegmentAt(mouseX, mouseY);
                    if (segmentHit != null) {
                        selectedSegmentId = segmentHit;
                        selectedNodeId = null;
                        selectedCurveId = null;
                        refreshHeightTarget(true);
                        return true;
                    }
                    UUID curveHit = findCurveAt(mouseX, mouseY);
                    if (curveHit != null) {
                        selectedCurveId = curveHit;
                        selectedNodeId = null;
                        selectedSegmentId = null;
                        refreshHeightTarget(true);
                        return true;
                    }
                    selectedNodeId = null;
                    selectedSegmentId = null;
                    selectedCurveId = null;
                    refreshHeightTarget(true);
                    panning = true;
                    panButton = 0;
                    panMoved = false;
                    panStartX = mouseX;
                    panStartY = mouseY;
                    return true;
                }
                if (tool == Tool.CURVE || tool == Tool.RAMP) {
                    CurveSnap snap = findCurveSnapAt(mouseX, mouseY);
                    if (snap == null) {
                        localMessage(TrackPlan.errorKey("unsurveyed"));
                        return true;
                    }
                    if (curveStart == null) {
                        curveStart = snap;
                        curveEndTurn = 0;
                        pendingStart = null;
                        selectedNodeId = null;
                        selectedSegmentId = null;
                        selectedCurveId = null;
                        refreshHeightTarget(true);
                    } else {
                        commitCurveClick(mouseX, mouseY);
                    }
                    return true;
                }
                // Straight tool: press+drag auto-snaps to the nearest of 16
                // directions; a plain click leaves the start pending for a
                // second click (click-click mode also works).
                if (pendingStart == null) {
                    PendingStart start = snapStartAt(mouseX, mouseY);
                    if (start != null) {
                        pendingStart = start;
                        straightDragging = true;
                        straightPressX = mouseX;
                        straightPressY = mouseY;
                        selectedNodeId = null;
                        selectedSegmentId = null;
                        refreshHeightTarget(true);
                    }
                } else {
                    commitStraightClick(mouseX, mouseY);
                }
                return true;
            }
        }
        for (RowHit hit : rowHits) {
            if (mouseX >= hit.x() && mouseX < hit.x() + hit.w()
                    && mouseY >= hit.y() && mouseY < hit.y() + hit.h()) {
                sendAction(hit.added() ? BlueprintActionPayload.REMOVE_STATION
                                : BlueprintActionPayload.ADD_STATION,
                        hit.station().id().toString());
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (straightDragging && pendingStart != null) {
            return true;
        }
        if (draggingNodeId != null && draft != null) {
            int mapSize = mapSize();
            double wx = worldXAt(mouseX, mapSize);
            double wz = worldZAt(mouseY, mapSize);
            double[] snapped = snapDraggedNode(draggingNodeId, wx, wz);
            TrackPlan.PlanNode node = draft.plan.findNode(draggingNodeId);
            if (snapped != null && node != null
                    && (Math.abs(node.x - snapped[0]) > 1.0E-6 || Math.abs(node.z - snapped[1]) > 1.0E-6)) {
                if (!dragUndoPushed) {
                    pushUndo();
                    dragUndoPushed = true;
                }
                node.x = snapped[0];
                node.z = snapped[1];
                markDirty();
            }
            return true;
        }
        if (panning && button == panButton) {
            TrackPlanningBlueprintData data = visibleData();
            TrackPlanRange range = data == null ? null : data.range();
            if (range != null && scale > 0.0) {
                viewCenterX -= dragX / scale;
                viewCenterZ -= dragY / scale;
                clampView(range, mapSize(), scale);
                if (Math.abs(mouseX - panStartX) > 2.0 || Math.abs(mouseY - panStartY) > 2.0) {
                    panMoved = true;
                }
            }
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (straightDragging) {
            straightDragging = false;
            if (pendingStart != null
                    && (Math.abs(mouseX - straightPressX) > 3.0 || Math.abs(mouseY - straightPressY) > 3.0)) {
                commitStraightClick(mouseX, mouseY);
            }
            return true;
        }
        if (draggingNodeId != null) {
            draggingNodeId = null;
            dragUndoPushed = false;
            return true;
        }
        if (panning) {
            panning = false;
            if (!panMoved && panButton == 1) {
                cancelPendingOrSelection();
            }
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int panelX = width - PANEL_WIDTH - 8;
        int mapSize = mapSize();
        if (tab == Tab.STATIONS) {
            int listTop = MAP_Y + 22;
            int listBottom = Math.max(listTop + 12, height - 68);
            if (mouseX >= panelX && mouseX <= panelX + PANEL_WIDTH
                    && mouseY >= listTop && mouseY <= listBottom) {
                stationScroll = Math.max(0, stationScroll - (int) Math.signum(scrollY) * 3);
                return true;
            }
        }
        TrackPlanningBlueprintData data = visibleData();
        TrackPlanRange range = data == null ? null : data.range();
        if (range != null && insideMap(mouseX, mouseY)) {
            double minScale = mapSize / range.side();
            double maxScale = Math.max(MAX_SCALE, minScale);
            double oldScale = scale;
            double newScale = Mth.clamp(oldScale * (scrollY > 0.0 ? 1.2 : 1.0 / 1.2), minScale, maxScale);
            if (newScale != oldScale) {
                double centerX = MAP_X + mapSize / 2.0;
                double centerZ = MAP_Y + mapSize / 2.0;
                double worldX = viewCenterX + (mouseX - centerX) / oldScale;
                double worldZ = viewCenterZ + (mouseY - centerZ) / oldScale;
                viewCenterX = worldX - (mouseX - centerX) / newScale;
                viewCenterZ = worldZ - (mouseY - centerZ) / newScale;
                scale = newScale;
                clampView(range, mapSize, newScale);
            }
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (heightBox != null && heightBox.isFocused() && (keyCode == 257 || keyCode == 335)) {
            applyHeightFromBox();
            return true;
        }
        if (tab == Tab.PLAN && (tool == Tool.CURVE || tool == Tool.RAMP) && curveStart != null
                && (heightBox == null || !heightBox.isFocused())
                && (keyCode == GLFW.GLFW_KEY_E || keyCode == GLFW.GLFW_KEY_Q)) {
            if (keyCode == GLFW.GLFW_KEY_E) {
                curveEndTurn = (curveEndTurn + 1) % CURVE_AXES.length;
            } else {
                curveEndTurn = (curveEndTurn + CURVE_AXES.length - 1) % CURVE_AXES.length;
            }
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }
}
