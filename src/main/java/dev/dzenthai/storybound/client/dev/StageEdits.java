package dev.dzenthai.storybound.client.dev;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * What the quest page writes when something is put on a stage or taken off it: a story event that waits for the stage
 * (a condition), a dialogue or a scene that the stage's start runs (its {@code on_enter}), a waypoint the stage shows.
 * Each edit changes the JSON in place and says whether it changed anything: what is there already is never written
 * twice, and taking off what is not there changes nothing.
 */
final class StageEdits {
    private StageEdits() {}

    /** The condition "the quest is at this stage", as the editor writes it. */
    static JsonObject atStage(ResourceLocation quest, String stage) {
        JsonObject condition = new JsonObject();
        condition.addProperty("type", "quest");
        condition.addProperty("quest", quest.toString());
        condition.addProperty("stage", stage);
        return condition;
    }

    /**
     * Makes a story event wait for the quest's stage: its conditions become that one alone when it has none, both when
     * it has one, one more when it has a list.
     */
    static boolean waitForStage(JsonObject event, ResourceLocation quest, String stage) {
        return addTo(event, "conditions", atStage(quest, stage));
    }

    /** Whether the event's {@code conditions} directly ask for this quest stage (removable by {@link #leaveStage}). */
    static boolean waitsForStage(JsonObject event, ResourceLocation quest, String stage) {
        return hasIn(event, "conditions", element -> isAtStage(element, quest, stage));
    }

    /** Removes the condition waiting for this quest stage from the event's {@code conditions}. */
    static boolean leaveStage(JsonObject event, ResourceLocation quest, String stage) {
        return removeFrom(event, "conditions", element -> isAtStage(element, quest, stage));
    }

    /** A {@code start_dialogue} or {@code play_scene} action at the stage's start ({@code field} the id's name in it). */
    static boolean runOnEnter(JsonObject quest, String stage, String actionType, String field, ResourceLocation id) {
        JsonObject target = stage(quest, stage);
        if (target == null) {
            return false;
        }
        JsonObject action = new JsonObject();
        action.addProperty("type", actionType);
        action.addProperty(field, id.toString());
        return addTo(target, "on_enter", action);
    }

    /** Whether the stage's {@code on_enter} runs this action pointing at {@code id}. */
    static boolean hasOnEnter(JsonObject quest, String stage, String actionType, String field, ResourceLocation id) {
        JsonObject target = stage(quest, stage);
        return target != null && hasIn(target, "on_enter", element -> isAction(element, actionType, field, id));
    }

    /** Removes the matching action from the stage's {@code on_enter}. */
    static boolean removeOnEnter(JsonObject quest, String stage, String actionType, String field, ResourceLocation id) {
        JsonObject target = stage(quest, stage);
        return target != null && removeFrom(target, "on_enter", element -> isAction(element, actionType, field, id));
    }

    /** The stage shows the waypoint ({@code waypoints}). */
    static boolean showWaypoint(JsonObject quest, String stage, ResourceLocation waypoint) {
        JsonObject target = stage(quest, stage);
        if (target == null) {
            return false;
        }
        JsonPrimitive id = new JsonPrimitive(waypoint.toString());
        if (target.get("waypoints") instanceof JsonArray list) {
            if (list.contains(id)) {
                return false;
            }
            list.add(id);
            return true;
        }
        if (target.get("waypoints") instanceof JsonPrimitive single) {
            if (single.equals(id)) {
                return false;
            }
            JsonArray list = new JsonArray();
            list.add(single);
            list.add(id);
            target.add("waypoints", list);
            return true;
        }
        JsonArray list = new JsonArray();
        list.add(id);
        target.add("waypoints", list);
        return true;
    }

    /** Whether the stage's {@code waypoints} lists this waypoint. */
    static boolean hasWaypoint(JsonObject quest, String stage, ResourceLocation waypoint) {
        JsonObject target = stage(quest, stage);
        String expected = waypoint.toString();
        return target != null && hasIn(target, "waypoints", element -> element instanceof JsonPrimitive p && p.getAsString().equals(expected));
    }

    /** Removes the waypoint from the stage's {@code waypoints}. */
    static boolean removeWaypoint(JsonObject quest, String stage, ResourceLocation waypoint) {
        JsonObject target = stage(quest, stage);
        if (target == null) {
            return false;
        }
        String expected = waypoint.toString();
        JsonElement present = target.get("waypoints");
        if (present instanceof JsonPrimitive p && p.getAsString().equals(expected)) {
            target.remove("waypoints");
            return true;
        }
        if (present instanceof JsonArray list) {
            boolean removed = false;
            for (int i = list.size() - 1; i >= 0; i--) {
                if (list.get(i) instanceof JsonPrimitive p && p.getAsString().equals(expected)) {
                    list.remove(i);
                    removed = true;
                }
            }
            if (removed && list.isEmpty()) {
                target.remove("waypoints");
            }
            return removed;
        }
        return false;
    }

    /** The quest's stage with this id, or null. */
    static @Nullable JsonObject stage(JsonObject quest, String id) {
        if (quest.get("stages") instanceof JsonArray stages) {
            for (JsonElement element : stages) {
                if (element instanceof JsonObject stage && stage.get("id") instanceof JsonPrimitive named && named.getAsString().equals(id)) {
                    return stage;
                }
            }
        }
        return null;
    }

    private static boolean isAtStage(JsonElement element, ResourceLocation quest, String stage) {
        return element instanceof JsonObject obj
                && obj.get("type") instanceof JsonPrimitive type && DevUi.shortId(type.getAsString()).equals("quest")
                && obj.get("quest") instanceof JsonPrimitive q && q.getAsString().equals(quest.toString())
                && obj.get("stage") instanceof JsonPrimitive s && s.getAsString().equals(stage);
    }

    private static boolean isAction(JsonElement element, String actionType, String field, ResourceLocation id) {
        return element instanceof JsonObject obj
                && obj.get("type") instanceof JsonPrimitive type && DevUi.shortId(type.getAsString()).equals(actionType)
                && obj.get(field) instanceof JsonPrimitive value && value.getAsString().equals(id.toString());
    }

    private static boolean hasIn(JsonObject owner, String field, java.util.function.Predicate<JsonElement> match) {
        JsonElement present = owner.get(field);
        if (present == null || present.isJsonNull()) {
            return false;
        }
        if (present instanceof JsonArray list) {
            for (JsonElement element : list) {
                if (match.test(element)) {
                    return true;
                }
            }
            return false;
        }
        return match.test(present);
    }

    /** Removes every matching entry from a single-or-list field, collapsing a one-item list back to a single object. */
    private static boolean removeFrom(JsonObject owner, String field, java.util.function.Predicate<JsonElement> match) {
        JsonElement present = owner.get(field);
        if (present == null || present.isJsonNull()) {
            return false;
        }
        if (present instanceof JsonArray list) {
            boolean removed = false;
            for (int i = list.size() - 1; i >= 0; i--) {
                if (match.test(list.get(i))) {
                    list.remove(i);
                    removed = true;
                }
            }
            if (!removed) {
                return false;
            }
            if (list.isEmpty()) {
                owner.remove(field);
            } else if (list.size() == 1) {
                owner.add(field, list.get(0));
            }
            return true;
        }
        if (match.test(present)) {
            owner.remove(field);
            return true;
        }
        return false;
    }

    /** One value into a field that holds one value or a list of them, unless an equal one is there. */
    private static boolean addTo(JsonObject owner, String field, JsonObject value) {
        JsonElement present = owner.get(field);
        if (present == null || present.isJsonNull()) {
            owner.add(field, value);
            return true;
        }
        if (present instanceof JsonArray list) {
            if (list.contains(value)) {
                return false;
            }
            list.add(value);
            return true;
        }
        if (present.equals(value)) {
            return false;
        }
        JsonArray list = new JsonArray();
        list.add(present);
        list.add(value);
        owner.add(field, list);
        return true;
    }
}
