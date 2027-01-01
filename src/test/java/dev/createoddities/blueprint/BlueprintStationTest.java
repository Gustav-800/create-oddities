package dev.createoddities.blueprint;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

class BlueprintStationTest {
    private static final double EPS = 1.0E-9;

    @Test
    void stationNbtKeepsBlockAndTrackPositions() {
        UUID id = UUID.randomUUID();
        StationEntry entry = new StationEntry(id, "S", new BlockPos(10, 64, -5), 12.25, 64.5, -3.75);
        StationEntry loaded = StationEntry.load(entry.save());
        assertNotNull(loaded);
        assertEquals(id, loaded.id());
        assertEquals("S", loaded.name());
        assertEquals(new BlockPos(10, 64, -5), loaded.pos());
        assertEquals(12.25, loaded.trackX(), EPS);
        assertEquals(64.5, loaded.trackY(), EPS);
        assertEquals(-3.75, loaded.trackZ(), EPS);
        assertEquals(entry, loaded);
    }

    @Test
    void legacyStationNbtFallsBackToBlockCentre() {
        UUID id = UUID.randomUUID();
        CompoundTag tag = new CompoundTag();
        tag.putUUID("id", id);
        tag.putString("name", "Old");
        tag.putInt("x", 3);
        tag.putInt("y", 70);
        tag.putInt("z", -8);
        StationEntry loaded = StationEntry.load(tag);
        assertNotNull(loaded);
        assertEquals(new BlockPos(3, 70, -8), loaded.pos());
        assertEquals(3.5, loaded.trackX(), EPS);
        assertEquals(70.5, loaded.trackY(), EPS);
        assertEquals(-7.5, loaded.trackZ(), EPS);
    }

    @Test
    void oldBuggyTrackPointWithoutFormatIsIgnored() {
        UUID id = UUID.randomUUID();
        CompoundTag tag = new CompoundTag();
        tag.putUUID("id", id);
        tag.putString("name", "OldBuggy");
        tag.putInt("x", 592);
        tag.putInt("y", 70);
        tag.putInt("z", -195);
        // Values produced by the first fix (raw distance passed to getPosition) were wrong.
        tag.putDouble("trackX", 598.5);
        tag.putDouble("trackY", 70.0);
        tag.putDouble("trackZ", -156.0);
        StationEntry loaded = StationEntry.load(tag);
        assertNotNull(loaded);
        assertEquals(592.5, loaded.trackX(), EPS);
        assertEquals(70.5, loaded.trackY(), EPS);
        assertEquals(-194.5, loaded.trackZ(), EPS);
    }

    @Test
    void copiedBlueprintKeepsItsOwnStationList() {
        UUID stationId = UUID.randomUUID();
        TrackPlanningBlueprintData original = TrackPlanningBlueprintData.createNew(null);
        original.stations.add(new StationEntry(stationId, "A", new BlockPos(0, 64, 0), 0.5, 64.5, 0.5));
        TrackPlanningBlueprintData copy = original.copy();
        copy.stations.clear();
        assertEquals(1, original.stations.size());
        assertTrue(copy.stations.isEmpty());
        assertEquals(stationId, original.stations.get(0).id());
    }

    @Test
    void blueprintIdIsNotSharedBetweenFreshBlueprints() {
        TrackPlanningBlueprintData first = TrackPlanningBlueprintData.createNew(null);
        TrackPlanningBlueprintData second = TrackPlanningBlueprintData.createNew(null);
        assertNotNull(first.id);
        assertNotNull(second.id);
        assertTrue(!first.id.equals(second.id));
    }
}
