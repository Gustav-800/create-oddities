package dev.createoddities.client.blueprint;

import dev.createoddities.blueprint.BlueprintClientState;
import dev.createoddities.blueprint.StationEntry;
import dev.createoddities.blueprint.TrackPlanRange;
import dev.createoddities.blueprint.TrackPlanningBlueprintData;
import dev.createoddities.network.BlueprintActionPayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Initial Track Planning Blueprint map screen: station search/add, elevation
 * surface map, finite square view range, survey switch and manual cleanup.
 * (Planning tools will be added in later iterations.)
 */
public final class TrackPlanningMapScreen extends Screen {
    private static final int PANEL_WIDTH = 190;
    private static final int MAP_X = 8;
    private static final int MAP_Y = 28;
    private static final double MAX_SCALE = 16.0;

    private final UUID openedWithId;
    private UUID blueprintId;
    private EditBox searchBox;
    private Button surveyButton;
    private Button cleanButton;
    private Button closeButton;
    private String query = "";
    private int stationScroll;
    private final List<RowHit> rowHits = new ArrayList<>();
    private boolean dragging;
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
        updateButtons(visibleData());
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

    private void updateButtons(TrackPlanningBlueprintData data) {
        if (surveyButton == null) {
            return;
        }
        boolean hasData = data != null && blueprintId != null;
        surveyButton.setMessage(Component.translatable(data != null && data.surveying
                ? "screen.create_oddities.track_planning_blueprint.survey.stop"
                : "screen.create_oddities.track_planning_blueprint.survey.start"));
        surveyButton.active = hasData && !data.stations.isEmpty();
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
    }

    private int mapSize() {
        int panelX = width - PANEL_WIDTH - 8;
        // Reserve a column on the right outside the map for the elevation legend.
        return Math.max(80, Math.min(panelX - 16 - 72, height - 56));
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
        // Quantise into 25 steps so subtle height differences read as visible bands.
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

    /**
     * Robust elevation range for colouring: uses the 5th/95th percentile so a
     * few outlier columns (void/unloaded artefacts or tall spires) do not flatten
     * the contrast of the rest of the surveyed terrain.
     */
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
                    // Only count samples that actually lie inside the range.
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
            // Prefer Xaero's World Map as the base map when installed; the
            // surveyed elevation grid is only the fallback without the mod.
            xeroMap = XeroMapBridge.render(graphics, viewCenterX, viewCenterZ, scale, MAP_X, MAP_Y, mapSize,
                    data.terrain.keySet());
            if (!xeroMap) {
            // Surveyed surface cells (built-in elevation fallback).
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
            // Elevation legend, drawn outside the map area in the reserved column.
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
            String status;
            if (insideMap(mouseX, mouseY)) {
                double wx = viewCenterX + (mouseX - (MAP_X + mapSize / 2.0)) / scale;
                double wz = viewCenterZ + (mouseY - (MAP_Y + mapSize / 2.0)) / scale;
                if (range.contains(wx, wz)) {
                    int blockX = (int) Math.floor(wx);
                    int blockZ = (int) Math.floor(wz);
                    if (xeroMap) {
                        int chunkX = blockX >> 4;
                        int chunkZ = blockZ >> 4;
                        if (data.terrain.containsKey(ChunkPos.asLong(chunkX, chunkZ))) {
                            status = String.format("X %d  Z %d", blockX, blockZ);
                        } else {
                            status = String.format("X %d  Z %d  |  %s", blockX, blockZ,
                                    Component.translatable("screen.create_oddities.track_planning_blueprint.unsurveyed").getString());
                        }
                    } else {
                        int chunkX = blockX >> 4;
                        int chunkZ = blockZ >> 4;
                        int[] heights = data.terrain.get(ChunkPos.asLong(chunkX, chunkZ));
                        if (heights != null) {
                            int localX = Math.floorMod(blockX, 16);
                            int localZ = Math.floorMod(blockZ, 16);
                            int h = heights[(localX / 4) * 4 + (localZ / 4)];
                            status = String.format("X %d  Z %d  |  %s %d", blockX, blockZ,
                                    Component.translatable("screen.create_oddities.track_planning_blueprint.surface").getString(), h);
                        } else {
                            status = String.format("X %d  Z %d  |  %s", blockX, blockZ,
                                    Component.translatable("screen.create_oddities.track_planning_blueprint.unsurveyed").getString());
                        }
                    }
                } else {
                    status = String.format("%s  (%.0f, %.0f)", Component.translatable(
                            "screen.create_oddities.track_planning_blueprint.outside").getString(), wx, wz);
                }
            } else {
                status = Component.translatable("screen.create_oddities.track_planning_blueprint.survey.start").getString();
                status = "";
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

        // Station search list (manual rows over the right panel).
        graphics.drawString(font, Component.translatable(
                "screen.create_oddities.track_planning_blueprint.stations"), panelX, 16, 0xFFFFFFFF, false);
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
            String tag = Component.translatable(added
                    ? "screen.create_oddities.track_planning_blueprint.remove"
                    : "screen.create_oddities.track_planning_blueprint.add").getString();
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

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (button != 0) {
            return false;
        }
        TrackPlanningBlueprintData data = visibleData();
        if (data != null && data.range() != null && insideMap(mouseX, mouseY)) {
            dragging = true;
            return true;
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
        if (dragging && button == 0) {
            TrackPlanningBlueprintData data = visibleData();
            TrackPlanRange range = data == null ? null : data.range();
            if (range != null && scale > 0.0) {
                viewCenterX -= dragX / scale;
                viewCenterZ -= dragY / scale;
                clampView(range, mapSize(), scale);
            }
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (dragging) {
            dragging = false;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int panelX = width - PANEL_WIDTH - 8;
        int mapSize = mapSize();
        int listTop = MAP_Y + 22;
        int listBottom = Math.max(listTop + 12, height - 68);
        if (mouseX >= panelX && mouseX <= panelX + PANEL_WIDTH
                && mouseY >= listTop && mouseY <= listBottom) {
            stationScroll = Math.max(0, stationScroll - (int) Math.signum(scrollY) * 3);
            return true;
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
}
