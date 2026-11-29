package dev.createoddities.config;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class SpeedUnitTest {
    @Test
    void formatsEachUnitFromMetersPerSecond() {
        assertEquals("10.0 m/s", SpeedUnit.METERS_PER_SECOND.formatFromMetersPerSecond(10));
        assertEquals("36.0 km/h", SpeedUnit.KILOMETERS_PER_HOUR.formatFromMetersPerSecond(10));
        assertEquals("19.4 kn", SpeedUnit.KNOTS.formatFromMetersPerSecond(10));
    }

    @Test
    void maxSettingMatchesSixMilestones() {
        for (SpeedUnit unit : SpeedUnit.values()) {
            assertEquals(6, unit.maxSetting() / unit.milestoneInterval() + 1, unit.name());
        }
    }

    @Test
    void conversionRoundTrips() {
        for (SpeedUnit unit : SpeedUnit.values()) {
            double metersPerSecond = 12.5;
            assertEquals(metersPerSecond, unit.toMetersPerSecond(unit.fromMetersPerSecond(metersPerSecond)), 1e-9);
        }
    }

    @Test
    void knotsThresholdUsesIntegerFullScale() {
        assertEquals(51, Math.round(SpeedUnit.KNOTS.toMetersPerSecond(SpeedUnit.KNOTS.maxSetting())));
    }
}
