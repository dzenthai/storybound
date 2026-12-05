package dev.dzenthai.storybound.client.dev;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Regression checks for waypoint drafts and the editor's target switches, without opening a screen. */
class WaypointEditorTest {
    @Test
    void completePoiAndBossTargetsCanLeaveTheDraft() {
        for (String target : List.of(
                "{\"poi\":\"minecraft:meeting\"}",
                "{\"poi\":[\"minecraft:meeting\",\"minecraft:home\"]}",
                "{\"poi\":\"#minecraft:village\"}",
                "{\"boss\":\"mypack:wraith\"}")) {
            assertTrue(DevChecks.waypointTarget(waypoint(target)).isEmpty(), target);
        }
    }

    @Test
    void emptyPoiAndBossTargetsAskForTheirOwnKind() {
        for (String target : List.of("{\"poi\":\"\"}", "{\"poi\":[]}")) {
            assertEquals(DevUi.str("check.waypoint.poi"), DevChecks.waypointTarget(waypoint(target)).orElseThrow());
        }
        assertEquals(DevUi.str("check.waypoint.boss"),
                DevChecks.waypointTarget(waypoint("{\"boss\":\"\"}")).orElseThrow());
    }

    @Test
    void poiTargetsCannotLeaveCreatureTracks() {
        JsonObject poi = waypoint("{\"poi\":\"minecraft:meeting\"}");
        poi.add("trace", new JsonObject());
        assertEquals(DevUi.str("check.waypoint.trace_dynamic"), DevChecks.waypointTarget(poi).orElseThrow());

        JsonObject boss = waypoint("{\"boss\":\"mypack:wraith\"}");
        boss.add("trace", new JsonObject());
        assertTrue(DevChecks.waypointTarget(boss).isEmpty());

        var traceSchema = Schemas.properties(Schemas.definition(ClientDevStore.TYPE_WAYPOINT)).get("trace");
        var foundVariant = Schemas.variants(traceSchema).stream()
                .filter(v -> Schemas.properties(v).containsKey("from"))
                .findFirst()
                .orElseThrow();
        String fromDesc = Schemas.properties(foundVariant).get("from").description();
        assertFalse(fromDesc.isBlank());
        assertNotEquals(fromDesc, Schemas.localized(fromDesc, "ru_ru"), "trace.from must be translated");
    }

    @Test
    void choosingPoiStartsWithAnEmptyCatalogAndRemembersSelections() {
        JsonObject root = waypoint("{\"pos\":[1,64,2]}");
        FormView form = form(root);
        var schema = Schemas.properties(Schemas.definition(ClientDevStore.TYPE_WAYPOINT)).get("target");
        var variants = Schemas.variants(schema);

        form.switchTargetKind(List.of("target"), variants, "pos", "poi");
        assertTrue(root.getAsJsonObject("target").getAsJsonArray("poi").isEmpty(), "no blank ID in the catalog");
        assertEquals(DevUi.str("check.waypoint.poi"), DevChecks.waypointTarget(root).orElseThrow());

        form.writeIds(List.of("target"), "poi", List.of("minecraft:meeting"));
        root.getAsJsonObject("target").addProperty("range", 24);
        JsonObject chosen = root.getAsJsonObject("target").deepCopy();
        form.switchTargetKind(List.of("target"), variants, "poi", "pos");
        assertEquals(waypoint("{\"pos\":[1,64,2]}").get("target"), root.get("target"));
        form.switchTargetKind(List.of("target"), variants, "pos", "poi");
        assertEquals(chosen, root.get("target"), "the POI selection and range survive switching back");
        assertTrue(DevChecks.waypointTarget(root).isEmpty());
    }

    @Test
    void removingTheLastPoiKeepsItsFormAndItsDraftMessage() {
        JsonObject root = waypoint("{\"poi\":\"minecraft:meeting\",\"range\":24}");
        FormView form = form(root);
        form.writeIds(List.of("target"), "poi", List.of());
        var schema = Schemas.properties(Schemas.definition(ClientDevStore.TYPE_WAYPOINT)).get("target");
        var current = Schemas.variants(schema).get(Schemas.variantOf(schema, root.get("target")));
        assertTrue(Schemas.required(current).contains("poi"), "clearing the catalog must not turn the target into coordinates");
        assertEquals(24, root.getAsJsonObject("target").get("range").getAsInt());
        assertEquals(DevUi.str("check.waypoint.poi"), DevChecks.waypointTarget(root).orElseThrow());
        assertEquals(DevUi.str("check.waypoint.poi"), FormWaypoints.targetSummary(root.get("target")));
        form.writeIds(List.of("target"), "poi", List.of("minecraft:home"));
        assertTrue(DevChecks.waypointTarget(root).isEmpty());
        assertEquals(DevUi.str("waypoint.target.poi", "minecraft:home", 24), FormWaypoints.targetSummary(root.get("target")));

        root.add("place", JsonParser.parseString("{\"poi\":\"minecraft:meeting\"}"));
        form.writeIds(List.of("place"), "poi", List.of());
        assertFalse(root.getAsJsonObject("place").has("poi"), "optional POI filters still disappear when cleared");
    }

    @Test
    void poiFieldsUseTheCatalogAndTranslatedHints() {
        var schema = Schemas.properties(Schemas.definition(ClientDevStore.TYPE_WAYPOINT)).get("target");
        var poi = Schemas.variants(schema).stream().filter(variant -> Schemas.required(variant).contains("poi")).findFirst().orElseThrow();
        var fields = Schemas.properties(poi);
        assertEquals(Schemas.Kind.ID_LIST, Schemas.kind(fields.get("poi")));
        assertEquals(Catalog.Kind.POI, form(waypoint("{\"poi\":[]}")).picker("poi", poi).kind());
        for (String field : List.of("poi", "range")) {
            String description = fields.get(field).description();
            assertFalse(description.isBlank());
            assertNotEquals(description, Schemas.localized(description, "ru_ru"), field);
        }
    }

    @Test
    void sceneAnchorLocationAddWaypointAndLookAtSupportPoiWithTranslatedHints() {
        // Scene anchor (regression check for the broken id_or_list $ref).
        var sceneAnchor = Schemas.definition("scene.schema.json", "anchor");
        var anchorObject = Schemas.variants(sceneAnchor).stream().filter(v -> Schemas.properties(v).containsKey("poi")).findFirst().orElseThrow();
        var anchorFields = Schemas.properties(anchorObject);
        assertEquals(Schemas.Kind.ID_LIST, Schemas.kind(anchorFields.get("poi")));
        assertEquals(Catalog.Kind.POI, form(new JsonObject()).picker("poi", anchorObject).kind());

        // Location condition poi + poi_radius.
        var location = Schemas.typed(Schemas.logic("condition"), "location");
        var locFields = Schemas.properties(location);
        assertEquals(Schemas.Kind.ID_LIST, Schemas.kind(locFields.get("poi")));
        assertEquals(Catalog.Kind.POI, form(new JsonObject()).picker("poi", location).kind());
        for (String field : List.of("poi", "poi_radius")) {
            String description = locFields.get(field).description();
            assertFalse(description.isBlank(), "location." + field);
            assertNotEquals(description, Schemas.localized(description, "ru_ru"), "location." + field);
        }

        // add_waypoint poi + range and draft switching.
        var addWaypoint = Schemas.typed(Schemas.logic("action"), "add_waypoint");
        var addFields = Schemas.properties(addWaypoint);
        assertEquals(Schemas.Kind.ID_LIST, Schemas.kind(addFields.get("poi")));
        assertEquals(Catalog.Kind.POI, form(new JsonObject()).picker("poi", addWaypoint).kind());
        JsonObject root = JsonParser.parseString("{\"actions\":[{\"type\":\"add_waypoint\",\"id\":\"mypack:bell\",\"name\":\"Bell\"}]}").getAsJsonObject();
        FormView actionForm = form(root);
        List<Object> actionPath = List.of("actions", 0);
        actionForm.switchAddWaypointKind(actionPath, "here", "poi");
        assertTrue(root.getAsJsonArray("actions").get(0).getAsJsonObject().getAsJsonArray("poi").isEmpty());
        actionForm.writeIds(actionPath, "poi", List.of("minecraft:meeting"));
        actionForm.writeIds(actionPath, "poi", List.of());
        assertTrue(root.getAsJsonArray("actions").get(0).getAsJsonObject().has("poi"), "clearing the last POI keeps the POI mode");

        // Dialogue line look_at poi + radius.
        var line = Schemas.typed(Schemas.definition("dialogue.schema.json", "node"), "line");
        var lookAt = Schemas.properties(line).get("look_at");
        var lookFields = Schemas.properties(lookAt);
        assertEquals(Schemas.Kind.ID_LIST, Schemas.kind(lookFields.get("poi")));
        assertEquals(Catalog.Kind.POI, form(new JsonObject()).picker("poi", lookAt).kind());
        for (String field : List.of("poi", "radius")) {
            String description = lookFields.get(field).description();
            assertFalse(description.isBlank(), "look_at." + field);
            assertNotEquals(description, Schemas.localized(description, "ru_ru"), "look_at." + field);
        }

        // Scene action fallback anchor uses its own label and translated hint.
        for (String actionType : List.of("spawn_entity", "teleport", "run_script", "sound_at", "play_cutscene")) {
            var action = Schemas.typed(Schemas.logic("action"), actionType);
            var fallback = Schemas.properties(action).get("fallback");
            assertFalse(fallback.description().isBlank(), actionType + ".fallback");
            assertNotEquals(fallback.description(), Schemas.localized(fallback.description(), "ru_ru"), actionType + ".fallback");
            assertEquals(DevUi.text("field.anchor_fallback"), FormCore.fieldLabel("fallback", false, action), actionType + " label");
        }
    }

    private static JsonObject waypoint(String target) {
        return JsonParser.parseString("{\"name\":\"mypack.waypoint.test\",\"target\":" + target + "}").getAsJsonObject();
    }

    private static FormView form(JsonObject root) {
        return new FormView(new FormCore.Host() {
            @Override
            public JsonObject root() {
                return root;
            }

            @Override
            public String textKey(String path, String field) {
                return "mypack.waypoint.test." + path + field;
            }

            @Override
            public void edited() {}

            @Override
            public void changed() {}
        });
    }
}
