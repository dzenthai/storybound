package dev.dzenthai.storybound.module.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import dev.dzenthai.storybound.core.dev.DevModeServer;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Unit tests for story-configured world spawn near a landmark structure. */
class StoryWorldSpawnTest {
    @TempDir
    Path workspace;

    @Test
    void parsesValidSpawnAndRejectsInvalidValues() {
        StoryWorldSpawn.Config defaults = StoryWorldSpawn.parse(
                JsonParser.parseString("{\"structure\":\"#minecraft:village\"}").getAsJsonObject());
        assertEquals("#minecraft:village", defaults.structure().toString());
        assertEquals(StoryWorldSpawn.DEFAULT_DISTANCE, defaults.distance());
        assertEquals(StoryWorldSpawn.DEFAULT_SEARCH_RADIUS, defaults.searchRadius());

        StoryWorldSpawn.Config custom = StoryWorldSpawn.parse(
                JsonParser.parseString("{\"structure\":\"minecraft:village_plains\",\"distance\":450,\"search_radius\":64}").getAsJsonObject());
        assertEquals("minecraft:village_plains", custom.structure().toString());
        assertEquals(450, custom.distance());
        assertEquals(64, custom.searchRadius());

        assertThrows(IllegalArgumentException.class, () ->
                StoryWorldSpawn.parse(JsonParser.parseString("{\"distance\":300}").getAsJsonObject()));
        assertThrows(IllegalArgumentException.class, () ->
                StoryWorldSpawn.parse(JsonParser.parseString("{\"structure\":\"#minecraft:village\",\"distance\":-10}").getAsJsonObject()));
        assertThrows(IllegalArgumentException.class, () ->
                StoryWorldSpawn.parse(JsonParser.parseString("{\"structure\":\"#minecraft:village\",\"search_radius\":999}").getAsJsonObject()));
    }

    @Test
    void resolvesOnlyEnabledStories() throws IOException {
        Path disabled = workspace.resolve("vanilla");
        Files.createDirectories(disabled);
        Files.writeString(disabled.resolve("project.json"), """
                { "title": "Vanilla", "namespace": "vanilla", "enabled": false,
                  "spawn": { "structure": "#minecraft:village", "distance": 300 } }
                """, StandardCharsets.UTF_8);
        assertEquals(Optional.empty(), StoryWorldSpawn.resolveConfig(workspace), "disabled stories must not override world spawn");

        Files.writeString(disabled.resolve("project.json"), """
                { "title": "Vanilla", "namespace": "vanilla", "enabled": true,
                  "spawn": { "structure": "#minecraft:village", "distance": 300 } }
                """, StandardCharsets.UTF_8);
        Optional<StoryWorldSpawn.Config> enabled = StoryWorldSpawn.resolveConfig(workspace);
        assertTrue(enabled.isPresent());
        assertEquals("#minecraft:village", enabled.get().structure().toString());
        assertEquals(300, enabled.get().distance());
    }

    @Test
    void candidateRingStartsAtTargetDistanceAndFacesStructure() {
        List<StoryWorldSpawn.Offset> offsets = StoryWorldSpawn.candidateOffsets(300, 0.0);
        assertTrue(offsets.size() >= 32);
        StoryWorldSpawn.Offset first = offsets.getFirst();
        assertEquals(300, first.dx());
        assertEquals(0, first.dz());
        for (int i = 0; i < 16; i++) {
            double dist = Math.hypot(offsets.get(i).dx(), offsets.get(i).dz());
            assertEquals(300.0, dist, 1.5, "primary ring point " + i + " should stay near 300 blocks");
        }

        assertEquals(0.0f, StoryWorldSpawn.yawToward(0, 0, 0, 300), 1e-4f, "south = 0 deg");
        assertEquals(180.0f, Math.abs(StoryWorldSpawn.yawToward(0, 0, 0, -300)), 1e-4f, "north = +-180 deg");
        assertEquals(-90.0f, StoryWorldSpawn.yawToward(0, 0, 300, 0), 1e-4f, "east = -90 deg");
        assertEquals(90.0f, StoryWorldSpawn.yawToward(0, 0, -300, 0), 1e-4f, "west = +90 deg");
    }

    @Test
    void theVanillaStorysDistanceKeepsEveryCandidateWithin150To200Blocks() {
        for (StoryWorldSpawn.Offset offset : StoryWorldSpawn.candidateOffsets(175, 1.0)) {
            double dist = Math.hypot(offset.dx(), offset.dz());
            assertTrue(dist >= 149.5 && dist <= 200.5, "candidate at " + dist + " blocks");
        }
        assertTrue(StoryWorldSpawn.withinBand(175, 150.0));
        assertTrue(StoryWorldSpawn.withinBand(175, 200.0));
        assertFalse(StoryWorldSpawn.withinBand(175, 149.0), "a chunk's spawn spot drifting inside the band is refused");
        assertFalse(StoryWorldSpawn.withinBand(175, 201.0));
        assertTrue(StoryWorldSpawn.withinBand(40, 24.0), "a short distance keeps 16 blocks either way");
        assertTrue(StoryWorldSpawn.withinBand(0, 60.0), "distance 0: around the structure itself");
    }

    @Test
    void devModeOptionsValidationAcceptsValidAndEmptySpawn() {
        assertNull(DevModeServer.optionsProblem(JsonParser.parseString(
                "{\"spawn\":{\"structure\":\"#minecraft:village\",\"distance\":300}}").getAsJsonObject()));
        assertNull(DevModeServer.optionsProblem(JsonParser.parseString("{\"spawn\":{}}").getAsJsonObject()));
        assertNotNull(DevModeServer.optionsProblem(JsonParser.parseString(
                "{\"spawn\":{\"structure\":\"#minecraft:village\",\"distance\":5000}}").getAsJsonObject()));
    }
}
