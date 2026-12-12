package dev.dzenthai.storybound.module.waypoint;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import java.util.List;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import dev.dzenthai.storybound.platform.Codecs;
import dev.dzenthai.storybound.platform.Lists;

/** Unit tests for dynamic trail origins and surface A* path construction. */
class WaypointTracePathTest {
    @Test
    void codecReadsAndWritesDynamicOriginsBackwardsCompatibly() {
        WaypointTrace empty = parse("{}");
        assertEquals(new WaypointTrace.Found(WaypointTrace.Origin.TRACKS), empty);
        JsonElement encodedEmpty = WaypointTrace.CODEC.encodeStart(JsonOps.INSTANCE, empty).getOrThrow(false, Codecs.THROW);
        assertEquals("{}", encodedEmpty.toString(), "default origin omits 'from' to stay backwards compatible");

        WaypointTrace observed = parse("{\"from\":\"observed\"}");
        assertEquals(new WaypointTrace.Found(WaypointTrace.Origin.OBSERVED), observed);
        assertEquals("{\"from\":\"observed\"}", WaypointTrace.CODEC.encodeStart(JsonOps.INSTANCE, observed).getOrThrow(false, Codecs.THROW).toString());

        WaypointTrace player = parse("{\"from\":\"player\"}");
        assertEquals(new WaypointTrace.Found(WaypointTrace.Origin.PLAYER), player);

        assertTrue(WaypointTrace.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("{\"from\":\"nowhere\"}")).error().isPresent());

        WaypointTrace recorded = parse("[[0,64,0],[4,64,2]]");
        WaypointTrace.Recorded points = assertInstanceOf(WaypointTrace.Recorded.class, recorded);
        assertEquals(2, points.points().size());
    }

    @Test
    void pathStartsAtExactObservedSpotAndRoutesAroundWall() {
        // Wall across x = 5 from z = -3 to z = 3; open around z = 4 and z = -4.
        WaypointTracks.SurfaceLookup walled = (x, refY, z) -> (x == 5 && z >= -3 && z <= 3) ? Double.NaN : 64.0;
        Vec3 observedCrop = new Vec3(0.5, 63.9375, 0.5);
        Vec3 rabbit = new Vec3(10.5, 64.0, 0.5);

        List<Vec3> path = WaypointTracks.buildPath(observedCrop, rabbit, walled);
        assertTrue(path.size() >= 10, "path should wind around the wall, got " + path.size() + " points");
        assertEquals(0.5, path.get(0).x, 1e-6);
        assertEquals(0.5, path.get(0).z, 1e-6);
        assertEquals(rabbit, Lists.last(path));

        for (int i = 1; i < path.size(); i++) {
            assertTrue(path.get(i - 1).distanceTo(path.get(i)) <= 2.0,
                    "every segment must stay far below TraceTrails.GAP: " + path.get(i - 1) + " -> " + path.get(i));
            int bx = (int) Math.floor(path.get(i).x);
            int bz = (int) Math.floor(path.get(i).z);
            assertFalse(bx == 5 && bz >= -3 && bz <= 3, "path must not walk through the wall at " + bx + "," + bz);
        }
    }

    @Test
    void pathDoesNotCutDiagonallyThroughSolidCorner() {
        // Two walls meeting diagonally at (2, 0) and (1, 1) blocking a diagonal shortcut from (1, 0) to (2, 1).
        WaypointTracks.SurfaceLookup diagonalBarrier = (x, refY, z) -> {
            if ((x == 2 && z <= 0 && z >= -4) || (x == 1 && z >= 1 && z <= 5)) {
                return Double.NaN;
            }
            return 64.0;
        };
        List<Vec3> path = WaypointTracks.buildPath(new Vec3(1.5, 64.0, 0.5), new Vec3(2.5, 64.0, 1.5), diagonalBarrier);
        for (int i = 1; i < path.size(); i++) {
            int ax = (int) Math.floor(path.get(i - 1).x);
            int az = (int) Math.floor(path.get(i - 1).z);
            int bx = (int) Math.floor(path.get(i).x);
            int bz = (int) Math.floor(path.get(i).z);
            assertFalse(ax == 1 && az == 0 && bx == 2 && bz == 1, "must not cut diagonally between adjacent walls");
        }
    }

    @Test
    void pathHandlesElevationChangesAndFallsBackCleanlyWhenEnclosed() {
        // Gentle 1-block terrace at x >= 4, and a closed fence box around (10, 0).
        WaypointTracks.SurfaceLookup enclosed = (x, refY, z) -> {
            if (Math.abs(x - 10) == 2 && Math.abs(z) <= 2) {
                return Double.NaN;
            }
            if (Math.abs(z) == 2 && Math.abs(x - 10) <= 2) {
                return Double.NaN;
            }
            return x >= 4 ? 65.0 : 64.0;
        };
        Vec3 start = new Vec3(0.5, 64.0, 0.5);
        Vec3 trappedRabbit = new Vec3(10.5, 65.0, 0.5);
        List<Vec3> path = WaypointTracks.buildPath(start, trappedRabbit, enclosed);

        assertTrue(path.size() >= 8);
        assertEquals(start, path.get(0));
        assertEquals(trappedRabbit, Lists.last(path));
        for (int i = 1; i < path.size(); i++) {
            assertTrue(path.get(i - 1).distanceTo(path.get(i)) <= 2.5,
                    "fallback bridge must keep short segments below TraceTrails.GAP");
        }
    }

    @Test
    void farBridgeIsCappedAtMaxPoints() {
        WaypointTracks.SurfaceLookup flat = (x, refY, z) -> 64.0;
        Vec3 start = new Vec3(0.5, 64.0, 0.5);
        Vec3 farGoal = new Vec3(2000.5, 64.0, 0.5);

        List<Vec3> path = WaypointTracks.buildPath(start, farGoal, flat);
        assertTrue(path.size() >= 2, "far bridge must contain at least start and goal");
        assertTrue(path.size() <= WaypointTrace.MAX_POINTS,
                "far bridge must stay within WaypointTrace.MAX_POINTS, got " + path.size());
        assertEquals(start, path.get(0));
        assertEquals(farGoal, Lists.last(path));
    }

    @Test
    void sameColumnPointsStillReturnAtLeastTwoSteps() {
        WaypointTracks.SurfaceLookup flat = (x, refY, z) -> 64.0;
        // > 0.5 blocks apart in 3D (passes early < 0.25 sqr check), yet same (sx, sz) column and snapped to same Y.
        Vec3 start = new Vec3(0.5, 64.0, 0.5);
        Vec3 above = new Vec3(0.5, 64.8, 0.5);

        List<Vec3> path = WaypointTracks.buildPath(start, above, flat);
        assertTrue(path.size() >= 2, "same-column path must still return at least 2 points, got " + path.size());
    }

    private static WaypointTrace parse(String json) {
        return WaypointTrace.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(json)).getOrThrow(false, Codecs.THROW);
    }
}
