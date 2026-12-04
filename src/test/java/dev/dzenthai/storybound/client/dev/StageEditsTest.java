package dev.dzenthai.storybound.client.dev;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

/** What the quest window writes when something is put on a stage. */
class StageEditsTest {
    private static final ResourceLocation QUEST = ResourceLocation.fromNamespaceAndPath("mypack", "road_home");
    private static final ResourceLocation FEAST = ResourceLocation.fromNamespaceAndPath("mypack", "feast");

    private static JsonObject json(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }

    private static final String CONDITION = "{ \"type\": \"quest\", \"quest\": \"mypack:road_home\", \"stage\": \"wait_evening\" }";

    @Test
    void anEventWithNoConditionsWaitsForTheStageAlone() {
        JsonObject event = json("{ \"trigger\": { \"type\": \"time\", \"period\": \"sunset\" } }");
        assertTrue(StageEdits.waitForStage(event, QUEST, "wait_evening"));
        assertEquals(json(CONDITION), event.get("conditions"));
    }

    @Test
    void anEventWithOneConditionKeepsItBesideTheStage() {
        JsonObject event = json("{ \"conditions\": { \"type\": \"flag\", \"key\": \"mypack:ready\" } }");
        assertTrue(StageEdits.waitForStage(event, QUEST, "wait_evening"));
        assertEquals(JsonParser.parseString("[ { \"type\": \"flag\", \"key\": \"mypack:ready\" }, " + CONDITION + " ]"), event.get("conditions"));
    }

    @Test
    void anEventWithAListGetsTheStageAtItsEnd() {
        JsonObject event = json("{ \"conditions\": [ { \"type\": \"flag\", \"key\": \"mypack:ready\" } ] }");
        assertTrue(StageEdits.waitForStage(event, QUEST, "wait_evening"));
        assertEquals(2, event.getAsJsonArray("conditions").size());
    }

    @Test
    void anEventWaitingForTheStageAlreadyIsLeftAlone() {
        JsonObject alone = json("{ \"conditions\": " + CONDITION + " }");
        JsonObject listed = json("{ \"conditions\": [ " + CONDITION + " ] }");
        assertFalse(StageEdits.waitForStage(alone, QUEST, "wait_evening"));
        assertFalse(StageEdits.waitForStage(listed, QUEST, "wait_evening"));
        assertEquals(json(CONDITION), alone.get("conditions"));
    }

    @Test
    void theStageStartRunsTheDialogueOnceWhateverItHadBefore() {
        JsonObject quest = json("""
                { "stages": [
                    { "id": "empty" },
                    { "id": "one", "on_enter": { "type": "set_flag", "key": "mypack:x" } },
                    { "id": "many", "on_enter": [ { "type": "set_flag", "key": "mypack:x" } ] } ] }
                """);
        for (String stage : new String[]{"empty", "one", "many"}) {
            assertTrue(StageEdits.runOnEnter(quest, stage, "start_dialogue", "dialogue", FEAST), stage);
            assertFalse(StageEdits.runOnEnter(quest, stage, "start_dialogue", "dialogue", FEAST), stage + " twice");
        }
        assertEquals(json("{ \"type\": \"start_dialogue\", \"dialogue\": \"mypack:feast\" }"), StageEdits.stage(quest, "empty").get("on_enter"));
        assertEquals(2, StageEdits.stage(quest, "one").getAsJsonArray("on_enter").size());
        assertEquals(2, StageEdits.stage(quest, "many").getAsJsonArray("on_enter").size());
    }

    @Test
    void theStageShowsTheWaypointOnce() {
        JsonObject quest = json("{ \"stages\": [ { \"id\": \"go\" }, { \"id\": \"back\", \"waypoints\": [ \"mypack:home\" ] } ] }");
        assertTrue(StageEdits.showWaypoint(quest, "go", FEAST));
        assertFalse(StageEdits.showWaypoint(quest, "go", FEAST));
        assertTrue(StageEdits.showWaypoint(quest, "back", FEAST));
        assertEquals(2, StageEdits.stage(quest, "back").getAsJsonArray("waypoints").size());
    }

    @Test
    void aStageTheQuestDoesNotHaveChangesNothing() {
        JsonObject quest = json("{ \"stages\": [ { \"id\": \"go\" } ] }");
        JsonObject none = json("{ \"title\": \"t\" }");
        assertFalse(StageEdits.runOnEnter(quest, "gone", "play_scene", "scene", FEAST));
        assertFalse(StageEdits.showWaypoint(quest, "gone", FEAST));
        assertFalse(StageEdits.runOnEnter(none, "go", "play_scene", "scene", FEAST));
        assertEquals(json("{ \"stages\": [ { \"id\": \"go\" } ] }"), quest);
    }

    @Test
    void leavingAStageRemovesOnlyThatConditionAndCollapsesTheRest() {
        JsonObject alone = json("{ \"conditions\": " + CONDITION + " }");
        assertTrue(StageEdits.waitsForStage(alone, QUEST, "wait_evening"));
        assertTrue(StageEdits.leaveStage(alone, QUEST, "wait_evening"));
        assertFalse(alone.has("conditions"));
        assertFalse(StageEdits.leaveStage(alone, QUEST, "wait_evening"));

        JsonObject pair = json("{ \"conditions\": [ { \"type\": \"flag\", \"key\": \"mypack:ready\" }, " + CONDITION + " ] }");
        assertTrue(StageEdits.leaveStage(pair, QUEST, "wait_evening"));
        assertEquals(json("{ \"type\": \"flag\", \"key\": \"mypack:ready\" }"), pair.get("conditions"));
    }

    @Test
    void removingOnEnterAndWaypointsMirrorsAdding() {
        JsonObject quest = json("""
                { "stages": [
                    { "id": "go",
                      "on_enter": [
                          { "type": "set_flag", "key": "mypack:x" },
                          { "type": "storybound:play_scene", "scene": "mypack:feast" }
                      ],
                      "waypoints": [ "mypack:feast" ] } ] }
                """);
        assertTrue(StageEdits.hasOnEnter(quest, "go", "play_scene", "scene", FEAST));
        assertTrue(StageEdits.removeOnEnter(quest, "go", "play_scene", "scene", FEAST));
        assertFalse(StageEdits.hasOnEnter(quest, "go", "play_scene", "scene", FEAST));
        assertEquals(json("{ \"type\": \"set_flag\", \"key\": \"mypack:x\" }"), StageEdits.stage(quest, "go").get("on_enter"));

        assertTrue(StageEdits.hasWaypoint(quest, "go", FEAST));
        assertTrue(StageEdits.removeWaypoint(quest, "go", FEAST));
        assertFalse(StageEdits.hasWaypoint(quest, "go", FEAST));
        assertFalse(StageEdits.stage(quest, "go").has("waypoints"));
    }
}
