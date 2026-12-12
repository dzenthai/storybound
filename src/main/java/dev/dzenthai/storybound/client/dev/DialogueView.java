package dev.dzenthai.storybound.client.dev;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import dev.dzenthai.storybound.client.dev.DevModeScreen.MenuItem;
import dev.dzenthai.storybound.client.dev.DialogueGraph.Edge;
import dev.dzenthai.storybound.core.story.StoryRenames;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * One dialogue's graph: its nodes as cards, its branches as arrows, the node list on the left and the selected
 * node's inspector on the right. Where the cards sit is kept in the dialogue's layout
 * ({@code config/storybound/dialogue_layouts/}), which the game never reads.
 */
final class DialogueView extends GraphView {
    /**
     * A node's box: two cells by two, its shape in the middle, as on the story canvas (that day first cards of 6 cells
     * by 2, before 144 by 46). The line or what the node does is written under the shape.
     */
    static final int NODE_W = 2 * DevUi.GRID;
    static final int NODE_H = 2 * DevUi.GRID;
    /** How wide the words under a node are at most. */
    private static final int TITLE_W = 5 * DevUi.GRID - 4;

    private record Card(String id, String type, String title, String badge, int color, StoryView.Look look, ItemStack item, int x, int y,
                        boolean start, boolean missingTranslation) {
        int cx() {
            return x + NODE_W / 2;
        }

        int cy() {
            return y + NODE_H / 2;
        }

        boolean holds(double worldX, double worldY) {
            return NodeShapes.contains(look.shape(), look.radius(), worldX - cx() - 0.5, worldY - cy() - 0.5);
        }

        int rightX() {
            return cx() + look.radius() + 1;
        }

        boolean onPort(double worldX, double worldY) {
            return Math.abs(worldX - (rightX() - 0.5)) <= 5 && Math.abs(worldY - (cy() + 0.5)) <= 5;
        }

        /** The point {@code gap} pixels out of its edge towards {@code x, y}. */
        double[] towards(double x, double y, double gap) {
            double dx = x - cx() - 0.5;
            double dy = y - cy() - 0.5;
            double length = Math.max(1e-6, Math.hypot(dx, dy));
            double reach = look.radius() + gap;
            return new double[]{cx() + 0.5 + dx / length * reach, cy() + 0.5 + dy / length * reach};
        }
    }

    /**
     * A dialogue node's shape: a line a circle, a choice and a condition a diamond (they branch), the rest (an action,
     * a random pick, a jump, a call, the end, Start) a square; in it, its kind's item.
     */
    private static StoryView.Look look(String type, boolean player) {
        return switch (type) {
            case "choice", "condition" -> new StoryView.Look(NodeShapes.Shape.DIAMOND, 15);
            case "action", "random", "jump", "call", "scene", "end", "start" -> new StoryView.Look(NodeShapes.Shape.SQUARE, 11);
            default -> new StoryView.Look(NodeShapes.Shape.CIRCLE, 13);
        };
    }

    /** " (dialogue screen)": how another dialogue shows; empty when it is not in the story. */
    private static String shownAs(String dialogue) {
        ResourceLocation id = ResourceLocation.tryParse(dialogue);
        if (id == null || ClientDevStore.getJson(ClientDevStore.TYPE_DIALOGUE, id) == null) {
            return "";
        }
        JsonObject other = ClientDevStore.parseObject(ClientDevStore.getJson(ClientDevStore.TYPE_DIALOGUE, id));
        String presentation = other.get("presentation") instanceof JsonPrimitive written ? written.getAsString() : "screen";
        return " (" + DevUi.str("value." + presentation) + ")";
    }

    /**
     * The card "Start": it cannot be deleted, and its one arrow leads to the dialogue's first node; dragged to another
     * node, it makes that one the first. Its place is kept in the layout under this key, which no node can have
     * ({@code @} is for targets).
     */
    static final String START = "@start";

    /** The name being typed for {@link #renameFor}, kept here so rebuilding the panel loses nothing. */
    private @Nullable String renameText;
    private @Nullable String renameFor;

    /** The dialogue and its layout as JSON, for undo and redo. */
    private record State(String dialogue, String layout) {}

    private @Nullable ResourceLocation id;
    private JsonObject json = new JsonObject();
    private final Map<String, int[]> positions = new LinkedHashMap<>();
    private final List<Card> cards = new ArrayList<>();
    private List<Edge> edges = List.of();
    private @Nullable String selected;
    private @Nullable String dragging;
    private double dragOffsetX;
    private double dragOffsetY;
    private @Nullable State dragBefore;
    private @Nullable String linkingFrom;
    private boolean dirty;
    /** The dialogue as last loaded or saved: what undo goes back to after edits in the form. */
    private @Nullable State saved;
    private @Nullable DevModeScreen screen;
    /** The node (and its type) the form shows; another one starts the form from its first page. */
    private @Nullable String formShown;
    private final FormView form = new FormView(new FormView.Host() {
        @Override
        public JsonObject root() {
            JsonObject node = selected != null ? DialogueGraph.node(json, selected) : null;
            return node != null ? node : new JsonObject();
        }

        @Override
        public @Nullable JsonObject dialogue() {
            return json;
        }

        @Override
        public void revealNode(String node) {
            if (screen != null) {
                DevModeScreen at = screen;
                saveEdits(at);
                selected = node;
                for (Card card : cards) {
                    if (card.id().equals(node)) {
                        centerOn(at, card.x() + NODE_W / 2.0, card.y() + NODE_H / 2.0);
                    }
                }
                at.rebuild();
            }
        }

        @Override
        public String textKey(String path, String field) {
            return id != null ? ClientDevStore.canonicalKey(ClientDevStore.TYPE_DIALOGUE, id, "node." + selected + "." + path + field)
                    : ClientDevStore.generateUniqueKey(field);
        }

        @Override
        public void edited() {
            dirty = true;
        }

        @Override
        public void changed() {
            if (screen != null) {
                formChanged(screen);
            }
        }

        /** Where a branch goes: this dialogue's nodes, {@code @end} and {@code @exit}; who speaks: the participants and the player. */
        @Override
        public List<String> choices(String field) {
            return switch (field) {
                case "next", "then", "else", "node" -> {
                    List<String> targets = new ArrayList<>(DialogueGraph.nodes(json).keySet());
                    targets.add(DialogueGraph.END);
                    targets.add(DialogueGraph.EXIT);
                    yield targets;
                }
                case "speaker", "to" -> {
                    List<String> speakers = new ArrayList<>(speakers());
                    speakers.add("player");
                    yield speakers;
                }
                default -> List.of();
            };
        }
    });
    private int menuWorldX;
    private int menuWorldY;

    boolean isOpen() {
        return id != null;
    }

    void open(ResourceLocation dialogue, DevModeScreen screen) {
        id = dialogue;
        dirty = false;
        formShown = null;
        panX = 40;
        panY = 40;
        setZoom(1.0f);
        reload();
        selected = DialogueGraph.start(json).isEmpty() ? null : DialogueGraph.start(json);
    }

    void close(DevModeScreen screen) {
        saveEdits(screen);
        id = null;
        selected = null;
        dragging = null;
        linkingFrom = null;
        dragBefore = null;
    }

    @Override
    Component backLabel() {
        return DevUi.text("back.story");
    }

    @Override
    void back(DevModeScreen screen) {
        screen.closeDialogue();
    }

    @Override
    Component title() {
        return Component.literal("💬 " + (id != null ? id.getPath() : ""));
    }

    @Override
    int untranslated() {
        return (int) cards.stream().filter(Card::missingTranslation).count();
    }

    @Override
    boolean showsIssues() {
        return false;
    }

    @Override
    boolean inspectorVisible(DevModeScreen screen) {
        return selected != null && !screen.inspectorCollapsed();
    }

    /** The open dialogue got a new id: it stays open under it. */
    void renamed(ResourceLocation from, ResourceLocation to) {
        if (from.equals(id)) {
            id = to;
        }
    }

    /** Re-reads the dialogue and its layout; a dialogue deleted meanwhile closes the graph. */
    @Override
    void reload() {
        if (id == null) {
            return;
        }
        String raw = ClientDevStore.getJson(ClientDevStore.TYPE_DIALOGUE, id);
        if (raw == null) {
            id = null;
            selected = null;
            return;
        }
        if (!dirty) {
            json = ClientDevStore.parseObject(raw);
        }
        positions.clear();
        JsonObject layout = ClientDevStore.parseObject(ClientDevStore.getJson(ClientDevStore.TYPE_DIALOGUE_LAYOUT, id));
        if (layout.has("nodes") && layout.get("nodes").isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry : layout.getAsJsonObject("nodes").entrySet()) {
                if (entry.getValue().isJsonObject()) {
                    JsonObject pos = entry.getValue().getAsJsonObject();
                    positions.put(entry.getKey(), new int[]{pos.has("x") ? pos.get("x").getAsInt() : 0, pos.has("y") ? pos.get("y").getAsInt() : 0});
                }
            }
        }
        if (selected != null && DialogueGraph.node(json, selected) == null) {
            selected = null;
        }
        rebuildCards();
        if (!dirty) {
            saved = state();
        }
    }

    /** Cards for every node; nodes without a place get the automatic layout's. */
    private void rebuildCards() {
        cards.clear();
        if (id == null) {
            return;
        }
        DialogueGraph.sanitizeKeys(id, json);
        JsonObject nodes = DialogueGraph.nodes(json);
        if (!positions.keySet().containsAll(nodes.keySet())) {
            Map<String, int[]> auto = DialogueGraph.autoLayout(json);
            auto.forEach(positions::putIfAbsent);
        }
        String start = DialogueGraph.start(json);
        for (Map.Entry<String, JsonElement> entry : nodes.entrySet()) {
            if (entry.getValue().isJsonObject()) {
                int[] pos = positions.get(entry.getKey());
                cards.add(card(entry.getKey(), entry.getValue().getAsJsonObject(), entry.getKey().equals(start), pos[0], pos[1]));
            }
        }
        // Left of the first node until it is moved.
        int[] first = positions.get(start);
        int[] at = positions.computeIfAbsent(START, key -> first != null ? new int[]{first[0] - NODE_W - 2 * DevUi.GRID, first[1]}
                : new int[]{DialogueGraph.MARGIN, DialogueGraph.MARGIN});
        boolean known = nodes.has(start);
        cards.add(new Card(START, "start", known ? "→ " + start : DevUi.str("node.start_empty"), DevUi.str("node.start"), DevUi.ACCENT,
                look("start", false), new ItemStack(Items.LIME_BANNER), at[0], at[1], false, false));
        List<Edge> all = new ArrayList<>(DialogueGraph.edges(json, ClientDevStore.activeLanguage()));
        if (known) {
            all.add(new Edge(START, start, DialogueGraph.EdgeKind.NEXT, ""));
        }
        edges = all;
    }

    private static Card card(String id, JsonObject node, boolean start, int x, int y) {
        String language = ClientDevStore.activeLanguage();
        boolean translating = !language.equalsIgnoreCase(ClientDevStore.sourceLanguage());
        String type = DialogueGraph.type(node);
        return switch (type) {
            case "choice" -> {
                JsonArray options = DialogueGraph.options(node);
                String title = !options.isEmpty() && options.get(0).isJsonObject()
                        ? ClientDevStore.readStoryText(options.get(0).getAsJsonObject(), "text", "#1", language) : DevUi.str("node.no_options");
                boolean missing = false;
                for (JsonElement option : options) {
                    missing |= translating && option.isJsonObject() && untranslated(option.getAsJsonObject(), language);
                }
                yield new Card(id, type, title, DevUi.str("node.choice", options.size()), 0xFFE1B34D, look("choice", false), new ItemStack(Items.WRITABLE_BOOK), x, y, start, missing);
            }
            case "condition" -> new Card(id, type, "→ " + (node.has("then") ? node.get("then").getAsString() : DialogueGraph.END),
                    DevUi.str("node.condition"), 0xFF8E64AE, look("condition", false), new ItemStack(Items.COMPARATOR), x, y, start, false);
            case "action" -> new Card(id, type, "→ " + DialogueGraph.next(node), DevUi.str("node.action"), 0xFFD9785A, look("action", false), new ItemStack(Items.REDSTONE), x, y, start, false);
            case "random" -> new Card(id, type, chances(node), DevUi.str("node.random"), 0xFFBE96D0, look("random", false), new ItemStack(Items.DISPENSER), x, y, start, false);
            // To another dialogue: "→ elder · greet (dialogue screen)", its node and how it shows, as the conversation
            // takes that dialogue's presentation; within this one, the node (its arrow shows it).
            case "jump" -> new Card(id, type, DialogueGraph.jumpsElsewhere(node)
                    ? "→ " + node.get("dialogue").getAsString() + (node.has("node") ? " · " + node.get("node").getAsString() : "") + shownAs(node.get("dialogue").getAsString())
                    : node.has("node") ? node.get("node").getAsString() : DialogueGraph.END,
                    DevUi.str("node.jump"), 0xFF92AACC, look("jump", false), new ItemStack(Items.ENDER_PEARL), x, y, start, false);
            case "call" -> new Card(id, type, node.has("dialogue") ? "⤷ " + node.get("dialogue").getAsString() + shownAs(node.get("dialogue").getAsString()) : "?",
                    DevUi.str("node.call"), 0xFF6480AE, look("call", false), new ItemStack(Items.BELL), x, y, start, false);
            case "scene" -> new Card(id, type, node.has("scene") ? "🎬 " + node.get("scene").getAsString() : "?",
                    DevUi.str("node.scene"), 0xFF6FA8B8, look("scene", false), new ItemStack(Items.SPYGLASS), x, y, start, false);
            case "end" -> new Card(id, type, DialogueGraph.END, DevUi.str("node.end"), 0xFFB33A2F, look("end", false), new ItemStack(Items.BARRIER), x, y, start, false);
            default -> {
                String speaker = node.has("speaker") && node.get("speaker").isJsonPrimitive() ? node.get("speaker").getAsString() : "";
                boolean player = "player".equalsIgnoreCase(speaker);
                String to = node.has("to") && node.get("to").isJsonPrimitive() ? node.get("to").getAsString() : "";
                String text = ClientDevStore.readStoryText(node, "text", "", language);
                String badge;
                if (player) {
                    badge = to.isBlank() ? DevUi.str("node.player_line") : DevUi.str("node.player_line") + " → " + to;
                } else if (speaker.isBlank() || speaker.equals("npc")) {
                    badge = to.isBlank() ? DevUi.str("node.npc_line") : DevUi.str("node.npc_line") + " → " + to;
                } else {
                    badge = to.isBlank() ? speaker : speaker + " → " + to;
                }
                yield new Card(id, type, text.isBlank() ? DevUi.str("node.empty_line") : text, badge,
                        player ? 0xFF92AACC : 0xFF708B34, look("line", player), new ItemStack(player ? Items.PLAYER_HEAD : Items.FEATHER), x, y, start,
                        translating && untranslated(node, language));
            }
        };
    }

    /** A random node's branches with their chances: "67% few_hands · 33% cat". */
    private static String chances(JsonObject node) {
        JsonArray options = DialogueGraph.options(node);
        int total = 0;
        for (JsonElement option : options) {
            total += weight(option);
        }
        List<String> parts = new ArrayList<>();
        for (JsonElement option : options) {
            String next = option instanceof JsonObject branch && branch.get("next") instanceof com.google.gson.JsonPrimitive target ? target.getAsString() : DialogueGraph.END;
            parts.add(Math.round(100.0 * weight(option) / Math.max(1, total)) + "% " + next);
        }
        return parts.isEmpty() ? DevUi.str("node.branches") : String.join(" · ", parts);
    }

    private static int weight(JsonElement option) {
        return option instanceof JsonObject branch && branch.get("weight") instanceof com.google.gson.JsonPrimitive weight && weight.isNumber() ? Math.max(1, weight.getAsInt()) : 1;
    }

    private static boolean untranslated(JsonObject owner, String language) {
        String key = ClientDevStore.getKey(owner, "text");
        return key != null && !ClientDevStore.hasTranslation(key, language);
    }

    /** The participants who can speak besides the player; a dialogue without them has the bound {@code npc}. */
    private List<String> speakers() {
        List<String> speakers = new ArrayList<>();
        if (json.has("participants") && json.get("participants").isJsonObject()) {
            speakers.addAll(json.getAsJsonObject("participants").keySet());
        }
        if (speakers.isEmpty()) {
            speakers.add("npc");
        }
        return speakers;
    }

    // --- saving and history

    private State state() {
        return new State(DevUi.GSON.toJson(json), DevUi.GSON.toJson(layoutJson()));
    }

    private JsonObject layoutJson() {
        JsonObject nodes = new JsonObject();
        List<String> placed = new ArrayList<>(DialogueGraph.nodes(json).keySet());
        placed.add(START);
        for (String node : placed) {
            int[] pos = positions.get(node);
            if (pos != null) {
                JsonObject at = new JsonObject();
                at.addProperty("x", pos[0]);
                at.addProperty("y", pos[1]);
                nodes.add(node, at);
            }
        }
        JsonObject layout = new JsonObject();
        layout.add("nodes", nodes);
        return layout;
    }

    @Override
    void saveEdits(DevModeScreen screen) {
        if (dirty) {
            saveDialogue();
        }
    }

    private boolean saveDialogue() {
        if (id == null) {
            return false;
        }
        Optional<String> problem = DevChecks.problem(ClientDevStore.TYPE_DIALOGUE, json);
        if (problem.isPresent()) {
            dirty = true;
            ClientDevStore.putDraft(ClientDevStore.TYPE_DIALOGUE, id, DevUi.GSON.toJson(json));
            if (screen != null) {
                screen.status(DevUi.text("status.incomplete", DevChecks.shorten(problem.get())), DevUi.WARN);
            }
            return false;
        }
        dirty = false;
        String raw = DevUi.GSON.toJson(json);
        ClientDevStore.dropDraft(ClientDevStore.TYPE_DIALOGUE, id);
        ClientDevStore.putLocal(ClientDevStore.TYPE_DIALOGUE, id, raw);
        DevRequests.save(ClientDevStore.TYPE_DIALOGUE, id, raw, Optional.empty());
        saved = state();
        return true;
    }

    private void saveLayout() {
        if (id == null) {
            return;
        }
        String raw = DevUi.GSON.toJson(layoutJson());
        ClientDevStore.putLocal(ClientDevStore.TYPE_DIALOGUE_LAYOUT, id, raw);
        DevRequests.restore(ClientDevStore.TYPE_DIALOGUE_LAYOUT, id, raw, Optional.empty());
    }

    /** Runs an edit of the dialogue as one undoable step and saves the dialogue and its layout. */
    private void edit(DevModeScreen screen, String label, Runnable change) {
        if (id == null) {
            return;
        }
        State before = saved != null ? saved : state();
        change.run();
        rebuildCards();
        boolean valid = saveDialogue();
        saveLayout();
        if (valid) {
            remember(screen, label, before, state());
        }
    }

    private void remember(DevModeScreen screen, String label, State before, State after) {
        ResourceLocation dialogue = id;
        if (dialogue == null) {
            return;
        }
        screen.remember(label, () -> restore(dialogue, before), () -> restore(dialogue, after));
    }

    private void restore(ResourceLocation dialogue, State state) {
        ClientDevStore.dropDraft(ClientDevStore.TYPE_DIALOGUE, dialogue);
        ClientDevStore.putLocal(ClientDevStore.TYPE_DIALOGUE, dialogue, state.dialogue());
        ClientDevStore.putLocal(ClientDevStore.TYPE_DIALOGUE_LAYOUT, dialogue, state.layout());
        DevRequests.restore(ClientDevStore.TYPE_DIALOGUE, dialogue, state.dialogue(), Optional.empty());
        DevRequests.restore(ClientDevStore.TYPE_DIALOGUE_LAYOUT, dialogue, state.layout(), Optional.empty());
        if (dialogue.equals(id)) {
            dirty = false;
        }
    }

    // --- node edits

    private void createNode(DevModeScreen screen, String type, @Nullable String speaker, int pickedX, int pickedY, @Nullable String linkFrom) {
        int x = DevUi.snap(pickedX);
        int y = DevUi.snap(pickedY);
        if (id == null) {
            return;
        }
        ResourceLocation dialogue = id;
        String[] created = new String[1];
        edit(screen, DevUi.str(linkFrom != null ? "history.dialogue_create_linked" : "history.dialogue_create", DevUi.str("node." + type)), () -> {
            created[0] = DialogueGraph.createNode(json, dialogue, type, speaker, DevUi.str("template.new_line"), DevUi.str("template.option", 1));
            positions.put(created[0], new int[]{x, y});
            if (linkFrom != null) {
                int option = DialogueGraph.optionCount(DialogueGraph.node(json, linkFrom)) + 1;
                DialogueGraph.connect(json, dialogue, linkFrom, created[0], DevUi.str("template.option", option));
            }
        });
        selected = created[0];
        screen.showInspector();
        screen.rebuild();
        screen.status(DevUi.text("status.created", created[0]), DevUi.OK);
    }

    private void createLinked(DevModeScreen screen, String from, String type, @Nullable String speaker) {
        int[] pos = positions.getOrDefault(from, new int[]{DialogueGraph.MARGIN, DialogueGraph.MARGIN});
        createNode(screen, type, speaker, pos[0] + DialogueGraph.LAYER_GAP, pos[1], from);
    }

    private void connect(DevModeScreen screen, String from, String to) {
        if (id == null) {
            return;
        }
        ResourceLocation dialogue = id;
        int optionNumber = DialogueGraph.optionCount(DialogueGraph.node(json, from)) + 1;
        edit(screen, DevUi.str("history.dialogue_link", from, to),
                () -> DialogueGraph.connect(json, dialogue, from, to, DevUi.str("template.option", optionNumber)));
        screen.rebuild();
        screen.status(DevUi.text("status.linked", from, to), DevUi.LINK);
    }

    private void deleteNode(DevModeScreen screen, String node) {
        edit(screen, DevUi.str("history.dialogue_delete", node), () -> {
            DialogueGraph.deleteNode(json, node);
            positions.remove(node);
        });
        if (node.equals(selected)) {
            selected = null;
        }
        screen.rebuild();
        screen.status(DevUi.text("status.node_deleted", node), DevUi.BAD);
    }

    private void setStart(DevModeScreen screen, String node) {
        edit(screen, DevUi.str("history.dialogue_start"), () -> json.addProperty("start", node));
        screen.rebuild();
        screen.status(DevUi.text("status.dialogue_start", node), DevUi.LINK);
    }

    // --- widgets

    /** The test of this dialogue, in the top bar between the language and the settings. */
    @Override
    List<DevModeScreen.TopButton> topRight(DevModeScreen screen) {
        if (id == null) {
            return List.of();
        }
        ResourceLocation dialogue = id;
        return List.of(new DevModeScreen.TopButton(Component.literal("▶ ").append(DevUi.text("dialogue.test")), DevUi.text("dialogue.test"),
                () -> screen.playtest("dialogue_start", dialogue)));
    }

    @Override
    void addWidgets(DevModeScreen screen) {
        this.screen = screen;
        if (id == null) {
            return;
        }
        int w = DevUi.LEFT_PANEL_W - 12;
        String npc = speakers().get(0);
        screen.add(Button.builder(DevUi.text("dialogue.add_npc_line"), b -> createNode(screen, "line", npc, 60, 60, null))
                .bounds(6, screen.height - 90, w, 18).build());
        screen.add(Button.builder(DevUi.text("dialogue.add_player_line"), b -> createNode(screen, "line", "player", 60, 60, null))
                .bounds(6, screen.height - 68, w, 18).build());
        screen.add(Button.builder(DevUi.text("dialogue.add_choice"), b -> createNode(screen, "choice", null, 60, 60, null))
                .bounds(6, screen.height - 46, w, 18).build());
        screen.add(Button.builder(DevUi.text("dialogue.add_end"), b -> createNode(screen, "end", null, 60, 60, null))
                .bounds(6, screen.height - 24, w, 18).build());
        if (inspectorVisible(screen)) {
            addInspector(screen);
        }
    }

    private void addInspector(DevModeScreen screen) {
        String nodeId = selected;
        JsonObject node = nodeId != null ? DialogueGraph.node(json, nodeId) : null;
        if (nodeId == null || node == null) {
            return;
        }
        int x = screen.width - DevUi.RIGHT_PANEL_W + 8;
        int w = DevUi.RIGHT_PANEL_W - 16;
        nameRow(screen, nodeId, x, DevUi.TOP_BAR_H + 16, w);
        int y = DevUi.TOP_BAR_H + 46;
        String formFor = nodeId + "/" + DialogueGraph.type(node);
        if (!formFor.equals(formShown)) {
            formShown = formFor;
            Schemas.Node schema = Schemas.definition("dialogue.schema.json", "node");
            form.reset(schema != null ? Schemas.typed(schema, DialogueGraph.type(node)) : null, nodeId, Set.of("type"));
        }
        form.addWidgets(screen, x, y, w, screen.height - 34);
        // At the bottom as on the story's inspector (its words were sent only on leaving it): saving it now, and
        // deleting it (Delete and its menu still do).
        screen.add(Button.builder(Component.literal("💾 ").append(DevUi.text("inspector.save")), b -> saveNode(screen, nodeId))
                .bounds(x, screen.height - 26, w - 54, 20).build());
        screen.add(Button.builder(Component.literal("🗑"), b -> deleteNode(screen, nodeId))
                .tooltip(Tooltip.create(DevUi.text("inspector.delete"))).bounds(x + w - 50, screen.height - 26, 50, 20).build());
    }

    /** The inspector's Save: the dialogue as edited, sent now as one undoable step; unfinished, why it waits. */
    private void saveNode(DevModeScreen screen, String nodeId) {
        if (id == null) {
            return;
        }
        State before = saved != null ? saved : state();
        rebuildCards();
        saveDialogue();
        if (dirty) {
            // Not complete yet: saveDialogue said what is missing.
            return;
        }
        State after = state();
        if (!after.equals(before)) {
            remember(screen, DevUi.str("history.dialogue_edit", nodeId), before, after);
        }
        screen.status(DevUi.text("status.saved", nodeId), DevUi.OK);
        screen.rebuild();
    }

    /**
     * The node's name, as a node's on the story canvas: arrows, other dialogues and players' marks of its options
     * chosen once name it by it, so ✓ renames it with all of them.
     */
    private void nameRow(DevModeScreen screen, String nodeId, int x, int y, int w) {
        if (!nodeId.equals(renameFor)) {
            renameFor = nodeId;
            renameText = nodeId;
        }
        EditBox box = new EditBox(screen.font(), x, y + 1, w - 22, 14, DevUi.text("rename.label"));
        box.setMaxLength(64);
        box.setValue(renameText != null ? renameText : nodeId);
        Button apply = Button.builder(Component.literal("✓"), b -> {
            String to = renameText != null ? renameText.trim() : "";
            if (StoryRenames.nodeProblem(json, nodeId, to).isEmpty()) {
                renameNode(screen, nodeId, to);
            }
        }).tooltip(Tooltip.create(DevUi.text("rename.node_apply"))).bounds(x + w - 20, y, 20, 16).build();
        Runnable check = () -> {
            Optional<StoryRenames.Problem> problem = StoryRenames.nodeProblem(json, nodeId, renameText != null ? renameText : nodeId);
            box.setTextColor(problem.isEmpty() || problem.get() == StoryRenames.Problem.SAME ? DevUi.TEXT : DevUi.ERROR);
            apply.active = problem.isEmpty();
        };
        box.setResponder(text -> {
            renameText = text;
            check.run();
        });
        check.run();
        box.setTooltip(Tooltip.create(DevUi.text("rename.node_tooltip")));
        screen.add(box);
        screen.add(apply);
    }

    /** Saves unsaved edits first; a dialogue still being filled in is not renamed. One undoable step: undo renames back. */
    private void renameNode(DevModeScreen screen, String from, String to) {
        if (id == null) {
            return;
        }
        saveEdits(screen);
        if (dirty) {
            screen.status(DevUi.text("rename.incomplete"), DevUi.WARN);
            return;
        }
        ResourceLocation dialogue = id;
        requestNodeRename(screen, dialogue, from, to);
        screen.remember(DevUi.str("history.rename", from, to), () -> requestNodeRename(screen, dialogue, to, from), () -> requestNodeRename(screen, dialogue, from, to));
    }

    /**
     * Renames here at once, as the server will (the node, its place, the arrows, what names it elsewhere), so it stays
     * selected where it was; the server's snapshot follows, or puts the old name back if it refuses. Not saved from
     * here: the server renames the file it has.
     */
    private void requestNodeRename(DevModeScreen screen, ResourceLocation dialogue, String from, String to) {
        boolean open = dialogue.equals(id);
        JsonObject target = open ? json : ClientDevStore.parseObject(ClientDevStore.getJson(ClientDevStore.TYPE_DIALOGUE, dialogue));
        StoryRenames.renameNode(target, dialogue, from, to);
        ClientDevStore.putLocal(ClientDevStore.TYPE_DIALOGUE, dialogue, DevUi.GSON.toJson(target));
        JsonObject layout = ClientDevStore.parseObject(ClientDevStore.getJson(ClientDevStore.TYPE_DIALOGUE_LAYOUT, dialogue));
        if (StoryRenames.renameLayoutNode(layout, from, to)) {
            ClientDevStore.putLocal(ClientDevStore.TYPE_DIALOGUE_LAYOUT, dialogue, DevUi.GSON.toJson(layout));
        }
        ClientDevStore.all().forEach((type, definitions) -> {
            if (StoryRenames.REFERRING.contains(type)) {
                definitions.forEach((definition, raw) -> {
                    JsonObject other = ClientDevStore.parseObject(raw);
                    if (StoryRenames.rewriteNode(other, dialogue, from, to) > 0) {
                        ClientDevStore.putLocal(type, definition, DevUi.GSON.toJson(other));
                    }
                });
            }
        });
        if (open) {
            int[] place = positions.remove(from);
            if (place != null) {
                positions.put(to, place);
            }
            if (from.equals(selected)) {
                selected = to;
            }
            formShown = "";
            renameFor = null;
            dirty = false;
            saved = state();
            rebuildCards();
        }
        DevRequests.renameInDialogue(dialogue, from, to);
        screen.status(DevUi.text("rename.sent", from, to), DevUi.OK);
        screen.rebuild();
    }

    /** The selected node's form changed it: saved at once, as one undoable step. */
    private void formChanged(DevModeScreen screen) {
        State before = saved != null ? saved : state();
        rebuildCards();
        if (saveDialogue()) {
            remember(screen, DevUi.str("history.dialogue_edit", selected != null ? selected : ""), before, state());
        }
        screen.rebuild();
    }

    @Override
    void scrollInspector(double amount) {
        form.scroll(amount);
    }

    @Override
    boolean animateInspector() {
        return form.animateScroll();
    }

    // --- drawing

    @Override
    void render(DevModeScreen screen, GuiGraphics graphics, int mouseX, int mouseY) {
        Font font = screen.font();
        beginCanvas(screen, graphics, DevUi.GRID_LINE);
        Map<String, Card> byId = new HashMap<>();
        for (Card card : cards) {
            byId.put(card.id(), card);
        }
        double worldX = worldX(mouseX);
        double worldY = worldY(mouseY);
        boolean idle = onCanvas(screen, mouseX, mouseY) && dragging == null && linkingFrom == null && !screen.modalOpen();
        Card hovered = idle ? cardAt(worldX, worldY) : null;
        List<Runnable> words = new ArrayList<>();
        int index = 0;
        for (Edge edge : edges) {
            Card from = byId.get(edge.from());
            if (from == null) {
                continue;
            }
            Card to = byId.get(edge.to());
            boolean lit = edge.from().equals(selected) || edge.to().equals(selected)
                    || hovered != null && (edge.from().equals(hovered.id()) || edge.to().equals(hovered.id()));
            String label = edgeLabel(edge);
            if (to == null && label.isEmpty()) {
                label = edge.to();
            }
            double[] a;
            double[] b;
            if (to != null) {
                a = from.towards(to.cx() + 0.5, to.cy() + 0.5, 4);
                b = to.towards(from.cx() + 0.5, from.cy() + 0.5, 4);
            } else {
                // Nowhere on the canvas (the end, or a node not there): a short line out to the right.
                double y = from.cy() + 0.5 + ((index % 3) - 1) * 12;
                a = from.towards(from.cx() + 48, y, 4);
                b = new double[]{from.cx() + 48, y};
            }
            index++;
            NodeShapes.link(graphics, a[0], a[1], b[0], b[1], lit ? StoryView.GOLD_LIGHT : 0xA0B08031);
            // A dialogue's links say what they are (an answer, "else", "after a while"): their words always show.
            if (!label.isEmpty()) {
                String shown = font.plainSubstrByWidth(label, TITLE_W);
                int mx = (int) Math.round((a[0] + b[0]) / 2);
                int my = (int) Math.round((a[1] + b[1]) / 2) + 6;
                int color = lit ? StoryView.GOLD_LIGHT : DevUi.MUTED;
                words.add(() -> StoryView.backedText(graphics, font, shown, mx, my, color));
            }
        }
        Card source = linkingFrom != null ? byId.get(linkingFrom) : null;
        if (source != null) {
            double[] a = source.towards(worldX, worldY, 4);
            NodeShapes.link(graphics, a[0], a[1], worldX, worldY, StoryView.GOLD_LIGHT);
        }
        for (Card card : cards) {
            boolean isSelected = card.id().equals(selected);
            boolean isHovered = hovered != null && hovered.id().equals(card.id());
            StoryView.drawNode(graphics, font, card.look(), card.item(), card.cx(), card.cy(), card.title(), TITLE_W, isSelected, false,
                    isHovered, false, false, card.missingTranslation());
            if (isHovered || isSelected) {
                int px = card.rightX();
                graphics.fill(px - 3, card.cy() - 3, px + 4, card.cy() + 4, DevUi.DARK_TEXT);
                graphics.fill(px - 2, card.cy() - 2, px + 3, card.cy() + 3, StoryView.GOLD_LIGHT);
            }
        }
        words.forEach(Runnable::run);
        endCanvas(graphics);
        renderNodeList(screen, graphics, mouseX, mouseY);
        if (inspectorVisible(screen)) {
            renderInspector(screen, graphics);
        }
        if (hovered != null) {
            List<Component> lines = new ArrayList<>();
            lines.add(Component.literal(hovered.badge()).withStyle(style -> style.withColor(DevUi.LABEL)));
            for (FormattedCharSequence line : font.split(Component.literal(hovered.title()), 240)) {
                lines.add(Component.literal(toString(line)).withStyle(style -> style.withColor(DevUi.TEXT)));
            }
            if (!hovered.id().equals(START)) {
                lines.add(Component.literal(hovered.id()).withStyle(style -> style.withColor(DevUi.HINT)));
            }
            graphics.renderComponentTooltip(font, lines, mouseX, mouseY);
        }
    }

    private static String toString(FormattedCharSequence line) {
        StringBuilder out = new StringBuilder();
        line.accept((index, style, codePoint) -> {
            out.appendCodePoint(codePoint);
            return true;
        });
        return out.toString();
    }

    private static String edgeLabel(Edge edge) {
        return switch (edge.kind()) {
            case TIMEOUT -> DevUi.str("edge.timeout");
            case THEN -> DevUi.str("edge.then");
            case ELSE -> DevUi.str("edge.else");
            case RETURN -> DevUi.str("edge.return");
            case JUMP -> DevUi.str("edge.jump");
            default -> edge.label();
        };
    }

    private void renderNodeList(DevModeScreen screen, GuiGraphics graphics, int mouseX, int mouseY) {
        Font font = screen.font();
        DevUi.sidePanel(graphics, 0, DevUi.LEFT_PANEL_W, screen.height, true);
        List<Card> listed = nodeCards();
        graphics.drawString(font, DevUi.text("dialogue.nodes", listed.size()), 8, DevUi.TOP_BAR_H + 8, DevUi.ACCENT, false);
        int y = DevUi.TOP_BAR_H + 24;
        for (Card card : listed) {
            if (y > screen.height - 120) {
                break;
            }
            String label = (card.start() ? "★ " : "• ") + card.id() + (card.missingTranslation() ? " 🟡" : "");
            DevUi.listRow(graphics, font, label, y, card.id().equals(selected), DevUi.inside(mouseX, mouseY, 4, y, DevUi.LEFT_PANEL_W - 8, 18));
            y += 20;
        }
    }

    private void renderInspector(DevModeScreen screen, GuiGraphics graphics) {
        Font font = screen.font();
        int left = screen.width - DevUi.RIGHT_PANEL_W;
        DevUi.sidePanel(graphics, left, screen.width, screen.height, false);
        if (selected == null || screen.modalOpen()) {
            return;
        }
        graphics.drawString(font, DevUi.text("rename.label"), left + 8, DevUi.TOP_BAR_H + 6, DevUi.ACCENT, false);
        // Under the name: why the typed one cannot be.
        Optional<StoryRenames.Problem> problem = selected.equals(renameFor) && renameText != null ? StoryRenames.nodeProblem(json, selected, renameText) : Optional.empty();
        if (problem.isPresent() && problem.get() != StoryRenames.Problem.SAME) {
            String reason = DevUi.str("rename.problem." + problem.get().name().toLowerCase(java.util.Locale.ROOT), "");
            graphics.drawString(font, font.plainSubstrByWidth(reason, DevUi.RIGHT_PANEL_W - 16), left + 8, DevUi.TOP_BAR_H + 34, DevUi.BAD, false);
        }
        form.render(graphics, font);
    }

    /** The nodes' cards, without "Start". */
    private List<Card> nodeCards() {
        return cards.stream().filter(card -> !card.id().equals(START)).toList();
    }

    // --- input

    private @Nullable Card cardAt(double worldX, double worldY) {
        for (int i = cards.size() - 1; i >= 0; i--) {
            Card card = cards.get(i);
            if (card.holds(worldX, worldY)) {
                return card;
            }
        }
        return null;
    }

    private void select(DevModeScreen screen, @Nullable String node) {
        if (node == null ? selected != null : !node.equals(selected)) {
            saveEdits(screen);
        }
        selected = node;
        if (node != null) {
            screen.showInspector();
        }
    }

    @Override
    boolean mouseClicked(DevModeScreen screen, double mouseX, double mouseY, int button) {
        if (mouseX < DevUi.LEFT_PANEL_W && mouseY >= DevUi.TOP_BAR_H + 24 && mouseY < screen.height - 100) {
            int row = ((int) mouseY - (DevUi.TOP_BAR_H + 24)) / 20;
            List<Card> listed = nodeCards();
            if (row >= 0 && row < listed.size()) {
                Card card = listed.get(row);
                select(screen, card.id());
                centerOn(screen, card.x() + NODE_W / 2.0, card.y() + NODE_H / 2.0);
                screen.rebuild();
                return true;
            }
            return false;
        }
        if (!onCanvas(screen, mouseX, mouseY)) {
            return false;
        }
        double worldX = worldX(mouseX);
        double worldY = worldY(mouseY);
        if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            menuWorldX = (int) Math.round(worldX);
            menuWorldY = (int) Math.round(worldY);
            screen.openMenu((int) mouseX, (int) mouseY, menu(screen, cardAt(worldX, worldY)));
            return true;
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_MIDDLE) {
            startPan(mouseX, mouseY);
            return true;
        }
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            return false;
        }
        for (int i = cards.size() - 1; i >= 0; i--) {
            Card card = cards.get(i);
            if (card.onPort(worldX, worldY)) {
                linkingFrom = card.id();
                return true;
            }
            if (card.holds(worldX, worldY)) {
                // "Start" moves but has nothing to edit.
                select(screen, card.id().equals(START) ? null : card.id());
                dragging = card.id();
                dragBefore = state();
                dragOffsetX = worldX - card.x();
                dragOffsetY = worldY - card.y();
                screen.rebuild();
                return true;
            }
        }
        select(screen, null);
        startPan(mouseX, mouseY);
        screen.rebuild();
        return true;
    }

    private List<MenuItem> menu(DevModeScreen screen, @Nullable Card clicked) {
        String npc = speakers().get(0);
        List<MenuItem> items = new ArrayList<>();
        if (clicked != null && !clicked.id().equals(START)) {
            String node = clicked.id();
            select(screen, node);
            screen.rebuild();
            items.add(MenuItem.of(Component.literal("💬 ").append(DevUi.text("dialogue.link_npc_line")), () -> createLinked(screen, node, "line", npc)));
            items.add(MenuItem.of(Component.literal("🗣 ").append(DevUi.text("dialogue.link_player_line")), () -> createLinked(screen, node, "line", "player")));
            items.add(MenuItem.of(Component.literal("❓ ").append(DevUi.text("dialogue.link_choice")), () -> createLinked(screen, node, "choice", null)));
            items.add(MenuItem.of(Component.literal("⚖ ").append(DevUi.text("dialogue.link_condition")), () -> createLinked(screen, node, "condition", null)));
            items.add(MenuItem.of(Component.literal("⚡ ").append(DevUi.text("dialogue.link_action")), () -> createLinked(screen, node, "action", null)));
            items.add(MenuItem.of(Component.literal("🎲 ").append(DevUi.text("dialogue.link_random")), () -> createLinked(screen, node, "random", null)));
            items.add(MenuItem.of(Component.literal("✂ ").append(DevUi.text("dialogue.unlink")), () -> {
                edit(screen, DevUi.str("history.dialogue_unlink", node), () -> DialogueGraph.unlink(DialogueGraph.node(json, node)));
                screen.rebuild();
            }));
            items.add(MenuItem.danger(Component.literal("🗑 ").append(DevUi.text("dialogue.delete_named", node)), () -> deleteNode(screen, node)));
            return items;
        }
        int x = menuWorldX;
        int y = menuWorldY;
        items.add(MenuItem.of(Component.literal("💬 ").append(DevUi.text("dialogue.add_npc_line")), () -> createNode(screen, "line", npc, x, y, null)));
        items.add(MenuItem.of(Component.literal("🗣 ").append(DevUi.text("dialogue.add_player_line")), () -> createNode(screen, "line", "player", x, y, null)));
        items.add(MenuItem.of(Component.literal("❓ ").append(DevUi.text("dialogue.add_choice")), () -> createNode(screen, "choice", null, x, y, null)));
        items.add(MenuItem.of(Component.literal("⚖ ").append(DevUi.text("dialogue.add_condition")), () -> createNode(screen, "condition", null, x, y, null)));
        items.add(MenuItem.of(Component.literal("⚡ ").append(DevUi.text("dialogue.add_action")), () -> createNode(screen, "action", null, x, y, null)));
        items.add(MenuItem.of(Component.literal("🎲 ").append(DevUi.text("dialogue.add_random")), () -> createNode(screen, "random", null, x, y, null)));
        items.add(MenuItem.of(Component.literal("↪ ").append(DevUi.text("dialogue.add_jump")), () -> createNode(screen, "jump", null, x, y, null)));
        items.add(MenuItem.of(Component.literal("📞 ").append(DevUi.text("dialogue.add_call")), () -> createNode(screen, "call", null, x, y, null)));
        items.add(MenuItem.of(Component.literal("🎬 ").append(DevUi.text("dialogue.add_scene")), () -> createNode(screen, "scene", null, x, y, null)));
        items.add(MenuItem.of(Component.literal("🏁 ").append(DevUi.text("dialogue.add_end")), () -> createNode(screen, "end", null, x, y, null)));
        items.add(MenuItem.of(Component.literal("📐 ").append(DevUi.text("dialogue.auto_layout")), () -> {
            edit(screen, DevUi.str("history.dialogue_layout"), () -> {
                positions.clear();
                positions.putAll(DialogueGraph.autoLayout(json));
            });
            screen.rebuild();
        }));
        return items;
    }

    @Override
    boolean mouseDragged(DevModeScreen screen, double mouseX, double mouseY) {
        if (dragging != null) {
            positions.put(dragging, new int[]{
                    DevUi.snap(worldX(mouseX) - dragOffsetX), DevUi.snap(worldY(mouseY) - dragOffsetY)});
            rebuildCards();
            return true;
        }
        return pan(mouseX, mouseY);
    }

    @Override
    boolean mouseReleased(DevModeScreen screen, double mouseX, double mouseY) {
        stopPan();
        if (linkingFrom != null) {
            String from = linkingFrom;
            linkingFrom = null;
            Card target = cardAt(worldX(mouseX), worldY(mouseY));
            if (target != null && !target.id().equals(from) && !target.id().equals(START)) {
                if (from.equals(START)) {
                    setStart(screen, target.id());
                } else {
                    connect(screen, from, target.id());
                }
            }
            return true;
        }
        if (dragging != null) {
            dragging = null;
            State before = dragBefore;
            dragBefore = null;
            State after = state();
            if (before != null && !before.layout().equals(after.layout())) {
                saveLayout();
                remember(screen, DevUi.str("history.dialogue_move"), before, after);
            }
            return true;
        }
        return false;
    }

    /** Escape: the selected node (and its inspector) first, then back to the story. */
    @Override
    boolean escape(DevModeScreen screen) {
        if (selected != null) {
            saveEdits(screen);
            selected = null;
            screen.rebuild();
            return true;
        }
        screen.closeDialogue();
        return true;
    }

    @Override
    boolean keyPressed(DevModeScreen screen, int keyCode) {
        if ((keyCode == GLFW.GLFW_KEY_DELETE || keyCode == GLFW.GLFW_KEY_BACKSPACE) && selected != null) {
            deleteNode(screen, selected);
            return true;
        }
        return false;
    }
}
