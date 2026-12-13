package dev.dzenthai.storybound.client.dev;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.dzenthai.storybound.Storybound;
import dev.dzenthai.storybound.core.story.StoryFlow;
import dev.dzenthai.storybound.core.story.StoryLinks.Edge;
import dev.dzenthai.storybound.core.story.StoryLinks.NodeKey;
import dev.dzenthai.storybound.core.story.StoryLinks;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The dev mode's forms (from the schemas) and its edits of definition JSON, without the screen. */
class DevEditsTest {
    private static final ResourceLocation QUEST = Storybound.id("hunt");
    private static final ResourceLocation DIALOGUE = Storybound.id("elder");

    @BeforeEach
    void setUp() {
        ClientDevStore.setActiveLanguage("en_us");
        ClientDevStore.clearPendingTranslations("en_us");
    }

    private static JsonObject json(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }

    /** "Unlink the arrows" of a node: it ends the dialogue; what must lead somewhere leads to the end. */
    @Test
    void unlinkingANodeMakesItEndTheDialogue() {
        JsonObject line = JsonParser.parseString("{ \"type\": \"line\", \"speaker\": \"npc\", \"text\": \"Hi\", \"next\": \"ask\" }").getAsJsonObject();
        DialogueGraph.unlink(line);
        assertFalse(line.has("next"));
        JsonObject condition = JsonParser.parseString("{ \"type\": \"condition\", \"then\": \"a\", \"else\": \"b\" }").getAsJsonObject();
        DialogueGraph.unlink(condition);
        assertEquals("@end", condition.get("then").getAsString());
        assertEquals("@end", condition.get("else").getAsString());
        JsonObject choice = JsonParser.parseString("""
                { "type": "choice", "options": [ { "text": "A", "next": "a" } ], "timeout": { "seconds": 5, "next": "b" } }""").getAsJsonObject();
        DialogueGraph.unlink(choice);
        assertFalse(choice.getAsJsonArray("options").get(0).getAsJsonObject().has("next"));
        assertEquals("@end", choice.getAsJsonObject("timeout").get("next").getAsString(), "the timer must lead somewhere");
        JsonObject random = JsonParser.parseString("{ \"type\": \"random\", \"options\": [ { \"weight\": 2, \"next\": \"a\" } ] }").getAsJsonObject();
        DialogueGraph.unlink(random);
        assertEquals("@end", random.getAsJsonArray("options").get(0).getAsJsonObject().get("next").getAsString());
        JsonObject jump = JsonParser.parseString("{ \"type\": \"jump\", \"node\": \"a\" }").getAsJsonObject();
        DialogueGraph.unlink(jump);
        assertEquals("a", jump.get("node").getAsString(), "a jump is its arrow");
    }

    @Test
    void everyDefinitionHasASchemaForItsForm() {
        for (String type : List.of("quest", "dialogue", "npc_binding", "document", "waypoint", "boss", "codex", "event", "flag", "chapter", "dialogue_layout")) {
            assertNotNull(Schemas.definition(Storybound.id(type)), type);
        }
    }

    @Test
    void fieldsBecomeTheRightControls() {
        Map<String, Schemas.Node> quest = Schemas.properties(Schemas.definition(ClientDevStore.TYPE_QUEST));
        assertEquals(Schemas.Kind.TEXT, Schemas.kind(quest.get("title")));
        assertEquals(Schemas.Kind.ENUM, Schemas.kind(quest.get("scope")));
        assertEquals(Schemas.Kind.BOOLEAN, Schemas.kind(quest.get("notify")));
        assertEquals(Schemas.Kind.OBJECT, Schemas.kind(quest.get("start")));
        assertEquals(Schemas.Kind.LIST, Schemas.kind(quest.get("stages")));
        assertEquals(Schemas.Kind.CONDITIONS, Schemas.kind(quest.get("fail_when")));
        // Rewards are the object (the older action list is turned into it when opened); its actions are a list of actions.
        assertEquals(Schemas.Kind.OBJECT, Schemas.kind(quest.get("rewards")));
        assertEquals(Schemas.Kind.ACTIONS, Schemas.kind(Schemas.properties(quest.get("rewards")).get("actions")));
        assertTrue(Schemas.isOldActionList(quest.get("rewards"), JsonParser.parseString("[ { \"type\": \"give_item\", \"item\": \"minecraft:bread\" } ]")));
        assertTrue(Schemas.isOldActionList(quest.get("rewards"), JsonParser.parseString("{ \"type\": \"give_item\", \"item\": \"minecraft:bread\" }")));
        assertFalse(Schemas.isOldActionList(quest.get("rewards"), JsonParser.parseString("{ \"xp\": 5 }")));
        Schemas.Node objective = Schemas.items(Schemas.properties(Schemas.items(quest.get("stages"))).get("objectives"));
        assertEquals(Schemas.Kind.TRIGGER, Schemas.kind(Schemas.properties(objective).get("trigger")));
        assertEquals(Schemas.Kind.INTEGER, Schemas.kind(Schemas.properties(objective).get("count")));
        assertEquals(Schemas.Kind.VARIANTS, Schemas.kind(Schemas.properties(Schemas.definition(ClientDevStore.TYPE_WAYPOINT)).get("target")));

        Schemas.Node killed = Schemas.typed(Schemas.logic("trigger"), "storybound:entity_killed");
        // Types or a selector: edited as a selector, whose type is the list.
        assertTrue(FormEntities.isTypesOrSelector(Schemas.properties(killed).get("entity")));
        assertTrue(FormEntities.isTypesOrSelector(Schemas.properties(Schemas.typed(Schemas.logic("condition"), "entities")).get("entity")));
        Schemas.Node waypoint = Schemas.typed(Schemas.logic("action"), "add_waypoint");
        assertEquals(Schemas.Kind.POSITION, Schemas.kind(Schemas.properties(waypoint).get("pos")));
        // A uuid gets "point at an entity in the world" instead of the mob catalog.
        // An NPC binding's entity is one selector or a list of them.
        List<Schemas.Node> entity = Schemas.variants(Schemas.properties(Schemas.definition(ClientDevStore.TYPE_NPC)).get("entity"));
        assertEquals(2, entity.size());
        assertEquals("entity_selector", entity.get(0).ref());
        assertEquals("entity_selector", Schemas.resolve(Schemas.items(entity.get(1))).ref());
        Map<String, Schemas.Node> selector = Schemas.properties(entity.get(0));
        assertTrue(Schemas.isUuid(selector.get("uuid")));
        assertFalse(Schemas.isUuid(selector.get("type")));
        assertFalse(Schemas.isUuid(selector.get("tag")));
        assertTrue(Schemas.logicTypes(Schemas.Logic.CONDITION).containsAll(List.of("flag", "time", "kubejs")));
        assertTrue(Schemas.logicTypes(Schemas.Logic.TRIGGER).contains("custom"));
        assertNull(Schemas.typed(Schemas.logic("action"), "othermod:dance"), "another mod's type has no schema here");
    }

    @Test
    void variantsAreToldApartByTheirFields() {
        Schemas.Node target = Schemas.properties(Schemas.definition(ClientDevStore.TYPE_WAYPOINT)).get("target");
        assertEquals(2, Schemas.variantOf(target, json("{ \"structure\": \"#minecraft:village\" }")));
        JsonObject point = Schemas.skeleton(Schemas.variants(target).get(0));
        assertEquals("[0,64,0]", point.get("pos").toString(), "a new point starts at sea level");
    }

    @Test
    void formsWriteIntoListsWithoutBreakingThem() {
        JsonObject root = json("{ \"leads_to\": [ {} ], \"on_complete\": { \"type\": \"notify\" } }");
        FormView form = new FormView(new FormView.Host() {
            @Override
            public JsonObject root() {
                return root;
            }

            @Override
            public String textKey(String path, String field) {
                return path + field;
            }

            @Override
            public void edited() {}

            @Override
            public void changed() {}
        });
        form.ensureObject(List.of("leads_to", 0)).addProperty("type", "quest");
        assertEquals("[{\"type\":\"quest\"}]", root.get("leads_to").toString(), "a field of a list element: the list stays a list");
        form.ensureObject(List.of("on_complete", 1)).addProperty("type", "end_dialogue");
        assertEquals("[{\"type\":\"notify\"},{\"type\":\"end_dialogue\"}]", root.get("on_complete").toString(),
                "a single action becomes the first element of a list");
        form.ensureObject(List.of("start", "trigger")).addProperty("type", "custom");
        assertEquals("{\"trigger\":{\"type\":\"custom\"}}", root.get("start").toString(), "missing objects are made");
        JsonElement rewards = form.ensureParent(List.of("on_complete", 1));
        assertTrue(rewards.isJsonArray() && rewards.getAsJsonArray().size() == 2, "replacing one action of a list goes through the list, which keeps the others");
    }

    @Test
    void typedTextBecomesTheRightValue() {
        assertEquals("[\"a\",\"b\"]", FormView.parse(Schemas.Kind.ID_LIST, "a, b").toString());
        assertEquals("\"a\"", FormView.parse(Schemas.Kind.ID_LIST, "a").toString());
        assertEquals("[1,2.5,3]", FormView.parse(Schemas.Kind.POSITION, "1 2.5 3").toString());
        assertNull(FormView.parse(Schemas.Kind.POSITION, "1 2"));
        assertNull(FormView.parse(Schemas.Kind.INTEGER, "x"), "not a number: the box turns red, the value stays");
        assertEquals("true", FormView.parse(Schemas.Kind.LITERAL, "true").toString());
        assertEquals("5", FormView.parse(Schemas.Kind.LITERAL, "5").toString());
        assertEquals("\"north\"", FormView.parse(Schemas.Kind.LITERAL, "north").toString());
        assertEquals("\"minecraft:wolf\"", FormView.parse(Schemas.Kind.RAW, "minecraft:wolf").toString(), "no quotes needed");
        assertEquals("{\"type\":\"minecraft:wolf\"}", FormView.parse(Schemas.Kind.RAW, "{\"type\":\"minecraft:wolf\"}").toString());
    }

    @Test
    void linksAreWrittenIntoTheFirstNode() {
        NodeKey npc = new NodeKey(ClientDevStore.TYPE_NPC, Storybound.id("smith"));
        NodeKey dialogue = new NodeKey(ClientDevStore.TYPE_DIALOGUE, DIALOGUE);
        NodeKey quest = new NodeKey(ClientDevStore.TYPE_QUEST, QUEST);
        NodeKey next = new NodeKey(ClientDevStore.TYPE_QUEST, Storybound.id("next"));
        JsonObject binding = new JsonObject();
        assertTrue(StoryEdits.link(binding, npc, dialogue));
        assertTrue(StoryEdits.link(binding, npc, dialogue));
        assertEquals(10, binding.getAsJsonArray("dialogues").get(1).getAsJsonObject().get("priority").getAsInt());

        JsonObject first = json("{ \"on_complete\": { \"type\": \"set_flag\", \"key\": \"x:done\" } }");
        assertTrue(StoryEdits.link(first, quest, next));
        JsonArray onComplete = first.getAsJsonArray("on_complete");
        assertEquals(2, onComplete.size(), "an action written as a single object is kept");
        assertEquals("set_flag", onComplete.get(0).getAsJsonObject().get("type").getAsString());

        assertFalse(StoryEdits.link(new JsonObject(), dialogue, npc), "no such link");
    }

    /**
     * An arrow from a waypoint to an NPC: the waypoint points at it, whatever it pointed at before; unlinking leaves
     * the target to choose again (the form then says "Choose the NPC"); not the other way round.
     */
    @Test
    void aWaypointIsLinkedToTheNpcItPointsAt() {
        NodeKey waypoint = new NodeKey(ClientDevStore.TYPE_WAYPOINT, Storybound.id("to_smith"));
        NodeKey npc = new NodeKey(ClientDevStore.TYPE_NPC, Storybound.id("smith"));
        JsonObject marker = json("{ \"name\": \"x\", \"target\": { \"pos\": [ 1, 2, 3 ] } }");
        assertTrue(StoryEdits.link(marker, waypoint, npc));
        assertEquals("{\"npc\":\"storybound:smith\"}", marker.get("target").toString(), "it points at the NPC now");
        assertTrue(StoryEdits.refersTo(marker, npc));
        assertTrue(StoryEdits.unlink(marker, npc));
        assertEquals("{}", marker.get("target").toString(), "unlinked: the target is left to choose");
        assertFalse(StoryEdits.link(new JsonObject(), npc, waypoint), "not from the NPC");
    }

    /**
     * Arrows from an NPC to phrases: its chatter first, then for when it is hit, then a click entry; phrases point at
     * nothing (a line no longer starts a dialogue). Unlinking takes a click entry and a chatter variant with the
     * phrases, the chatter only when nothing else is left in it, and a hit's dialogue but not the reaction.
     */
    @Test
    void phrasesAreLinkedFromTheNpcOnly() {
        NodeKey npc = new NodeKey(ClientDevStore.TYPE_NPC, Storybound.id("smith"));
        NodeKey wolves = new NodeKey(ClientDevStore.TYPE_PHRASES, Storybound.id("wolves"));
        NodeKey thanks = new NodeKey(ClientDevStore.TYPE_PHRASES, Storybound.id("thanks"));
        NodeKey dialogue = new NodeKey(ClientDevStore.TYPE_DIALOGUE, DIALOGUE);
        JsonObject binding = new JsonObject();
        assertTrue(StoryEdits.link(binding, npc, wolves));
        assertEquals("storybound:wolves", binding.getAsJsonObject("chatter").get("phrases").getAsString(), "first: its chatter");
        assertTrue(StoryEdits.link(binding, npc, wolves));
        assertEquals("storybound:wolves", binding.getAsJsonObject("when_attacked").get("phrases").getAsString(), "then: when it is hit");
        assertTrue(StoryEdits.link(binding, npc, thanks));
        assertEquals("storybound:thanks", binding.getAsJsonArray("dialogues").get(0).getAsJsonObject().get("phrases").getAsString(),
                "then a click entry, not replacing what it says when hit");
        assertEquals("storybound:wolves", binding.getAsJsonObject("when_attacked").get("phrases").getAsString());
        assertFalse(StoryEdits.link(new JsonObject(), wolves, dialogue), "phrases point at nothing");

        JsonObject chatty = json("{ \"chatter\": { \"phrases\": \"storybound:wolves\", \"variants\": [ { \"phrases\": \"storybound:thanks\" } ] },"
                + " \"dialogues\": [ { \"phrases\": \"storybound:thanks\" }, { \"dialogue\": \"" + DIALOGUE + "\" } ],"
                + " \"when_attacked\": { \"reaction\": \"flee\", \"dialogue\": \"" + DIALOGUE + "\" } }");
        assertTrue(StoryEdits.unlink(chatty, thanks));
        assertEquals(1, chatty.getAsJsonArray("dialogues").size(), "the click entry of those phrases goes");
        assertEquals(0, chatty.getAsJsonObject("chatter").getAsJsonArray("variants").size(), "so does the variant");
        assertEquals("storybound:wolves", chatty.getAsJsonObject("chatter").get("phrases").getAsString(), "the chatter keeps its own");
        assertTrue(StoryEdits.unlink(chatty, wolves));
        assertFalse(chatty.has("chatter"), "nothing left to say: the chatter goes");
        assertTrue(StoryEdits.unlink(chatty, dialogue));
        assertFalse(chatty.getAsJsonObject("when_attacked").has("dialogue"), "the hit's dialogue goes");
        assertEquals("flee", chatty.getAsJsonObject("when_attacked").get("reaction").getAsString(), "the reaction stays");
    }

    @Test
    void unlinkingRemovesWhatCanGoAndKeepsTheRest() {
        NodeKey waypoint = new NodeKey(ClientDevStore.TYPE_WAYPOINT, Storybound.id("den"));
        NodeKey dialogue = new NodeKey(ClientDevStore.TYPE_DIALOGUE, DIALOGUE);
        NodeKey document = new NodeKey(ClientDevStore.TYPE_DOCUMENT, Storybound.id("letter"));
        JsonObject quest = json("""
                { "start": { "trigger": { "type": "dialogue_ended", "dialogue": "storybound:elder" } },
                  "stages": [ { "id": "a", "waypoints": ["storybound:den", "storybound:camp"], "objectives": [
                      { "id": "talk", "trigger": { "type": "dialogue_ended", "dialogue": "storybound:elder" } },
                      { "id": "kill", "trigger": { "type": "entity_killed", "entity": "minecraft:wolf" } } ] } ],
                  "on_complete": { "type": "give_document", "document": "storybound:letter" } }
                """);
        assertTrue(StoryEdits.unlink(quest, waypoint));
        JsonObject stage = quest.getAsJsonArray("stages").get(0).getAsJsonObject();
        assertEquals("[\"storybound:camp\"]", stage.getAsJsonArray("waypoints").toString(), "only the deleted waypoint goes");
        assertTrue(StoryEdits.unlink(quest, dialogue));
        assertFalse(quest.has("start"), "a start waiting for the dialogue goes");
        assertEquals(1, stage.getAsJsonArray("objectives").size(), "and so does the objective waiting for it");
        assertTrue(StoryEdits.unlink(quest, document));
        assertEquals("[]", quest.get("on_complete").toString(), "a single action becomes an empty list");
        assertFalse(StoryEdits.unlink(quest, document), "nothing left to remove");

        JsonObject npc = json("{ \"dialogues\": [ { \"dialogue\": \"storybound:elder\" }, { \"dialogue\": \"storybound:other\" } ] }");
        assertTrue(StoryEdits.unlink(npc, dialogue));
        assertEquals(1, npc.getAsJsonArray("dialogues").size());

        JsonObject event = json("{ \"trigger\": { \"type\": \"document_read\", \"document\": \"storybound:letter\" }, \"actions\": [] }");
        assertFalse(StoryEdits.unlink(event, document), "a story event's trigger stays: removing it would break the event");
        assertTrue(StoryEdits.refersTo(event, document), "and it still counts as a reference");
    }

    @Test
    void scriptBlocksAreLinkedByTheirHandler() {
        ResourceLocation block = Storybound.id("burn_block");
        ClientDevStore.setSnapshot(Map.of(ClientDevStore.TYPE_SCRIPT, Map.of(block, "{ \"hook\": \"mypack:burn_village\" }")), List.of(), "en_us", List.of("en_us"));
        NodeKey script = new NodeKey(ClientDevStore.TYPE_SCRIPT, block);
        NodeKey dialogue = new NodeKey(ClientDevStore.TYPE_DIALOGUE, DIALOGUE);
        NodeKey quest = new NodeKey(ClientDevStore.TYPE_QUEST, QUEST);

        JsonObject talk = json("{ \"start\": \"a\", \"nodes\": { \"a\": { \"type\": \"line\", \"speaker\": \"npc\", \"text\": \"x\" } },"
                + " \"on_abort\": { \"type\": \"kubejs\", \"id\": \"mypack:burn_village\" } }");
        assertTrue(StoryEdits.link(talk, dialogue, script));
        JsonObject ending = DialogueGraph.node(talk, "script_burn_village");
        assertEquals("mypack:burn_village", ending.getAsJsonArray("actions").get(0).getAsJsonObject().get("id").getAsString(),
                "the dialogue ends by running the handler, not the block's id");

        JsonObject block1 = new JsonObject();
        assertTrue(StoryEdits.link(block1, script, quest));
        assertTrue(StoryEdits.link(block1, script, quest), "linking twice");
        assertEquals("[{\"type\":\"quest\",\"id\":\"storybound:hunt\"}]", block1.get("leads_to").toString(), "is kept once");
        assertTrue(StoryEdits.unlink(block1, quest));
        assertEquals("[]", block1.get("leads_to").toString());

        JsonObject guarded = json("{ \"conditions\": { \"type\": \"kubejs\", \"id\": \"mypack:burn_village\" },"
                + " \"actions\": [ { \"type\": \"kubejs\", \"id\": \"mypack:burn_village\" } ] }");
        assertTrue(StoryEdits.unlink(guarded, script));
        assertEquals("[]", guarded.get("actions").toString(), "the action running it goes");
        assertTrue(guarded.has("conditions"), "a condition asking it stays");
        assertTrue(StoryEdits.unlink(talk, script));
        assertEquals("[]", talk.get("on_abort").toString());
        ClientDevStore.setSnapshot(Map.of(), List.of(), "en_us", List.of("en_us"));
    }

    @Test
    void aQuestATalkAndAnEventRunAScriptOfCommands() {
        NodeKey script = new NodeKey(ClientDevStore.TYPE_VANILLA_SCRIPT, new ResourceLocation("mypack:camp"));
        String run = "{\"type\":\"run_script\",\"script\":\"mypack:camp\"}";

        JsonObject quest = new JsonObject();
        assertTrue(StoryEdits.link(quest, new NodeKey(ClientDevStore.TYPE_QUEST, QUEST), script));
        assertTrue(StoryEdits.link(quest, new NodeKey(ClientDevStore.TYPE_QUEST, QUEST), script), "linking twice");
        assertEquals("[" + run + "]", quest.get("on_start").toString(), "a quest runs it when it starts, once");

        JsonObject talk = json("{ \"start\": \"a\", \"nodes\": { \"a\": { \"type\": \"line\", \"speaker\": \"npc\", \"text\": \"x\" } } }");
        assertTrue(StoryEdits.link(talk, new NodeKey(ClientDevStore.TYPE_DIALOGUE, DIALOGUE), script));
        assertEquals("[" + run + "]", DialogueGraph.node(talk, "script_camp").getAsJsonArray("actions").toString(), "a talk at its end");

        JsonObject event = json("{ \"trigger\": { \"type\": \"login\" }, \"actions\": [] }");
        assertTrue(StoryEdits.link(event, new NodeKey(ClientDevStore.TYPE_EVENT, new ResourceLocation("mypack:dawn")), script));
        assertEquals("[" + run + "]", event.get("actions").toString(), "a story event with its actions");

        assertFalse(StoryEdits.link(new JsonObject(), new NodeKey(ClientDevStore.TYPE_NPC, new ResourceLocation("mypack:smith")), script),
                "an NPC has no such link");
        for (JsonObject from : List.of(quest, talk, event)) {
            assertTrue(StoryEdits.refersTo(from, script));
            assertTrue(StoryEdits.unlink(from, script), "✕ takes it out of " + from);
            assertFalse(StoryEdits.refersTo(from, script));
        }
    }

    @Test
    void descriptionsComeInTheGamesLanguage() {
        assertEquals(dev.dzenthai.storybound.TestTranslations.russian("fixture.schema.first_node"), Schemas.localized("The first node.", "ru_ru"));
        assertEquals("The first node.", Schemas.localized("The first node.", "de_de"), "a language without translations shows English");
        assertEquals("Written since.", Schemas.localized("Written since.", "ru_ru"), "a description not translated yet shows as written");
    }

    @Test
    void readyMadeLinesForSchedulesAndRelationships() {
        ClientDevStore.setSnapshot(Map.of(ClientDevStore.TYPE_FLAG, Map.of(new ResourceLocation("mypack:rep/elder"), "{ \"type\": \"int\" }",
                new ResourceLocation("mypack:gold"), "{ \"type\": \"int\" }")), List.of(), "en_us", List.of("en_us"));
        assertEquals(List.of(new ResourceLocation("mypack:rep/elder")), FormView.relationshipScales(), "only rep/ flags are scales");
        List<String> actions = FormView.quick(Schemas.Logic.ACTION).stream().map(line -> line.element().toString()).toList();
        assertEquals(List.of("{\"type\":\"add_var\",\"key\":\"mypack:rep/elder\",\"amount\":10}", "{\"type\":\"add_var\",\"key\":\"mypack:rep/elder\",\"amount\":-10}"), actions);
        List<String> conditions = FormView.quick(Schemas.Logic.CONDITION).stream().map(line -> line.element().toString()).toList();
        assertTrue(conditions.contains("{\"type\":\"time\",\"period\":\"night\"}"), "an NPC's schedule: " + conditions);
        assertTrue(conditions.contains("{\"type\":\"var\",\"key\":\"mypack:rep/elder\",\"op\":\">=\",\"value\":20}"));
        assertEquals(List.of("{\"type\":\"observed\"}"), FormView.quick(Schemas.Logic.TRIGGER).stream().map(line -> line.element().toString()).toList(),
                "observing on top of every trigger list");
        ClientDevStore.setSnapshot(Map.of(), List.of(), "en_us", List.of("en_us"));
    }

    @Test
    void handlersWithoutABlockShowAsBlocksFromTheScript() {
        ResourceLocation block = Storybound.id("burn_block");
        // The story whose handlers these are: a story shows blocks for its own handlers.
        ClientDevStore.setNamespace("mypack");
        ClientDevStore.setSnapshot(Map.of(ClientDevStore.TYPE_SCRIPT, Map.of(block, "{ \"hook\": \"mypack:burn_village\" }"),
                ClientDevStore.TYPE_QUEST, Map.of(QUEST, "{}")), List.of(), "en_us", List.of("en_us"));
        ClientDevStore.setScripts("""
                { "kubejs": true, "actions": ["mypack:burn_village", "mypack:ring_bell"], "files": [
                  { "path": "storybound/mypack/village.js", "actions": ["mypack:burn_village", "mypack:ring_bell"], "conditions": ["mypack:is_night"],
                    "listeners": [], "ids": [], "leads_to": [ { "type": "quest", "id": "storybound:hunt" } ] } ] }
                """);
        ResourceLocation bell = new ResourceLocation("mypack:ring_bell");
        assertEquals(Set.of(block, bell, new ResourceLocation("mypack:is_night")), ClientDevStore.byType(ClientDevStore.TYPE_SCRIPT).keySet(),
                "a handler a block stands for is not shown twice; the others are");
        assertTrue(ClientDevStore.isDerivedScript(bell) && !ClientDevStore.isDerivedScript(block));
        assertEquals("storybound/mypack/village.js", ClientDevStore.scriptFile(bell));
        assertEquals(ClientDevStore.ScriptState.READY, ClientDevStore.scriptState(bell));
        assertTrue(ClientDevStore.collectEdges().contains(new Edge(new NodeKey(ClientDevStore.TYPE_SCRIPT, bell), new NodeKey(ClientDevStore.TYPE_QUEST, QUEST), "leads")),
                "a leads_to comment in the file draws an arrow");
        ClientDevStore.setScripts("{}");
        ClientDevStore.setSnapshot(Map.of(), List.of(), "en_us", List.of("en_us"));
        ClientDevStore.setNamespace(Storybound.MOD_ID);
    }

    @Test
    void aDeletedBlockWhoseHandlerLivesOnStaysHidden() {
        ResourceLocation block = Storybound.id("burn_block");
        // The story whose handlers these are: a story shows blocks for its own handlers.
        ClientDevStore.setNamespace("mypack");
        ResourceLocation bell = new ResourceLocation("mypack:ring_bell");
        ClientDevStore.setSnapshot(Map.of(ClientDevStore.TYPE_SCRIPT, Map.of(
                block, "{ \"hook\": \"mypack:burn_village\", \"hidden\": true }",
                bell, "{ \"file\": \"storybound/mypack/village.js\", \"hidden\": true }")), List.of(), "en_us", List.of("en_us"));
        ClientDevStore.setScripts("""
                { "kubejs": true, "actions": ["mypack:burn_village", "mypack:ring_bell"], "files": [
                  { "path": "storybound/mypack/village.js", "actions": ["mypack:burn_village", "mypack:ring_bell"], "conditions": [],
                    "listeners": [], "ids": [], "leads_to": [] } ] }
                """);
        assertTrue(ClientDevStore.byType(ClientDevStore.TYPE_SCRIPT).isEmpty(),
                "hidden blocks are off the canvas, and their handlers get no block from the script either");
        ClientDevStore.setSnapshot(Map.of(), List.of(), "en_us", List.of("en_us"));
        assertTrue(ClientDevStore.scriptRegistered(bell), "a block from the script stands for a live handler: deleting it hides it");
        assertTrue(ClientDevStore.isDerivedScript(bell), "without its file the block comes back from the script");
        ClientDevStore.setScripts("{}");
        ClientDevStore.setNamespace(Storybound.MOD_ID);
    }

    @Test
    void aQuestStartContinuesTheConversationInsteadOfCuttingIt() {
        JsonObject dialogue = json("""
                { "start": "greet", "nodes": {
                    "greet": { "type": "line", "speaker": "npc", "text": "a", "next": "ask" },
                    "ask": { "type": "line", "speaker": "npc", "text": "b" } } }
                """);
        StoryEdits.addQuestStart(dialogue, QUEST);
        JsonObject nodes = dialogue.getAsJsonObject("nodes");
        assertEquals("ask", nodes.getAsJsonObject("greet").get("next").getAsString(), "the start still leads on");
        assertEquals("start_quest_hunt", nodes.getAsJsonObject("ask").get("next").getAsString(), "the last line leads to the quest");
        assertEquals("end", nodes.getAsJsonObject("start_quest_hunt").get("type").getAsString());
    }

    @Test
    void theQuestGiverSaysSomethingElseBeforeDuringAndAfter() {
        ResourceLocation quest = Storybound.id("quest_2");
        ResourceLocation offer = Storybound.id("dialogue_5");
        ClientDevStore.setSnapshot(Map.of(
                ClientDevStore.TYPE_DIALOGUE, Map.of(offer, """
                        { "start": "greet", "nodes": { "greet": { "type": "end",
                          "actions": { "type": "storybound:set_quest_state", "quest": "storybound:quest_2", "state": "active" } } } }"""),
                ClientDevStore.TYPE_NPC, Map.of(Storybound.id("npc_6"), """
                        { "entity": { "type": "minecraft:villager", "tag": "npc_6" }, "dialogues": [ { "dialogue": "storybound:dialogue_5" } ] }""")
        ), List.of(), "en_us", List.of("en_us"));
        QuestGiver.Giver giver = QuestGiver.find(quest);
        assertNotNull(giver, "the NPC whose dialogue gives the quest");
        assertEquals(Map.of(QuestGiver.Phase.BEFORE, offer), giver.dialogues(), "the dialogue giving it is \"before\"");

        JsonObject binding = ClientDevStore.parseObject(ClientDevStore.getJson(ClientDevStore.TYPE_NPC, Storybound.id("npc_6")));
        QuestGiver.addEntry(binding, Storybound.id("thanks"), quest, QuestGiver.Phase.AFTER);
        JsonArray entries = binding.getAsJsonArray("dialogues");
        assertEquals("unknown", entries.get(0).getAsJsonObject().getAsJsonObject("conditions").get("state").getAsString(),
                "the offer stops once the quest is known");
        JsonObject thanks = entries.get(1).getAsJsonObject();
        assertEquals(20, thanks.get("priority").getAsInt());
        assertEquals("completed", thanks.getAsJsonObject("conditions").get("state").getAsString());
        assertEquals(Map.of(QuestGiver.Phase.BEFORE, offer, QuestGiver.Phase.AFTER, Storybound.id("thanks")), QuestGiver.phases(binding, quest));
        // Adding another phase leaves the offer's condition as it is.
        QuestGiver.addEntry(binding, Storybound.id("reminder"), quest, QuestGiver.Phase.DURING);
        assertEquals(3, entries.size());
        assertEquals(QuestGiver.Phase.DURING, QuestGiver.phaseOf(entries.get(2).getAsJsonObject(), quest));
        assertNull(QuestGiver.phaseOf(json("{ \"conditions\": [ { \"type\": \"quest\", \"quest\": \"storybound:quest_2\", \"stage\": \"x\" } ] }"), quest),
                "a stage is not a phase");

        // With entries asking for the quest, the NPC is still where the quest starts on the map.
        ClientDevStore.setSnapshot(Map.of(
                ClientDevStore.TYPE_DIALOGUE, Map.of(offer, ClientDevStore.getJson(ClientDevStore.TYPE_DIALOGUE, offer)),
                ClientDevStore.TYPE_NPC, Map.of(Storybound.id("npc_6"), DevUi.GSON.toJson(binding))), List.of(), "en_us", List.of("en_us"));
        List<StoryLinks.Edge> edges = ClientDevStore.collectEdges();
        assertEquals(List.of(new NodeKey(ClientDevStore.TYPE_NPC, Storybound.id("npc_6")), new NodeKey(ClientDevStore.TYPE_DIALOGUE, offer)),
                StoryFlow.entries(edges).get(new NodeKey(ClientDevStore.TYPE_QUEST, quest)));
        ClientDevStore.setSnapshot(Map.of(), List.of(), "en_us", List.of("en_us"));
    }

    @Test
    void aScriptHandlerRenamedMovesWhatRanIt() {
        JsonObject quest = json("""
                { "on_complete": [ { "type": "storybound:kubejs", "id": "storybound:script_3" }, { "type": "set_flag", "key": "a:b" } ],
                  "start": { "conditions": { "type": "kubejs", "id": "storybound:script_3" } },
                  "rewards": { "actions": { "type": "kubejs", "id": "storybound:other" } } }
                """);
        assertTrue(StoryEdits.renameScriptHook(quest, "storybound:script_3", "storybound:script_2"));
        assertEquals("storybound:script_2", quest.getAsJsonArray("on_complete").get(0).getAsJsonObject().get("id").getAsString());
        assertEquals("storybound:script_2", quest.getAsJsonObject("start").getAsJsonObject("conditions").get("id").getAsString(), "conditions too");
        assertEquals("storybound:other", quest.getAsJsonObject("rewards").getAsJsonObject("actions").get("id").getAsString(), "other handlers stay");
        assertFalse(StoryEdits.renameScriptHook(quest, "storybound:script_3", "storybound:script_2"), "nothing left to change");
        assertEquals("storybound:script_3", StoryEdits.hookOf(Storybound.id("script_3"), new JsonObject()), "without a hook, the block's id");
    }

    @Test
    void aChoiceButtonGetsPastItsDefault() {
        // The server leaves the default out, so unset is "screen": the next press must give "hud", not "screen" again.
        List<String> presentation = List.of("", "screen", "hud", "bubble");
        assertEquals("hud", FormView.nextChoice(presentation, "", "screen"));
        assertEquals("bubble", FormView.nextChoice(presentation, "hud", "screen"));
        assertEquals("", FormView.nextChoice(presentation, "bubble", "screen"), "then back to unset (the default)");
        assertEquals("hud", FormView.nextChoice(presentation, "screen", "screen"), "a default written by hand moves on too");
        assertEquals("a", FormView.nextChoice(List.of("", "a", "b"), "", null), "without a default unset is its own step");
        assertEquals("off", FormView.nextChoice(List.of("auto", "off"), "", "auto"), "a required field with a default");
        List<String> style = List.of("", "stars", "levels");
        assertEquals("stars", FormView.nextChoice(style, "", "levels"), "the default last: unset goes on to the first choice");
        assertEquals("levels", FormView.nextChoice(style, "stars", "levels"));
        assertEquals("stars", FormView.nextChoice(style, "levels", "levels"), "unset after the default means the same, so it is passed over");
        assertEquals("", FormView.nextChoice(List.of("", "levels"), "", "levels"), "nothing else to go to: it stays");
    }

    @Test
    void secondLinkAddsToTheEndingInsteadOfReplacingIt() {
        // The bug: each link pointed the start at a new end node, so the earlier endings were never reached.
        JsonObject dialogue = json("""
                { "start": "greet", "nodes": {
                    "greet": { "type": "line", "speaker": "npc", "text": "a" } } }
                """);
        StoryEdits.addQuestStart(dialogue, QUEST);
        StoryEdits.addGiveDocument(dialogue, Storybound.id("letter"));
        StoryEdits.addQuestStart(dialogue, QUEST);
        JsonObject nodes = dialogue.getAsJsonObject("nodes");
        assertEquals("start_quest_hunt", nodes.getAsJsonObject("greet").get("next").getAsString());
        assertEquals(2, nodes.size(), "one ending, no unreachable nodes");
        JsonArray actions = nodes.getAsJsonObject("start_quest_hunt").getAsJsonArray("actions");
        assertEquals(2, actions.size(), "the quest start and the document, the quest only once");
        assertEquals("give_document", actions.get(1).getAsJsonObject().get("type").getAsString());
    }

    @Test
    void anEndingWrittenByHandGetsTheAction() {
        JsonObject dialogue = json("""
                { "start": "greet", "nodes": {
                    "greet": { "type": "line", "speaker": "npc", "text": "a", "next": "bye" },
                    "bye": { "type": "end", "actions": { "type": "storybound:kubejs", "id": "mypack:burn" } } } }
                """);
        StoryEdits.addQuestStart(dialogue, QUEST);
        JsonObject nodes = dialogue.getAsJsonObject("nodes");
        assertEquals(2, nodes.size());
        assertEquals(2, nodes.getAsJsonObject("bye").getAsJsonArray("actions").size(), "the single action is kept as the first");
    }

    @Test
    void newDialogueNodesAreCompleteEnoughToLoad() {
        JsonObject dialogue = new JsonObject();
        String condition = DialogueGraph.createNode(dialogue, DIALOGUE, "condition", null, "line", "option");
        String action = DialogueGraph.createNode(dialogue, DIALOGUE, "action", null, "line", "option");
        String line = DialogueGraph.createNode(dialogue, DIALOGUE, "line", "elder", "Hello", "option");
        assertEquals(condition, DialogueGraph.start(dialogue), "the first node is the start");
        JsonObject nodes = dialogue.getAsJsonObject("nodes");
        assertTrue(nodes.getAsJsonObject(condition).has("conditions"), "a condition needs conditions");
        assertTrue(nodes.getAsJsonObject(action).has("actions"), "an action needs actions");
        assertEquals("elder", nodes.getAsJsonObject(line).get("speaker").getAsString());
        assertEquals("storybound.dialogue.elder.node.line_1.text", nodes.getAsJsonObject(line).get("text").getAsString());
        assertFalse(nodes.getAsJsonObject(line).has("options"), "lines get no options");
        assertFalse(nodes.getAsJsonObject(line).has("x"), "positions are not part of the dialogue");
    }

    /**
     * A jump's two fields go together: "dialogue" is which dialogue, "node" where in it. A jump to another dialogue's
     * node draws no arrow and walks nowhere here; within this dialogue it is an arrow; an arrow drawn from a jump to
     * another dialogue makes it a jump within this one.
     */
    @Test
    void aJumpToAnotherDialoguesNodeIsNoArrowHere() {
        JsonObject dialogue = new JsonObject();
        String greet = DialogueGraph.createNode(dialogue, DIALOGUE, "line", null, "Hello", "");
        String jump = DialogueGraph.createNode(dialogue, DIALOGUE, "jump", null, "", "");
        JsonObject node = DialogueGraph.nodes(dialogue).getAsJsonObject(jump);
        node.addProperty("dialogue", "storybound:elder");
        node.addProperty("node", greet);
        assertTrue(DialogueGraph.edges(dialogue, "").stream().noneMatch(edge -> edge.from().equals(jump)), "to the elder's node of that name: no arrow here");
        List<String> targets = new ArrayList<>();
        DialogueGraph.targets(node, targets::add);
        assertEquals(List.of(), targets, "nothing of this dialogue is reached through it");

        node.remove("dialogue");
        assertEquals(List.of(greet), DialogueGraph.edges(dialogue, "").stream().filter(edge -> edge.from().equals(jump)).map(DialogueGraph.Edge::to).toList(),
                "within this dialogue: the arrow");

        node.addProperty("dialogue", "storybound:elder");
        DialogueGraph.connect(dialogue, DIALOGUE, jump, greet, "");
        assertFalse(node.has("dialogue"), "an arrow drawn to a node here makes it a jump within this dialogue");
        assertEquals(greet, node.get("node").getAsString());
    }

    @Test
    void connectingFillsAFreeOptionThenAddsOne() {
        JsonObject dialogue = new JsonObject();
        String choice = DialogueGraph.createNode(dialogue, DIALOGUE, "choice", null, "line", "Option 1");
        String a = DialogueGraph.createNode(dialogue, DIALOGUE, "line", null, "A", "");
        String b = DialogueGraph.createNode(dialogue, DIALOGUE, "line", null, "B", "");
        DialogueGraph.connect(dialogue, DIALOGUE, choice, a, "Option 2");
        DialogueGraph.connect(dialogue, DIALOGUE, choice, b, "Option 2");
        JsonArray options = DialogueGraph.nodes(dialogue).getAsJsonObject(choice).getAsJsonArray("options");
        assertEquals(2, options.size());
        assertEquals(List.of(a, b), options.asList().stream().map(o -> o.getAsJsonObject().get("next").getAsString()).toList());
        assertEquals(List.of(a, b), DialogueGraph.edges(dialogue, "").stream().filter(e -> e.from().equals(choice)).map(DialogueGraph.Edge::to).toList());

        DialogueGraph.deleteNode(dialogue, choice);
        assertEquals(a, DialogueGraph.start(dialogue), "the next node becomes the start");
        assertEquals(b, DialogueGraph.cycleTarget(dialogue, a));
        assertEquals(DialogueGraph.END, DialogueGraph.cycleTarget(dialogue, b));
        assertEquals(a, DialogueGraph.cycleTarget(dialogue, DialogueGraph.EXIT));
    }

    @Test
    void autoLayoutPutsEachStepInTheNextColumn() {
        JsonObject dialogue = json("""
                { "start": "a", "nodes": {
                    "a": { "type": "choice", "options": [ { "text": "x", "next": "b" }, { "text": "y", "next": "c" } ] },
                    "b": { "type": "line", "speaker": "npc", "text": "b" },
                    "c": { "type": "line", "speaker": "npc", "text": "c" },
                    "lonely": { "type": "end" } } }
                """);
        Map<String, int[]> positions = DialogueGraph.autoLayout(dialogue);
        assertEquals(DialogueGraph.MARGIN, positions.get("a")[0]);
        assertEquals(positions.get("b")[0], positions.get("c")[0], "both answers in the second column");
        assertNotEquals(positions.get("b")[1], positions.get("c")[1], "one under the other");
        assertEquals(DialogueGraph.MARGIN, positions.get("lonely")[0], "an unreachable node gets a column from the left");
    }

    @Test
    void sharedKeysAreSplit() {
        JsonObject dialogue = json("""
                { "nodes": {
                    "a": { "type": "line", "speaker": "npc", "text": "same.key" },
                    "b": { "type": "line", "speaker": "npc", "text": "same.key" } } }
                """);
        DialogueGraph.sanitizeKeys(DIALOGUE, dialogue);
        Set<String> keys = DialogueGraph.nodes(dialogue).entrySet().stream()
                .map(entry -> entry.getValue().getAsJsonObject().get("text").getAsString()).collect(Collectors.toSet());
        assertEquals(2, keys.size(), "every line has its own key");
    }

    @Test
    void contractTemplateMakesTheNoticeAndItsQuest() {
        List<NodeTemplates.Created> created = NodeTemplates.create(NodeTemplates.Template.CONTRACT, 3,
                new NodeTemplates.Place(null, "minecraft:overworld"), (key, args) -> key);
        assertEquals(2, created.size());
        NodeTemplates.Created quest = created.get(0);
        NodeTemplates.Created notice = created.get(1);
        assertEquals(ClientDevStore.TYPE_QUEST, quest.key().type());
        assertEquals(quest.key().id().toString(), notice.json().getAsJsonObject("contract").get("quest").getAsString());
        assertTrue(notice.text().isPresent());
        assertEquals("storybound.document.contract_note_3.title", notice.json().get("title").getAsString());
    }

    @Test
    void newNodesAskTheirOneQuestionInsteadOfAStandIn() {
        NodeTemplates.Place nowhere = new NodeTemplates.Place(null, "minecraft:overworld");
        JsonObject npc = NodeTemplates.create(NodeTemplates.Template.NPC, 1, nowhere, (key, args) -> key).get(0).json();
        JsonObject boss = NodeTemplates.create(NodeTemplates.Template.BOSS, 1, nowhere, (key, args) -> key).get(0).json();
        assertTrue(!npc.getAsJsonObject("entity").has("type") && !boss.has("entity"), "no villager or wolf to forget: who it is is asked");
        assertEquals("{\"tag\":\"npc_1\"}", npc.get("entity").toString(), "an NPC's tag is its name (November 6, 2026)");
        assertEquals(NodeTemplates.Ask.ENTITY, NodeTemplates.ask(NodeTemplates.Template.NPC));
        assertEquals(NodeTemplates.Ask.ENTITY, NodeTemplates.ask(NodeTemplates.Template.BOSS));

        NodeTemplates.Created codex = NodeTemplates.create(NodeTemplates.Template.CODEX, 2, nowhere, (key, args) -> key).get(0);
        assertEquals(ClientDevStore.TYPE_CODEX, codex.key().type());
        JsonObject section = codex.json().getAsJsonArray("sections").get(0).getAsJsonObject();
        assertEquals("base", section.get("id").getAsString());
        assertEquals("[\"manual\"]", section.getAsJsonObject("unlock").get("on").toString(), "opens by an action until a creature or place is picked");
        assertEquals(NodeTemplates.Ask.NONE, NodeTemplates.ask(NodeTemplates.Template.CODEX), "a Codex entry can be a creature, a place, or lore");

        NodeTemplates.Created event = NodeTemplates.create(NodeTemplates.Template.EVENT, 2, nowhere, (key, args) -> key).get(0);
        assertEquals(ClientDevStore.TYPE_EVENT, event.key().type());
        assertTrue(!event.json().has("trigger") && event.json().getAsJsonArray("actions").isEmpty(), "its trigger is asked");
        assertEquals(NodeTemplates.Ask.TRIGGER, NodeTemplates.ask(NodeTemplates.Template.EVENT));
        assertEquals(NodeTemplates.Ask.NONE, NodeTemplates.ask(NodeTemplates.Template.QUEST_MAIN), "a quest's example texts stay");
    }
}
