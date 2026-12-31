package dev.createoddities.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.createoddities.client.FarRenderLod.CarriageLod;
import dev.createoddities.config.FarRenderingPreset;
import org.junit.jupiter.api.Test;

class FarRenderLodTest {
    private static final double EPS = 1.0E-9;

    @Test
    void projectsScreenDiameterFromRadiusDistanceAndScale() {
        // radius 10, y-scale 1, 720 px tall, at 20 blocks: 10*1*720/20 = 360 px
        assertEquals(360.0, FarRenderLod.projectedDiameterPixels(10, 20, 1, 720), EPS);
        // Halving the distance doubles the projected size.
        assertEquals(720.0, FarRenderLod.projectedDiameterPixels(10, 10, 1, 720), EPS);
        // Scaling the vertical projection scales the size.
        assertEquals(180.0, FarRenderLod.projectedDiameterPixels(10, 20, 0.5, 720), EPS);
    }

    @Test
    void rejectsInvalidProjectionInputs() {
        assertEquals(0.0, FarRenderLod.projectedDiameterPixels(0, 20, 1, 720), EPS);
        assertEquals(0.0, FarRenderLod.projectedDiameterPixels(-1, 20, 1, 720), EPS);
        assertEquals(0.0, FarRenderLod.projectedDiameterPixels(10, 0, 1, 720), EPS);
        assertEquals(0.0, FarRenderLod.projectedDiameterPixels(10, 20, 0, 720), EPS);
        assertEquals(0.0, FarRenderLod.projectedDiameterPixels(10, 20, 1, 0), EPS);
        assertEquals(0.0, FarRenderLod.projectedDiameterPixels(Double.NaN, 20, 1, 720), EPS);
    }

    @Test
    void firstEvaluationUsesRawThresholdsForEachPreset() {
        for (FarRenderingPreset preset : FarRenderingPreset.values()) {
            double full = preset.fullPixelThreshold();
            double box = preset.boxPixelThreshold();
            assertEquals(CarriageLod.FULL,
                    FarRenderLod.chooseCarriage(preset, full, 10, null), preset.name());
            assertEquals(CarriageLod.BOX,
                    FarRenderLod.chooseCarriage(preset, Math.nextDown(full), 10, null), preset.name());
            assertEquals(CarriageLod.BOX,
                    FarRenderLod.chooseCarriage(preset, box, 10, null), preset.name());
            assertEquals(CarriageLod.DOT,
                    FarRenderLod.chooseCarriage(preset, Math.nextDown(box), 10, null), preset.name());
        }
    }

    @Test
    void distanceCapsApplyEvenWhenPixelsAreLarge() {
        FarRenderingPreset preset = FarRenderingPreset.BALANCED;
        assertEquals(CarriageLod.BOX, FarRenderLod.chooseCarriage(preset, 500, preset.fullMaxDistance() + 1, null));
        assertEquals(CarriageLod.BOX, FarRenderLod.chooseCarriage(preset, 500, preset.boxMaxDistance(), null));
        assertEquals(CarriageLod.DOT, FarRenderLod.chooseCarriage(preset, 500, preset.boxMaxDistance() + 1, null));
    }

    @Test
    void fullLevelKeepsItselfInsideHysteresisBandThenDropsThroughBoxToDot() {
        FarRenderingPreset preset = FarRenderingPreset.BALANCED;
        double relaxedFull = preset.fullPixelThreshold() * 0.85;
        double relaxedBox = preset.boxPixelThreshold() * 0.85;
        // Just inside the relaxed full thresholds stays FULL.
        assertEquals(CarriageLod.FULL,
                FarRenderLod.chooseCarriage(preset, relaxedFull, preset.fullMaxDistance(), CarriageLod.FULL));
        // Just below the relaxed full threshold drops one level to BOX.
        assertEquals(CarriageLod.BOX,
                FarRenderLod.chooseCarriage(preset, relaxedFull - 0.01, 10, CarriageLod.FULL));
        // Below the relaxed box threshold drops to DOT.
        assertEquals(CarriageLod.DOT,
                FarRenderLod.chooseCarriage(preset, relaxedBox - 0.01, 10, CarriageLod.FULL));
        // The distance band behaves the same way.
        assertEquals(CarriageLod.FULL,
                FarRenderLod.chooseCarriage(preset, 500, preset.fullMaxDistance() * 1.15, CarriageLod.FULL));
        assertEquals(CarriageLod.BOX,
                FarRenderLod.chooseCarriage(preset, 500, preset.fullMaxDistance() * 1.15 + 0.01, CarriageLod.FULL));
        assertEquals(CarriageLod.DOT,
                FarRenderLod.chooseCarriage(preset, 500, preset.boxMaxDistance() * 1.15 + 0.01, CarriageLod.FULL));
    }

    @Test
    void boxOnlyPromotesToFullAtRawThresholds() {
        FarRenderingPreset preset = FarRenderingPreset.QUALITY;
        double relaxedFull = preset.fullPixelThreshold() * 0.85;
        assertEquals(CarriageLod.BOX,
                FarRenderLod.chooseCarriage(preset, relaxedFull + 0.01, 10, CarriageLod.BOX));
        assertEquals(CarriageLod.FULL,
                FarRenderLod.chooseCarriage(preset, preset.fullPixelThreshold(), 10, CarriageLod.BOX));
        assertEquals(CarriageLod.BOX,
                FarRenderLod.chooseCarriage(preset, preset.fullPixelThreshold(), preset.fullMaxDistance() + 1,
                        CarriageLod.BOX));
    }

    @Test
    void dotDoesNotUseHysteresisToPromote() {
        FarRenderingPreset preset = FarRenderingPreset.PERFORMANCE;
        double relaxedBox = preset.boxPixelThreshold() * 0.85;
        assertEquals(CarriageLod.DOT,
                FarRenderLod.chooseCarriage(preset, relaxedBox + 0.01, 10, CarriageLod.DOT));
        assertEquals(CarriageLod.BOX,
                FarRenderLod.chooseCarriage(preset, preset.boxPixelThreshold(), 10, CarriageLod.DOT));
        assertEquals(CarriageLod.FULL,
                FarRenderLod.chooseCarriage(preset, preset.fullPixelThreshold(), 10, CarriageLod.DOT));
    }

    @Test
    void presetsAreMonotonicFromPerformanceToQuality() {
        FarRenderingPreset[] presets = FarRenderingPreset.values();
        for (int i = 1; i < presets.length; i++) {
            FarRenderingPreset lower = presets[i - 1];
            FarRenderingPreset higher = presets[i];
            assertTrue(higher.fullPixelThreshold() > lower.fullPixelThreshold(), higher.name());
            assertTrue(higher.boxPixelThreshold() > lower.boxPixelThreshold(), higher.name());
            assertTrue(higher.fullMaxDistance() > lower.fullMaxDistance(), higher.name());
            assertTrue(higher.boxMaxDistance() > lower.boxMaxDistance(), higher.name());
            assertTrue(higher.trackLineDistance() > lower.trackLineDistance(), higher.name());
        }
        // At 6 px and 100 blocks PERFORMANCE still keeps a box while QUALITY
        // already drops to a dot.
        assertEquals(CarriageLod.BOX,
                FarRenderLod.chooseCarriage(FarRenderingPreset.PERFORMANCE, 6, 100, null));
        assertEquals(CarriageLod.DOT,
                FarRenderLod.chooseCarriage(FarRenderingPreset.QUALITY, 6, 100, null));
    }

    @Test
    void dotRadiusKeepsTargetScreenSizeWithinWorldClamp() {
        // At y-scale 1 and 720 px tall, radius = 4*d/720; at d=720 this is 4 blocks.
        assertEquals(4.0, FarRenderLod.dotWorldRadius(720, 1, 720), EPS);
        // Very close distance clamps to the minimum world radius.
        assertEquals(0.25, FarRenderLod.dotWorldRadius(1, 1, 720), EPS);
        // Extreme distance clamps to the maximum world radius.
        assertEquals(8.0, FarRenderLod.dotWorldRadius(1_000_000, 1, 720), EPS);
        // Invalid input falls back to the minimum.
        assertEquals(0.25, FarRenderLod.dotWorldRadius(0, 1, 720), EPS);
    }
}
