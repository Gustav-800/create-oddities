package dev.createoddities.client;

import com.mojang.blaze3d.platform.Window;
import com.simibubi.create.AllTags;
import com.simibubi.create.content.trains.track.BezierConnection;
import com.simibubi.create.content.trains.track.TrackPlacement;
import com.simibubi.create.content.trains.track.TrackPlacement.PlacementInfo;
import dev.createoddities.content.track.LongTrainTrackBlock;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.LayeredDraw;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;

import java.lang.reflect.Field;

/**
 * Shows how many aligned track blocks are part of the current assisted track
 * placement preview. This is especially useful for large curves, where the
 * green aligned extension may be off-screen or too small to judge.
 */
public final class TrackPlacementInfoOverlay implements LayeredDraw.Layer {
    public static final TrackPlacementInfoOverlay INSTANCE = new TrackPlacementInfoOverlay();

    private static Field createoddities$curveField;
    private static Field createoddities$validField;

    private TrackPlacementInfoOverlay() {
    }

    @Override
    public void render(GuiGraphics guiGraphics, DeltaTracker deltaTracker) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.options.hideGui || mc.gameMode == null
                || mc.gameMode.getPlayerMode() == GameType.SPECTATOR) {
            return;
        }
        if (!createoddities$holdingConnectingTrack(mc)) {
            return;
        }

        PlacementInfo info = TrackPlacement.cached;
        if (info == null) {
            return;
        }
        if (!createoddities$isValid(info)) {
            return;
        }

        BezierConnection curve = createoddities$getCurve(info);
        if (curve == null) {
            return;
        }

        int aligned = createoddities$alignedCount(info, curve);
        Component text = Component.translatable("create_oddities.track_preview.aligned", aligned);
        Window window = mc.getWindow();
        int x = (window.getGuiScaledWidth() - mc.font.width(text)) / 2;
        int y = window.getGuiScaledHeight() - 76;
        guiGraphics.drawString(mc.font, text, x, y, 0x7CE38B, true);
    }

    private static boolean createoddities$holdingConnectingTrack(Minecraft mc) {
        for (InteractionHand hand : InteractionHand.values()) {
            ItemStack stack = mc.player.getItemInHand(hand);
            if (AllTags.AllBlockTags.TRACKS.matches(stack) && stack.hasFoil()) {
                return true;
            }
        }
        return false;
    }

    private static int createoddities$alignedCount(PlacementInfo info, BezierConnection curve) {
        int curveCost;
        if (info.trackMaterial != null
                && info.trackMaterial.getBlock() instanceof LongTrainTrackBlock) {
            curveCost = (int) Math.ceil(curve.getLength() / LongTrainTrackBlock.AXIS_LENGTH);
        } else {
            curveCost = (curve.getSegmentCount() + 1) / 2;
        }
        return Math.max(0, info.requiredTracks - curveCost);
    }

    private static boolean createoddities$isValid(PlacementInfo info) {
        try {
            if (createoddities$validField == null) {
                createoddities$validField = PlacementInfo.class.getDeclaredField("valid");
                createoddities$validField.setAccessible(true);
            }
            return createoddities$validField.getBoolean(info);
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }

    private static BezierConnection createoddities$getCurve(PlacementInfo info) {
        try {
            if (createoddities$curveField == null) {
                createoddities$curveField = PlacementInfo.class.getDeclaredField("curve");
                createoddities$curveField.setAccessible(true);
            }
            Object curve = createoddities$curveField.get(info);
            return curve instanceof BezierConnection connection ? connection : null;
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }
}
