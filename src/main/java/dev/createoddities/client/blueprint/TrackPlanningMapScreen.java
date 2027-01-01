package dev.createoddities.client.blueprint;

import dev.createoddities.blueprint.BlueprintClientState;
import dev.createoddities.blueprint.StationEntry;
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
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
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
    private static final int DIRECTION_TITLE_Y = 44;
    private static final int DIRECTION_GRID_TOP = 54;
    private static final int DIRECTION_ROW_STRIDE = 18;
    private static final int SELECTED_DIR_Y = 128;
    private static final int HEIGHT_ROW_Y = 138;
    private static final int STEP_ROW_Y = 156;
    private static final int INFO1_Y = 180;
    private static final int INFO2_Y = 191;
    private static final int COST_Y = 208;
    private static final int STATE_Y = 219;
    private static final int PLAN_ERR_Y = 232;
    private static final int MSG_Y = 247;

    private enum Tab { STATIONS, PLAN }

    private enum Tool { STRAIGHT, SELECT }

    private record PendingStart(double x, double y, double z, UUID existingNodeId) {
    }

    private record Preview(double x, double y, double z, UUID existingNodeId,
                           TrackPlan.SegmentGeometry geometry, String error) {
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
    private Button toolSelectButton;
    private final Button[] directionButtons = new Button[TrackPlan.DIRECTIONS.size()];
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
    private int selectedDirection;
    private UUID selectedNodeId;
    private UUID selectedSegmentId;
    private PendingStart pendingStart;
    private UUID draggingNodeId;
    private boolean dragUndoPushed;
    private String heightTargetKey = "";
    private long lastSeenResultTime;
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
                            panning = false;
                            refreshHeightTarget(true);
                        })
                .bounds(panelX, 4, 92, 16).build();
        tabPlanButton = Button.builder(Component.translatable(
                        "screen.create_oddities.track_planning_blueprint.tab.plan"),
                        b -> {
                            tab = Tab.PLAN;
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
                    draggingNodeId = null;
                    refreshHeightTarget(true);
                })
                .bounds(panelX, 24, 44, 16).build();
        toolSelectButton = Button.builder(Component.empty(), b -> {
                    tool = Tool.SELECT;
                    pendingStart = null;
                    draggingNodeId = null;
                    refreshHeightTarget(true);
                })
                .bounds(panelX + 46, 24, 44, 16).build();
        undoButton = Button.builder(Component.empty(), b -> undo())
                .bounds(panelX + 94, 24, 46, 16).build();
        redoButton = Button.builder(Component.empty(), b -> redo())
                .bounds(panelX + 142, 24, 46, 16).build();
        addRenderableWidget(toolStraightButton);
        addRenderableWidget(toolSelectButton);
        addRenderableWidget(undoButton);
        addRenderableWidget(redoButton);

        for (int i = 0; i < TrackPlan.DIRECTIONS.size(); i++) {
            final int index = i;
            int col = i % 4;
            int row = i / 4;
            directionButtons[i] = Button.builder(Component.literal(TrackPlan.DIRECTIONS.get(i).abbreviation()), b -> {
                        selectedDirection = index;
                        refreshHeightTarget(true);
                    })
                    .bounds(panelX + col * 48, DIRECTION_GRID_TOP + row * DIRECTION_ROW_STRIDE, 44, 16).build();
            addRenderableWidget(directionButtons[i]);
        }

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

        int actionY = Math.max(INFO1_Y, height - 68 - 20);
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
        pendingStart = null;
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
        }
        if (changed) {
            selectedNodeId = null;
            selectedSegmentId = null;
            pendingStart = null;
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
            pendingStart = new PendingStart(pendingStart.x, value, pendingStart.z, pendingStart.existingNodeId);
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

    private PendingStart snapStartAt(double mouseX, double mouseY) {
        if (draft == null) {
            return null;
        }
        UUID existingId = findNodeAt(mouseX, mouseY);
        if (existingId != null) {
            TrackPlan.PlanNode node = draft.plan.findNode(existingId);
            if (node != null) {
                return new PendingStart(node.x, node.y, node.z, node.id);
            }
        }
        int mapSize = mapSize();
        double wx = worldXAt(mouseX, mapSize);
        double wz = worldZAt(mouseY, mapSize);
        double cx = Math.floor(wx) + 0.5;
        double cz = Math.floor(wz) + 0.5;
        int bx = (int) Math.floor(cx);
        int bz = (int) Math.floor(cz);
        if (!blockInDraftRange(bx, bz)) {
            localMessage(TrackPlan.errorKey("unsurveyed"));
            return null;
        }
        Double y = terrainY(bx, bz);
        if (y == null) {
            localMessage(TrackPlan.errorKey("unsurveyed"));
            return null;
        }
        return new PendingStart(cx, y, cz, null);
    }

    private Preview computePreview(double mouseX, double mouseY) {
        if (draft == null || pendingStart == null) {
            return null;
        }
        int mapSize = mapSize();
        double rawX = worldXAt(mouseX, mapSize);
        double rawZ = worldZAt(mouseY, mapSize);
        TrackPlan.Direction dir = TrackPlan.DIRECTIONS.get(selectedDirection);
        double dx = rawX - pendingStart.x;
        double dz = rawZ - pendingStart.z;
        double denom = dir.stepX() * dir.stepX() + dir.stepZ() * dir.stepZ();
        int steps = (int) Math.round((dx * dir.stepX() + dz * dir.stepZ()) / denom);
        if (steps < 0) {
            steps = 0;
        }
        double ex = pendingStart.x + dir.stepX() * steps;
        double ez = pendingStart.z + dir.stepZ() * steps;
        double ey = pendingStart.y;
        UUID existingEndId = null;
        if (steps >= 1) {
            double endScreenX = toScreenX(ex, mapSize);
            double endScreenZ = toScreenZ(ez, mapSize);
            double bestDistance = 49.0; // 7 px snapping radius
            TrackPlan.PlanNode best = null;
            for (TrackPlan.PlanNode node : draft.plan.nodes) {
                if (node.id.equals(pendingStart.existingNodeId)) {
                    continue;
                }
                double sx = toScreenX(node.x, mapSize);
                double sz = toScreenZ(node.z, mapSize);
                double ddx = sx - endScreenX;
                double ddz = sz - endScreenZ;
                double distance = ddx * ddx + ddz * ddz;
                if (distance <= bestDistance) {
                    bestDistance = distance;
                    best = node;
                }
            }
            if (best != null) {
                ex = best.x;
                ez = best.z;
                ey = best.y;
                existingEndId = best.id;
            }
        }
        TrackPlan.SegmentGeometry geometry = TrackPlan.analyzePoints(
                pendingStart.x, pendingStart.y, pendingStart.z, ex, ey, ez);
        String error = geometry.valid() ? null : geometry.error();
        if (error == null) {
            error = validateNewSegment(pendingStart.x, pendingStart.y, pendingStart.z, ex, ey, ez, geometry);
        }
        if (error == null) {
            UUID otherId = existingEndId;
            UUID fromId = pendingStart.existingNodeId;
            if (fromId != null && otherId != null && fromId.equals(otherId)) {
                error = "zero_length";
            } else if (fromId != null && otherId != null && draft.plan.hasDuplicateSegment(fromId, otherId)) {
                error = "duplicate";
            }
        }
        return new Preview(ex, ey, ez, existingEndId, geometry, error);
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
        pushUndo();
        TrackPlan.PlanNode from = pendingStart.existingNodeId == null
                ? null : draft.plan.findNode(pendingStart.existingNodeId);
        if (from == null) {
            from = draft.plan.addNode(pendingStart.x, pendingStart.y, pendingStart.z);
        }
        TrackPlan.PlanNode to = preview.existingNodeId() == null
                ? null : draft.plan.findNode(preview.existingNodeId());
        if (to == null) {
            to = draft.plan.addNode(preview.x(), preview.y(), preview.z());
        }
        TrackPlan.PlanSegment segment = draft.plan.connect(from.id, to.id);
        pendingStart = null;
        selectedSegmentId = segment.id;
        selectedNodeId = null;
        markDirty();
        refreshHeightTarget(true);
    }

    private void cancelPendingOrSelection() {
        if (pendingStart != null) {
            pendingStart = null;
            refreshHeightTarget(true);
            return;
        }
        selectedNodeId = null;
        selectedSegmentId = null;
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
                (tool == Tool.STRAIGHT ? "● " : "") + tr("screen.create_oddities.track_planning_blueprint.tool.straight")));
        toolSelectButton.setMessage(Component.literal(
                (tool == Tool.SELECT ? "● " : "") + tr("screen.create_oddities.track_planning_blueprint.tool.select")));
        undoButton.setMessage(Component.translatable("screen.create_oddities.track_planning_blueprint.action.undo"));
        redoButton.setMessage(Component.translatable("screen.create_oddities.track_planning_blueprint.action.redo"));
        deleteButton.setMessage(Component.translatable("screen.create_oddities.track_planning_blueprint.action.delete"));
        saveButton.setMessage(Component.translatable(pendingSave
                ? "screen.create_oddities.track_planning_blueprint.save.saving"
                : "screen.create_oddities.track_planning_blueprint.action.save"));
        heightApplyButton.setMessage(Component.translatable(
                "screen.create_oddities.track_planning_blueprint.height.apply"));

        for (int i = 0; i < directionButtons.length; i++) {
            Button button = directionButtons[i];
            button.visible = planVisible;
            button.active = planVisible;
            String label = TrackPlan.DIRECTIONS.get(i).abbreviation();
            button.setMessage(Component.literal((i == selectedDirection ? "● " : "") + label));
        }
        setPlanWidgetVisible(toolStraightButton, planVisible);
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
            toolSelectButton.active = true;
            undoButton.active = !undoStack.isEmpty();
            redoButton.active = !redoStack.isEmpty();
            deleteButton.active = selectedNodeId != null || selectedSegmentId != null;
            saveButton.active = dirty && !pendingSave && pendingStart == null;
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
            // Station markers.
            for (StationEntry station : data.stations) {
                double wx = station.pos().getX() + 0.5;
                double wz = station.pos().getZ() + 0.5;
                int sx = (int) Math.round(toScreenX(wx, mapSize));
                int sz = (int) Math.round(toScreenZ(wz, mapSize));
                if (sx < MAP_X - 8 || sx > MAP_X + mapSize + 8 || sz < MAP_Y - 8 || sz > MAP_Y + mapSize + 8) {
                    continue;
                }
                graphics.fill(sx - 3, sz - 3, sx + 4, sz + 4, 0xFFFFD966);
                graphics.fill(sx - 1, sz - 1, sx + 2, sz + 2, 0xFF5A4A16);
                String name = station.name() == null ? "" : station.name();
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
        graphics.drawString(font, tr("screen.create_oddities.track_planning_blueprint.direction.title"),
                panelX, DIRECTION_TITLE_Y, 0xFFBFD4E2, false);
        if (!hasStations) {
            graphics.drawString(font, tr("screen.create_oddities.track_planning_blueprint.no_stations"),
                    panelX, INFO1_Y, 0xFFB8C4CC, false);
            return;
        }
        TrackPlan.Direction dir = TrackPlan.DIRECTIONS.get(selectedDirection);
        String dirType = tr(dir.longTrack() ? "screen.create_oddities.track_planning_blueprint.type.long"
                : "screen.create_oddities.track_planning_blueprint.type.ordinary");
        graphics.drawString(font, tr("screen.create_oddities.track_planning_blueprint.direction.selected",
                dir.abbreviation(), dirType), panelX, SELECTED_DIR_Y, 0xFFE6EDF3, false);
        graphics.drawString(font, tr("screen.create_oddities.track_planning_blueprint.height.label"),
                panelX, HEIGHT_ROW_Y + 4, 0xFFBFD4E2, false);

        TrackPlan.PlanNode selNode = selectedNode();
        TrackPlan.PlanSegment selSegment = selectedSegmentId == null ? null : draft.plan.findSegment(selectedSegmentId);
        Preview preview = null;
        String info1;
        String info2 = "";
        if (pendingStart != null) {
            info1 = tr("screen.create_oddities.track_planning_blueprint.line.pending",
                    (int) Math.floor(pendingStart.x), (int) Math.floor(pendingStart.z), pendingStart.y);
            if (insideMap(mouseX, mouseY)) {
                preview = computePreview(mouseX, mouseY);
                if (preview != null) {
                    if (preview.error() != null) {
                        info2 = tr("screen.create_oddities.track_planning_blueprint.line.preview_invalid",
                                tr(TrackPlan.errorKey(preview.error())));
                    } else {
                        info2 = tr("screen.create_oddities.track_planning_blueprint.line.preview",
                                preview.geometry().length(), preview.geometry().steps());
                    }
                }
            }
        } else if (selNode != null) {
            info1 = tr("screen.create_oddities.track_planning_blueprint.line.node",
                    (int) Math.floor(selNode.x), (int) Math.floor(selNode.z), selNode.y);
        } else if (selSegment != null) {
            TrackPlan.SegmentGeometry geometry = draft.plan.analyze(selSegment);
            if (geometry.valid()) {
                TrackPlan.PlanNode from = draft.plan.findNode(selSegment.from);
                info1 = tr("screen.create_oddities.track_planning_blueprint.line.segment",
                        TrackPlan.DIRECTIONS.get(geometry.directionIndex()).abbreviation(),
                        geometry.steps(), geometry.length(), from == null ? 0.0 : from.y);
            } else {
                info1 = tr("screen.create_oddities.track_planning_blueprint.line.segment_invalid",
                        tr(TrackPlan.errorKey(geometry.error())));
            }
        } else {
            info1 = tr(tool == Tool.STRAIGHT
                    ? "screen.create_oddities.track_planning_blueprint.line.hint.straight"
                    : "screen.create_oddities.track_planning_blueprint.line.hint.select");
        }
        graphics.drawString(font, font.plainSubstrByWidth(info1, PANEL_WIDTH), panelX, INFO1_Y, 0xFFBFD4E2, false);
        if (!info2.isEmpty()) {
            graphics.drawString(font, font.plainSubstrByWidth(info2, PANEL_WIDTH), panelX, INFO2_Y,
                    0xFFBFD4E2, false);
        }

        TrackPlan.CostEstimate cost = draft.plan.cost();
        graphics.drawString(font, tr("screen.create_oddities.track_planning_blueprint.cost",
                cost.normalBlocks(), cost.longBlocks(), cost.totalBlocks()), panelX, COST_Y, 0xFFD9E8F2, false);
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
        graphics.drawString(font, stateText, panelX, STATE_Y, stateColor, false);

        String planError = validateDraftPlan();
        if (planError != null) {
            graphics.drawString(font, font.plainSubstrByWidth(tr(planError), PANEL_WIDTH),
                    panelX, PLAN_ERR_Y, 0xFFFF6B6B, false);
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
                    panelX, MSG_Y, messageColor, false);
        }
    }

    private void drawPlanOverlay(GuiGraphics graphics, int mapSize, int mouseX, int mouseY) {
        if (draft == null || draft.stations.isEmpty() || draft.range() == null) {
            return;
        }
        TrackPlanRange range = draft.range();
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
            int color = geometry.valid() ? 0xFFFF7FC0 : 0xFFFF4040;
            double ax = toScreenX(a.x, mapSize);
            double az = toScreenZ(a.z, mapSize);
            double bx = toScreenX(b.x, mapSize);
            double bz = toScreenZ(b.z, mapSize);
            if (segment.id.equals(selectedSegmentId)) {
                drawClippedLine(graphics, ax, az, bx, bz, mapSize, 0xFFFFFFFF, 4);
            }
            drawClippedLine(graphics, ax, az, bx, bz, mapSize, color, 2);
        }
        // Nodes
        for (TrackPlan.PlanNode node : draft.plan.nodes) {
            if (!range.contains(node.x, node.z)) {
                continue;
            }
            int sx = (int) Math.round(toScreenX(node.x, mapSize));
            int sz = (int) Math.round(toScreenZ(node.z, mapSize));
            if (sx < MAP_X - 4 || sx > MAP_X + mapSize + 4 || sz < MAP_Y - 4 || sz > MAP_Y + mapSize + 4) {
                continue;
            }
            boolean selected = node.id.equals(selectedNodeId);
            int color = selected ? 0xFFFFFF66 : 0xFFFFF2B0;
            int r = selected ? 4 : 3;
            graphics.fill(sx - r - 1, sz - r - 1, sx + r + 1, sz + r + 1, 0xCC000000);
            graphics.fill(sx - r, sz - r, sx + r, sz + r, color);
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
                    int color = preview.error() == null ? 0xFFFF9BCB : 0xFFFF3030;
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
        if (data == null || draft == null || data.range() == null) {
            return false;
        }
        if (insideMap(mouseX, mouseY) && (button == 1 || button == 2)) {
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
        if (insideMap(mouseX, mouseY)) {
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
                        draggingNodeId = nodeHit;
                        dragUndoPushed = false;
                        refreshHeightTarget(true);
                        return true;
                    }
                    UUID segmentHit = findSegmentAt(mouseX, mouseY);
                    if (segmentHit != null) {
                        selectedSegmentId = segmentHit;
                        selectedNodeId = null;
                        refreshHeightTarget(true);
                        return true;
                    }
                    selectedNodeId = null;
                    selectedSegmentId = null;
                    refreshHeightTarget(true);
                    panning = true;
                    panButton = 0;
                    panMoved = false;
                    panStartX = mouseX;
                    panStartY = mouseY;
                    return true;
                }
                // Straight tool
                if (pendingStart == null) {
                    PendingStart start = snapStartAt(mouseX, mouseY);
                    if (start != null) {
                        pendingStart = start;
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
        if (draggingNodeId != null && draft != null) {
            int mapSize = mapSize();
            double wx = worldXAt(mouseX, mapSize);
            double wz = worldZAt(mouseY, mapSize);
            double cx = Math.floor(wx) + 0.5;
            double cz = Math.floor(wz) + 0.5;
            TrackPlan.PlanNode node = draft.plan.findNode(draggingNodeId);
            if (node != null && (node.x != cx || node.z != cz)) {
                if (!dragUndoPushed) {
                    pushUndo();
                    dragUndoPushed = true;
                }
                node.x = cx;
                node.z = cz;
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
        return super.keyPressed(keyCode, scanCode, modifiers);
    }
}
