package dev.dzenthai.storybound.client.dev;

import net.minecraft.core.registries.BuiltInRegistries;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import dev.dzenthai.storybound.client.document.DocumentTexts;
import dev.dzenthai.storybound.client.dev.NodeTemplates.Template;
import dev.dzenthai.storybound.core.data.VanillaScriptDefinition;
import dev.dzenthai.storybound.core.dev.DevScripts;
import dev.dzenthai.storybound.core.logic.VanillaScripts;
import dev.dzenthai.storybound.core.story.StoryLinks.NodeKey;
import dev.dzenthai.storybound.core.story.StoryLinks;
import dev.dzenthai.storybound.core.story.StoryRenames;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

/**
 * The story canvas's right panel: quick tests of the selected definition, its fields as a form built from its schema
 * ({@link FormView}), a document's text, and the node's links. Buttons save at once; text is saved on Enter, when
 * another card is selected or the screen closes.
 */
final class StoryInspector {
    /** Newlines of a document's text, shown in the one-line box as this sign and turned back on saving. */
    private static final int LINK_H = 12;
    private static final int MAX_LINKS = 4;

    /**
     * A link of the selected node to another, either way.
     *
     * @param missing   the other node does not exist (deleted, or a typo in hand-written JSON)
     * @param removable {@link StoryEdits#unlink} can take it out of the selected node's JSON
     */
    private record Link(NodeKey partner, boolean outgoing, String label, boolean missing, boolean removable) {}

    /** A row of the quest giver's block: its phase, where its label is drawn. */
    private record GiverRow(QuestGiver.Phase phase, int y) {}

    /** A line of text the panel draws where it was laid out. */
    private record Note(String text, int color, int y) {}

    /** A validator's problem of a script's line, as {@link VanillaScripts#problems} words it. */
    private static final Pattern SCRIPT_LINE = Pattern.compile("line (\\d+): (.*)", Pattern.DOTALL);
    /** A "+ Run it in…" choice making a new node, by its template. */
    private static final String NEW_CALLER = "@new:";

    private final StoryView view;
    private final FormView form;
    private @Nullable DevModeScreen screen;
    /** The node the form shows; another one starts the form from its first page. */
    private @Nullable NodeKey shown;
    /** The quest shown beside its page (see {@link QuestWindow}): only what its clicked line is. */
    private boolean pageMode;
    /** Whether the name row is shown now (not beside a quest's page, but on its "More settings"). */
    private boolean nameShown;
    /** A part of a node's form to open when it is next laid out (a quest's stage from its page), and that node. */
    private @Nullable NodeKey partFor;
    private List<Object> part = List.of();

    /** Opens the node's form on that part when it is next laid out (its first page for none). */
    void openPart(NodeKey key, List<Object> path) {
        partFor = key;
        part = List.copyOf(path);
    }
    /**
     * The document's text as edited in the text window, for {@link #pendingFor}; null while untouched, so a save never
     * rewrites a text it did not show. Kept here, not in a widget, so rebuilding the panel loses nothing.
     */
    private @Nullable String pendingText;
    private @Nullable NodeKey pendingFor;
    /** The label above the long texts' buttons and where it is drawn; null without long texts. */
    private @Nullable Component textLabel;
    private int textLabelY;
    private final List<Link> links = new ArrayList<>();
    private int linksTop;
    /** The script block's state line, drawn where its panel starts; null for other nodes. */
    private @Nullable ClientDevStore.ScriptState scriptState;
    private int scriptStateY;
    /** A new node's first question, asked when its form is first built. */
    private @Nullable NodeKey askFor;
    private NodeTemplates.Ask ask = NodeTemplates.Ask.NONE;
    /** Where the heading over the quick tests is drawn; -1 without them. */
    private int testsY = -1;
    /** The colour of {@link #textLabel}: a label over one text, a heading over a Codex entry's several. */
    private int textLabelColor = DevUi.LABEL;
    private final List<GiverRow> giverRows = new ArrayList<>();
    private @Nullable String giverTitle;
    /** The name being typed for {@link #renameFor}, kept here so rebuilding the panel loses nothing. */
    private @Nullable String renameText;
    private @Nullable NodeKey renameFor;
    private int giverY;
    private final List<Note> notes = new ArrayList<>();
    /** Edges already shown inline in the scene's Before / After sections, so the bottom Links list does not repeat them. */
    private final Set<String> flowShown = new HashSet<>();
    /** Where a script of commands' check is drawn (two rows); -1 for other nodes. */
    private int scriptCheckY = -1;

    StoryInspector(StoryView view) {
        this.view = view;
        this.form = new FormView(new FormView.Host() {
            @Override
            public JsonObject root() {
                return view.editing != null ? view.editing : new JsonObject();
            }

            @Override
            public String textKey(String path, String field) {
                NodeKey key = view.selected;
                return key != null ? ClientDevStore.canonicalKey(key.type(), key.id(), path + field) : ClientDevStore.generateUniqueKey(field);
            }

            @Override
            public void edited() {
                view.dirty = true;
            }

            @Override
            public void changed() {
                if (screen != null) {
                    view.changed(screen);
                }
            }

            @Override
            public @Nullable ResourceLocation quest() {
                NodeKey key = view.selected;
                return key != null && key.type().equals(ClientDevStore.TYPE_QUEST) ? key.id() : null;
            }

            @Override
            public void renameInQuest(String stage, String objective, String to) {
                NodeKey key = view.selected;
                if (screen != null && key != null) {
                    view.renameInQuest(screen, key, stage, objective, to);
                }
            }

            @Override
            public @Nullable NodeKey node() {
                return view.selected;
            }

            @Override
            public void renameCodexSection(String from, String to) {
                NodeKey key = view.selected;
                if (screen != null && key != null) {
                    view.renameCodexSection(screen, key, from, to);
                }
            }

            @Override
            public @Nullable ResourceLocation npcBinding() {
                NodeKey key = view.selected;
                return key != null && key.type().equals(ClientDevStore.TYPE_NPC) ? key.id() : null;
            }

            @Override
            public @Nullable ResourceLocation createPhrases() {
                return screen != null ? view.createPhrasesBeside(screen, view.selected) : null;
            }

            @Override
            public void openNode(NodeKey target) {
                if (screen != null && ClientDevStore.getJson(target.type(), target.id()) != null) {
                    view.select(screen, target);
                    screen.rebuild();
                }
            }
        });
    }

    /** The document's text as edited, or empty when it was not touched. */
    Optional<String> documentText() {
        return pendingText != null && pendingFor != null && pendingFor.equals(view.selected) ? Optional.of(pendingText) : Optional.empty();
    }

    /** The edited text went with the definition. */
    void textSaved() {
        pendingText = null;
    }

    void scroll(double amount) {
        form.scroll(amount);
    }

    boolean animateScroll() {
        return form.animateScroll();
    }

    void ask(NodeKey key, NodeTemplates.Ask question) {
        askFor = key;
        ask = question;
    }

    /** Fields edited elsewhere (the canvas, a dialogue's graph) or kept out of the form. */
    private static Set<String> hidden(ResourceLocation type) {
        // A node's icon is picked by the button left of its name, not in the form.
        if (type.equals(ClientDevStore.TYPE_DIALOGUE)) {
            return Set.of("nodes", "start", "icon");
        }
        // A chapter's icon too: its button is left of its title.
        return type.equals(ClientDevStore.TYPE_CHAPTER) ? Set.of("nodes", "icon") : Set.of("icon");
    }

    void addWidgets(DevModeScreen screen) {
        this.screen = screen;
        JsonObject json = view.editing;
        NodeKey key = view.selected;
        if (json == null || key == null) {
            return;
        }
        if (!key.equals(pendingFor)) {
            pendingFor = key;
            pendingText = null;
        }
        textLabel = null;
        if (!key.equals(shown)) {
            shown = key;
            // A quest's pages lead back to it by its title, as its page names it.
            form.reset(Schemas.definition(key.type()), key.type().equals(ClientDevStore.TYPE_QUEST) ? StoryCards.title(key) : key.id().getPath(),
                    hidden(key.type()));
        }
        if (key.equals(partFor)) {
            form.openPath(part);
            partFor = null;
        }
        // Beside the quest's page the form shows only what the line clicked there is: the quest itself (its tests, who
        // gives it, its first fields), or that part alone. Its name (id) is on "More settings"; its links are the page.
        pageMode = key.type().equals(ClientDevStore.TYPE_QUEST) && key.equals(view.questWindow.quest());
        boolean atRoot = form.frames.isEmpty();
        nameShown = renameable(key) && (!pageMode || form.onRestPage());
        boolean askTrigger = false;
        if (key.equals(askFor)) {
            // A boss is asked its creature at once, on that page; an NPC's form opens with "Who it is" itself.
            if (ask == NodeTemplates.Ask.ENTITY && key.type().equals(ClientDevStore.TYPE_BOSS)) {
                form.openRoot("entity", DevUi.str("template.ask_boss"));
            }
            askTrigger = ask == NodeTemplates.Ask.TRIGGER;
            askFor = null;
        }
        int x = screen.width - DevUi.RIGHT_PANEL_W + 8;
        int w = DevUi.RIGHT_PANEL_W - 16;
        int y = pageMode ? DevUi.TOP_BAR_H + 8 : DevUi.TOP_BAR_H + 30;
        if (nameShown) {
            nameRow(screen, key, x, DevUi.TOP_BAR_H + 16, w);
            y = DevUi.TOP_BAR_H + 46;
        } else if (key.type().equals(ClientDevStore.TYPE_CHAPTER)) {
            // A chapter: its title (written in the form below); a chapter has no icon, so it never looks like a quest.
            y = DevUi.TOP_BAR_H + 46;
        }
        testsY = -1;
        if (!pageMode || atRoot) {
            y = quickTests(screen, key, x, y, w);
        }
        giverRows.clear();
        giverTitle = null;
        if (key.type().equals(ClientDevStore.TYPE_QUEST) && (!pageMode || atRoot)) {
            y = giver(screen, key, x, y, w);
        }
        if (key.type().equals(ClientDevStore.TYPE_DOCUMENT)) {
            y = documentText(screen, key, json, x, y + 10, w);
        }
        if (key.type().equals(ClientDevStore.TYPE_CODEX)) {
            y = sectionTexts(screen, key, json, x, y + 6, w);
        }
        scriptState = null;
        notes.clear();
        flowShown.clear();
        scriptCheckY = -1;
        if (key.type().equals(ClientDevStore.TYPE_SCRIPT)) {
            y = script(screen, key, json, x, y, w);
        }
        if (key.type().equals(ClientDevStore.TYPE_VANILLA_SCRIPT)) {
            y = vanillaScript(screen, key, x, y, w);
        }
        if (key.type().equals(ClientDevStore.TYPE_SCENE)) {
            y = sceneFlow(screen, key, json, x, y, w);
        }
        if (key.type().equals(ClientDevStore.TYPE_PHRASES)) {
            y = phrasesUsage(screen, key, x, y, w);
        }
        if (pageMode) {
            links.clear();
        } else {
            addLinks(screen, key, json, x, w);
        }
        int formBottom = links.isEmpty() ? screen.height - 34 : linksTop - 16;
        form.addWidgets(screen, x, y, w, formBottom);
        if (askTrigger) {
            // The list of triggers opens over the screen once it is built.
            Minecraft.getInstance().tell(() -> form.askTrigger("trigger"));
        }
        screen.add(Button.builder(Component.literal("💾 ").append(DevUi.text("inspector.save")), b -> view.save(screen))
                .bounds(x, screen.height - 26, w - 54, 20).build());
        screen.add(Button.builder(Component.literal("🗑"), b -> view.deleteSelected(screen))
                .tooltip(Tooltip.create(DevUi.text("inspector.delete"))).bounds(x + w - 50, screen.height - 26, 50, 20).build());
    }

    private static boolean renameable(NodeKey key) {
        return StoryRenames.RENAMEABLE.contains(key.type());
    }

    /**
     * The node's name, at the very top: other nodes, texts and players' progress name it by it. Only the name: the
     * namespace is the story's, set in the top bar. A new name is checked as it is typed (one word, not taken by the
     * same kind), and ✓ renames the node with everything that names it.
     */
    private void nameRow(DevModeScreen screen, NodeKey key, int x, int y, int w) {
        if (!key.equals(renameFor)) {
            renameFor = key;
            renameText = key.id().getPath();
        }
        iconButton(screen, key, x, y);
        EditBox box = new EditBox(screen.font(), x + 20, y + 1, w - 42, 14, DevUi.text("rename.label"));
        box.setMaxLength(256);
        box.setValue(renameText != null ? renameText : key.id().getPath());
        Button apply = Button.builder(Component.literal("✓"), b -> {
            Optional<ResourceLocation> to = StoryRenames.parse(renameText != null ? renameText : "", key.id());
            if (to.isPresent() && renameProblem(key).isEmpty()) {
                view.rename(screen, key, to.get());
            }
        }).tooltip(Tooltip.create(DevUi.text("rename.apply"))).bounds(x + w - 20, y, 20, 16).build();
        box.setResponder(text -> {
            renameText = text;
            Optional<StoryRenames.Problem> problem = renameProblem(key);
            box.setTextColor(problem.isEmpty() || problem.get() == StoryRenames.Problem.SAME ? DevUi.TEXT : DevUi.ERROR);
            apply.active = problem.isEmpty();
        });
        box.setTooltip(Tooltip.create(DevUi.text("rename.tooltip", key.id().getNamespace())));
        Optional<StoryRenames.Problem> problem = renameProblem(key);
        box.setTextColor(problem.isEmpty() || problem.get() == StoryRenames.Problem.SAME ? DevUi.TEXT : DevUi.ERROR);
        apply.active = problem.isEmpty();
        screen.add(box);
        screen.add(apply);
    }

    /**
     * The node's icon, left of its name: the item its shape shows on the canvases. A click lists every item, its kind's
     * own first; the pick is the node's {@code icon}, which only the editor reads, saved at once.
     */
    private void iconButton(DevModeScreen screen, NodeKey key, int x, int y) {
        JsonObject json = view.editing;
        if (json == null) {
            return;
        }
        ItemStack shown = StoryView.icon(key, json);
        IconButton button = new IconButton(x, y, shown, "?", () -> pickIcon(screen, key));
        button.setTooltip(Tooltip.create(DevUi.text("node_icon.tooltip", shown.getHoverName().getString())));
        screen.add(button);
    }

    private void pickIcon(DevModeScreen screen, NodeKey key) {
        JsonObject json = view.editing;
        if (json == null) {
            return;
        }
        ItemStack own = StoryView.kindIcon(key, json);
        List<Catalog.Entry> entries = iconEntries(DevUi.str("node_icon.default", own.getHoverName().getString()), own);
        screen.catalog().openList(DevUi.text("node_icon.pick"), entries, (kind, entry) -> {
            if (!key.equals(view.selected) || view.editing == null) {
                return;
            }
            if (entry.id().isEmpty()) {
                view.editing.remove("icon");
            } else {
                view.editing.addProperty("icon", entry.id());
            }
            view.save(screen);
            screen.rebuild();
        });
    }

    /** Every item to pick an icon from, the default first ({@code id} empty: no icon of its own). */
    static List<Catalog.Entry> iconEntries(String defaultLabel, ItemStack defaultIcon) {
        List<Catalog.Entry> entries = new ArrayList<>();
        entries.add(new Catalog.Entry("", defaultLabel, defaultIcon));
        BuiltInRegistries.ITEM.entrySet().stream()
                .filter(entry -> entry.getValue() != Items.AIR)
                .sorted(java.util.Comparator.comparing(entry -> entry.getKey().location().toString()))
                .forEach(entry -> entries.add(new Catalog.Entry(entry.getKey().location().toString(),
                        entry.getValue().getDescription().getString(), new ItemStack(entry.getValue()))));
        return entries;
    }

    /** A square button showing an item (or, without one, a letter), in the editor's flat look. */
    private static final class IconButton extends net.minecraft.client.gui.components.AbstractButton {
        private final ItemStack item;
        private final String letter;
        private final Runnable action;

        IconButton(int x, int y, ItemStack item, String letter, Runnable action) {
            super(x, y, 18, 16, Component.empty());
            this.item = item;
            this.letter = letter;
            this.action = action;
        }

        @Override
        public void onPress() {
            action.run();
        }

        @Override
        protected void renderWidget(net.minecraft.client.gui.GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            boolean hover = isHoveredOrFocused();
            graphics.fill(getX(), getY(), getX() + width, getY() + height, hover ? DevUi.ROW_HOVER : DevUi.CARD);
            DevUi.frame(graphics, getX(), getY(), width, height, hover ? DevUi.ACCENT : DevUi.CARD_EDGE);
            if (item.isEmpty()) {
                var font = net.minecraft.client.Minecraft.getInstance().font;
                graphics.drawString(font, letter, getX() + (width - font.width(letter)) / 2 + 1, getY() + 4, hover ? DevUi.WARN : DevUi.LABEL, false);
            } else {
                graphics.renderItem(item, getX() + 1, getY());
            }
        }

        @Override
        protected void updateWidgetNarration(net.minecraft.client.gui.narration.NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }

    private Optional<StoryRenames.Problem> renameProblem(NodeKey key) {
        return StoryRenames.problem(key.type(), key.id(), renameText != null ? renameText : key.id().getPath(),
                (type, id) -> ClientDevStore.getJson(type, id) != null);
    }

    /** Buttons that try the definition in game at once (they save it first). */
    private int quickTests(DevModeScreen screen, NodeKey key, int x, int y, int w) {
        List<Button> buttons = new ArrayList<>();
        ResourceLocation type = key.type();
        if (type.equals(ClientDevStore.TYPE_QUEST)) {
            buttons.add(test(screen, "▶ ", "quest.start", "quest_start", key));
            buttons.add(test(screen, "✓ ", "quest.complete", "quest_complete", key));
            buttons.add(test(screen, "↺ ", "quest.reset", "quest_reset", key));
        } else if (type.equals(ClientDevStore.TYPE_DIALOGUE)) {
            buttons.add(test(screen, "▶ ", "dialogue.start_now", "dialogue_start", key));
            buttons.add(Button.builder(Component.literal("⤢ ").append(DevUi.text("dialogue.open_graph")), b -> screen.openDialogue(key.id())).build());
        } else if (type.equals(ClientDevStore.TYPE_DOCUMENT)) {
            buttons.add(test(screen, "🎒 ", "document.give", "document_give", key));
        } else if (type.equals(ClientDevStore.TYPE_WAYPOINT)) {
            buttons.add(test(screen, "⚡ ", "waypoint.teleport", "waypoint_tp", key));
        } else if (type.equals(ClientDevStore.TYPE_VANILLA_SCRIPT)) {
            // At the player: what runs it may run it elsewhere (its "at").
            buttons.add(Button.builder(Component.literal("▶ ").append(DevUi.text("vanilla_script.run_now")), b -> screen.playtest("script_run", key.id()))
                    .tooltip(Tooltip.create(DevUi.text("vanilla_script.run_now_tooltip"))).build());
        } else if (type.equals(ClientDevStore.TYPE_SCENE)) {
            buttons.add(Button.builder(Component.literal("🎥 ").append(DevUi.text("scene.camera")), b -> screen.openSceneCamera(key.id()))
                    .tooltip(Tooltip.create(DevUi.text("scene.camera_tooltip"))).build());
            buttons.add(Button.builder(Component.literal("▶ ").append(DevUi.text("scene.watch")), b -> screen.watchScene(key.id()))
                    .tooltip(Tooltip.create(DevUi.text("scene.watch_tooltip"))).build());
        }
        testsY = -1;
        if (buttons.isEmpty()) {
            return y;
        }
        // Under a heading of their own, as the form's groups.
        testsY = y;
        y += 12;
        int each = (w - (buttons.size() - 1) * 2) / buttons.size();
        for (int i = 0; i < buttons.size(); i++) {
            Button button = buttons.get(i);
            button.setWidth(each);
            button.setHeight(18);
            button.setPosition(x + i * (each + 2), y);
            screen.add(button);
        }
        return y + 24;
    }

    private static Button test(DevModeScreen screen, String icon, String label, String action, NodeKey key) {
        return Button.builder(Component.literal(icon).append(DevUi.text(label)), b -> screen.playtest(action, key.id()))
                .tooltip(Tooltip.create(DevUi.text(label))).build();
    }

    /**
     * The document's long text: not part of the definition's JSON, so outside the form. A button with its first line
     * opens the text window; the text goes with the definition when it is saved, as one undoable step.
     */
    private int documentText(DevModeScreen screen, NodeKey key, JsonObject json, int x, int y, int w) {
        ResourceLocation textId = documentTextId(key.id(), json);
        textLabel = DevUi.text("document.text");
        textLabelColor = DevUi.LABEL;
        textLabelY = y - 10;
        String current = pendingText != null ? pendingText : text(textId, ClientDevStore.activeLanguage()).orElse("");
        screen.add(textButton(screen, current, DevUi.text("document.text_hint"), () -> screen.textEditor().open(
                DevUi.text("text.title_document", key.id().toString()), current, hint(textId),
                text -> {
                    pendingFor = key;
                    pendingText = text;
                    view.dirty = true;
                    view.save(screen);
                },
                text -> screen.preview(key.id(), text)))
                .tooltip(Tooltip.create(DevUi.text("text.edit_tooltip", textId.toString()))).bounds(x, y, w, 18).build());
        return y + 24;
    }

    /**
     * A Codex entry's sections' texts, a row each by the section's title, saved on their own: one click each, as the
     * sections' pages have them too. A boss's are in its form, under its sections.
     */
    private int sectionTexts(DevModeScreen screen, NodeKey key, JsonObject json, int x, int y, int w) {
        Map<String, ResourceLocation> texts = new LinkedHashMap<>();
        textLabel = DevUi.text("text.sections");
        textLabelColor = DevUi.ACCENT;
        textLabelY = y;
        y += 10;
        if (key.type().equals(ClientDevStore.TYPE_CODEX)) {
            if (json.get("sections") instanceof JsonArray sections) {
                for (JsonElement element : sections) {
                    if (element instanceof JsonObject section && section.get("id") instanceof JsonPrimitive id) {
                        String title = ClientDevStore.readStoryText(section, "title", "");
                        ResourceLocation textId = ownText(section).orElseGet(() ->
                                ResourceLocation.tryBuild(key.id().getNamespace(), "codex/" + key.id().getPath() + "/" + id.getAsString()));
                        if (textId != null) {
                            texts.put(title.isBlank() ? id.getAsString() : title, textId);
                        }
                    }
                }
            }
        }
        for (Map.Entry<String, ResourceLocation> entry : texts.entrySet()) {
            ResourceLocation textId = entry.getValue();
            String current = text(textId, ClientDevStore.activeLanguage()).orElse("");
            String first = firstLine(current);
            Component label = Component.literal(entry.getKey() + ": ").append(first.isEmpty() ? DevUi.text("text.empty") : Component.literal(first));
            screen.add(textButton(screen, label, () -> screen.textEditor().open(
                    DevUi.text("text.title_section", key.id().toString(), entry.getKey()), current, hint(textId),
                    text -> DevRequests.saveText(textId, text), null))
                    .tooltip(Tooltip.create(DevUi.text("text.edit_tooltip", textId.toString()))).bounds(x, y, w, 18).build());
            y += 20;
        }
        return y + 4;
    }

    /** A button "✎ <the text's first line>", or the hint while there is none. */
    private static Button.Builder textButton(DevModeScreen screen, String text, Component empty, Runnable open) {
        String first = firstLine(text);
        return textButton(screen, first.isEmpty() ? empty : Component.literal(first), open);
    }

    private static Button.Builder textButton(DevModeScreen screen, Component label, Runnable open) {
        String shown = screen.font().plainSubstrByWidth("✎ " + label.getString(), DevUi.RIGHT_PANEL_W - 30);
        return Button.builder(Component.literal(shown), b -> open.run());
    }

    private static String firstLine(String text) {
        return text.lines().filter(line -> !line.isBlank()).findFirst().orElse("");
    }

    /** What the window shows while the text is empty: the source language's text when another language is edited. */
    static Component hint(ResourceLocation textId) {
        String source = ClientDevStore.sourceLanguage();
        if (!ClientDevStore.activeLanguage().equalsIgnoreCase(source)) {
            Optional<String> original = text(textId, source);
            if (original.isPresent()) {
                return Component.literal(original.get());
            }
        }
        return DevUi.text("text.hint");
    }

    /** A text as the story folder has it, else a resource pack, in exactly that language. */
    private static Optional<String> text(ResourceLocation textId, String language) {
        return ClientDevStore.document(textId, language).or(() -> DocumentTexts.load(textId, language));
    }

    private static Optional<ResourceLocation> ownText(JsonObject object) {
        return object.get("text") instanceof JsonPrimitive text ? Optional.ofNullable(ResourceLocation.tryParse(text.getAsString())) : Optional.empty();
    }

    /** A document's text file: its {@code content}, else the document's own id. */
    static ResourceLocation documentTextId(ResourceLocation document, JsonObject json) {
        ResourceLocation content = json.get("content") instanceof JsonPrimitive text ? ResourceLocation.tryParse(text.getAsString()) : null;
        return content != null ? content : document;
    }

    // --- the quest giver

    /**
     * What the NPC giving the quest says before, during and after it (see {@link QuestGiver}): a row per phase, its
     * dialogue (opens the graph) or "+ New". Shown only when an NPC's dialogue gives the quest.
     */
    private int giver(DevModeScreen screen, NodeKey quest, int x, int y, int w) {
        QuestGiver.Giver giver = QuestGiver.find(quest.id());
        if (giver == null) {
            return y;
        }
        giverTitle = DevUi.str("giver.title", StoryView.title(giver.npc()));
        giverY = y;
        y += 12;
        int labelW = 64;
        for (QuestGiver.Phase phase : QuestGiver.Phase.values()) {
            ResourceLocation dialogue = giver.dialogues().get(phase);
            Button button = dialogue != null
                    ? Button.builder(Component.literal("💬 " + StoryView.title(new NodeKey(ClientDevStore.TYPE_DIALOGUE, dialogue))),
                            b -> screen.openDialogue(dialogue)).tooltip(Tooltip.create(DevUi.text("giver.open", dialogue.toString()))).build()
                    : Button.builder(DevUi.text("giver.create"), b -> view.addGiverDialogue(screen, quest.id(), giver, phase))
                            .tooltip(Tooltip.create(DevUi.text("giver.create_tooltip." + phase.name().toLowerCase(Locale.ROOT)))).build();
            button.setWidth(w - labelW);
            button.setHeight(18);
            button.setPosition(x + labelW, y);
            screen.add(button);
            giverRows.add(new GiverRow(phase, y));
            y += 20;
        }
        return y + 4;
    }

    private void renderGiver(Font font, GuiGraphics graphics, int left) {
        if (giverTitle == null) {
            return;
        }
        graphics.drawString(font, font.plainSubstrByWidth(giverTitle, DevUi.RIGHT_PANEL_W - 16), left + 8, giverY + 1, DevUi.ACCENT, false);
        for (GiverRow row : giverRows) {
            graphics.drawString(font, DevUi.text("giver." + row.phase().name().toLowerCase(Locale.ROOT)), left + 8, row.y() + 5, DevUi.LABEL, false);
        }
    }

    // --- script blocks

    /**
     * The script block's file and handler: where they stand on the server, picking the file (then the handler in it)
     * from the server's scripts, opening it, and making a new one from a template.
     */
    private int script(DevModeScreen screen, NodeKey key, JsonObject json, int x, int y, int w) {
        ClientDevStore.ScriptState state = ClientDevStore.scriptState(key.id());
        scriptState = state;
        scriptStateY = y;
        y += ClientDevStore.isDerivedScript(key.id()) ? 24 : 12;
        int third = (w - 4) / 3;
        screen.add(Button.builder(Component.literal("📂 ").append(DevUi.text("script.pick_file")), b -> pickScriptFile(screen, json))
                .tooltip(Tooltip.create(DevUi.text("script.pick_file_tooltip"))).bounds(x, y, third, 18).build());
        Button open = Button.builder(Component.literal("↗ ").append(DevUi.text("script.open")), b -> openScript(screen, key))
                .tooltip(Tooltip.create(DevUi.text("script.open_tooltip"))).bounds(x + third + 2, y, third, 18).build();
        open.active = ClientDevStore.scriptFile(key.id()) != null;
        screen.add(open);
        screen.add(Button.builder(Component.literal("↻ ").append(DevUi.text("script.refresh")), b -> DevRequests.requestScripts())
                .tooltip(Tooltip.create(DevUi.text("script.refresh_tooltip"))).bounds(x + (third + 2) * 2, y, third, 18).build());
        y += 20;
        if (state == ClientDevStore.ScriptState.NO_FILE || state == ClientDevStore.ScriptState.FILE_MISSING) {
            int half = (w - 2) / 2;
            screen.add(Button.builder(DevUi.text("script.create_action"), b -> createScript(screen, key, json, false))
                    .tooltip(Tooltip.create(DevUi.text("script.create_tooltip", DevScripts.fileFor(ClientDevStore.scriptHook(key.id()))))).bounds(x, y, half, 18).build());
            screen.add(Button.builder(DevUi.text("script.create_condition"), b -> createScript(screen, key, json, true))
                    .tooltip(Tooltip.create(DevUi.text("script.create_tooltip", DevScripts.fileFor(ClientDevStore.scriptHook(key.id()))))).bounds(x + half + 2, y, half, 18).build());
            y += 20;
        }
        return y + 4;
    }

    private void pickScriptFile(DevModeScreen screen, JsonObject json) {
        List<Catalog.Entry> entries = new ArrayList<>();
        for (StoryLinks.ScriptFile file : ClientDevStore.scripts().files().values()) {
            int handlers = file.actions().size() + file.conditions().size();
            entries.add(new Catalog.Entry(file.path(), handlers > 0 ? DevUi.str("script.file_handlers", file.path(), handlers) : file.path(),
                    new ItemStack(Items.PAPER)));
        }
        screen.catalog().openList(DevUi.text("script.pick_file_title"), entries, (kind, entry) -> {
            json.addProperty("file", entry.id());
            StoryLinks.ScriptFile file = ClientDevStore.scripts().files().get(entry.id());
            List<String> handlers = new ArrayList<>();
            if (file != null) {
                handlers.addAll(file.actions());
                handlers.addAll(file.conditions());
            }
            if (handlers.size() == 1) {
                setHook(json, handlers.get(0));
            } else if (handlers.size() > 1) {
                List<Catalog.Entry> choices = new ArrayList<>();
                file.actions().forEach(hook -> choices.add(new Catalog.Entry(hook, DevUi.str("script.handler_action", hook), new ItemStack(Items.REDSTONE_TORCH))));
                file.conditions().forEach(hook -> choices.add(new Catalog.Entry(hook, DevUi.str("script.handler_condition", hook), new ItemStack(Items.COMPARATOR))));
                screen.catalog().openList(DevUi.text("script.pick_handler_title"), choices, (k, handler) -> {
                    setHook(json, handler.id());
                    view.changed(screen);
                });
            }
            view.changed(screen);
        });
        screen.rebuild();
    }

    /** The handler; the block's own id needs no {@code hook}. */
    private void setHook(JsonObject json, String hook) {
        NodeKey key = view.selected;
        if (key != null && key.id().toString().equals(hook)) {
            json.remove("hook");
        } else {
            json.addProperty("hook", hook);
        }
    }

    private void createScript(DevModeScreen screen, NodeKey key, JsonObject json, boolean condition) {
        ResourceLocation hook = ClientDevStore.scriptHook(key.id());
        json.addProperty("file", DevScripts.fileFor(hook));
        view.changed(screen);
        DevRequests.createScript(hook, condition);
        screen.status(DevUi.text("status.script_creating", DevScripts.fileFor(hook)), DevUi.OK);
    }

    /** In singleplayer the server's files are on this computer: they open in the system's editor for .js files. */
    private static void openScript(DevModeScreen screen, NodeKey key) {
        String file = ClientDevStore.scriptFile(key.id());
        if (file == null) {
            return;
        }
        MinecraftServer server = Minecraft.getInstance().getSingleplayerServer();
        if (server == null) {
            screen.status(DevUi.text("status.script_on_server", ClientDevStore.scripts().folder() + "/" + file), DevUi.WARN);
            return;
        }
        Path path = DevScripts.folder(server).resolve(file).normalize();
        if (!path.startsWith(DevScripts.folder(server)) || !Files.isRegularFile(path)) {
            screen.status(DevUi.text("status.script_missing", file), DevUi.BAD);
            return;
        }
        Util.getPlatform().openFile(path.toFile());
    }

    private void renderScriptState(Font font, GuiGraphics graphics, int left) {
        if (scriptState == null) {
            return;
        }
        NodeKey key = view.selected;
        String hook = key != null ? ClientDevStore.scriptHook(key.id()).toString() : "";
        int color = switch (scriptState) {
            case READY -> DevUi.GOOD;
            case FILE_MISSING, NOT_REGISTERED -> DevUi.ERROR;
            default -> DevUi.WARN;
        };
        String line = DevUi.str("script.state." + scriptState.name().toLowerCase(Locale.ROOT), hook);
        graphics.drawString(font, font.plainSubstrByWidth(line, DevUi.RIGHT_PANEL_W - 16), left + 8, scriptStateY + 1, color, false);
        if (key != null && ClientDevStore.isDerivedScript(key.id())) {
            // No block file: the block comes from the script itself.
            graphics.drawString(font, font.plainSubstrByWidth(DevUi.str("script.derived"), DevUi.RIGHT_PANEL_W - 16), left + 8, scriptStateY + 13, DevUi.LABEL, false);
        }
    }

    // --- scripts of commands

    /**
     * A script of commands runs only when something runs it: whether anything does (a warning while nothing does),
     * "+ Run it in…" making a quest's start, a dialogue's end or a story event run it, and how its commands parse on
     * the server (drawn in {@link #renderScriptCheck}).
     */
    private int vanillaScript(DevModeScreen screen, NodeKey key, int x, int y, int w) {
        notes.add(new Note(DevUi.str("vanilla_script.when"), DevUi.ACCENT, y + 1));
        y += 12;
        int callers = callers(key).size();
        notes.add(callers == 0 ? new Note("⚠ " + DevUi.str("vanilla_script.nobody"), DevUi.WARN, y + 1)
                : new Note("✓ " + DevUi.str("vanilla_script.run_by", callers), DevUi.GOOD, y + 1));
        y += 12;
        screen.add(Button.builder(DevUi.text("vanilla_script.run_in"), b -> pickCaller(screen, key))
                .tooltip(Tooltip.create(DevUi.text("vanilla_script.run_in_tooltip"))).bounds(x, y, w, 18).build());
        y += 24;
        notes.add(new Note(DevUi.str("vanilla_script.check"), DevUi.ACCENT, y + 1));
        scriptCheckY = y + 12;
        return y + 12 + 24 + 4;
    }

    /** The nodes running the script, each once. */
    private static List<NodeKey> callers(NodeKey script) {
        List<NodeKey> found = new ArrayList<>();
        for (StoryLinks.Edge edge : ClientDevStore.collectEdges()) {
            if (edge.to().equals(script) && !found.contains(edge.from()) && ClientDevStore.getJson(edge.from().type(), edge.from().id()) != null) {
                found.add(edge.from());
            }
        }
        return found;
    }

    /** What is to run the script: a new story event, dialogue or quest, or one there is (a quest at its start, a dialogue at its end). */
    private void pickCaller(DevModeScreen screen, NodeKey script) {
        List<NodeKey> already = callers(script);
        List<Catalog.Entry> entries = new ArrayList<>();
        entries.add(new Catalog.Entry(Catalog.SECTION + "new", DevUi.str("vanilla_script.section_new"), ItemStack.EMPTY));
        entries.add(new Catalog.Entry(NEW_CALLER + Template.EVENT.name(), DevUi.str("vanilla_script.new_event"), new ItemStack(Items.REDSTONE_TORCH)));
        entries.add(new Catalog.Entry(NEW_CALLER + Template.DIALOGUE_SCREEN.name(), DevUi.str("vanilla_script.new_dialogue"), new ItemStack(Items.WRITABLE_BOOK)));
        entries.add(new Catalog.Entry(NEW_CALLER + Template.QUEST_MAIN.name(), DevUi.str("vanilla_script.new_quest"), new ItemStack(Items.FILLED_MAP)));
        for (ResourceLocation type : List.of(ClientDevStore.TYPE_EVENT, ClientDevStore.TYPE_DIALOGUE, ClientDevStore.TYPE_QUEST)) {
            String kind = DevUi.shortId(type.toString());
            List<Catalog.Entry> rows = new ArrayList<>();
            ClientDevStore.byType(type).forEach((id, raw) -> {
                NodeKey node = new NodeKey(type, id);
                if (!already.contains(node)) {
                    rows.add(new Catalog.Entry(type + "|" + id, StoryView.title(node), StoryView.icon(node, ClientDevStore.parseObject(raw))));
                }
            });
            if (!rows.isEmpty()) {
                rows.sort(Comparator.comparing(Catalog.Entry::label));
                entries.add(new Catalog.Entry(Catalog.SECTION + kind, DevUi.str("vanilla_script.section_" + kind), ItemStack.EMPTY));
                entries.addAll(rows);
            }
        }
        screen.catalog().openList(DevUi.text("vanilla_script.run_in_title"), entries, (kind, entry) -> {
            if (entry.id().startsWith(NEW_CALLER)) {
                try {
                    view.createLinked(screen, script, Template.valueOf(entry.id().substring(NEW_CALLER.length())), true);
                } catch (IllegalArgumentException ignored) {
                }
            } else {
                NodeKey caller = parseNodeKey(entry.id());
                if (caller != null) {
                    view.saveEdits(screen);
                    view.link(screen, caller, script);
                }
            }
            screen.rebuild();
        });
    }

    // --- scenes: what comes before and after

    /**
     * Shows the actual nodes wired before the scene (what plays it) and after the scene (what follows its end), each as
     * a clickable row with a quick unlink button, plus "+" pickers to add existing or new nodes on either side.
     */
    private int sceneFlow(DevModeScreen screen, NodeKey key, JsonObject json, int x, int y, int w) {
        List<NodeKey> before = callers(key);
        List<NodeKey> after = sceneAfter(key);
        int limit = screen.height >= 460 ? 3 : 2;
        int maxBefore = after.size() <= 1 ? limit : Math.min(limit, 2);
        int maxAfter = before.size() <= 1 ? limit : Math.min(limit, 2);
        y = sceneFlowSide(screen, key, json, x, y, w, true, before, maxBefore);
        y += 4;
        y = sceneFlowSide(screen, key, json, x, y, w, false, after, maxAfter);
        return y + 4;
    }

    private int sceneFlowSide(DevModeScreen screen, NodeKey scene, JsonObject sceneJson, int x, int y, int w,
            boolean isBefore, List<NodeKey> nodes, int maxShown) {
        notes.add(new Note(DevUi.str(isBefore ? "scene.flow.before_heading" : "scene.flow.after_heading"), DevUi.ACCENT, y + 4));
        screen.add(Button.builder(Component.literal("+"), b -> {
                    if (isBefore) {
                        pickSceneBefore(screen, scene);
                    } else {
                        pickSceneAfter(screen, scene);
                    }
                })
                .tooltip(Tooltip.create(DevUi.text(isBefore ? "scene.flow.before_tooltip" : "scene.flow.after_tooltip")))
                .bounds(x + w - 19, y, 19, 17).build());
        y += 19;
        if (nodes.isEmpty()) {
            notes.add(isBefore
                    ? new Note("⚠ " + DevUi.str("scene.flow.before_empty"), DevUi.WARN, y + 1)
                    : new Note(DevUi.str("scene.flow.after_empty"), DevUi.MUTED, y + 1));
            return y + 13;
        }
        int shown = Math.min(nodes.size(), maxShown);
        for (int i = 0; i < shown; i++) {
            NodeKey node = nodes.get(i);
            flowShown.add((!isBefore) + " " + node);
            boolean removable;
            if (isBefore) {
                String raw = ClientDevStore.getJson(node.type(), node.id());
                removable = raw != null && StoryEdits.unlink(ClientDevStore.parseObject(raw), scene);
            } else {
                removable = StoryEdits.unlink(sceneJson.deepCopy(), node);
            }
            int bw = removable ? w - 21 : w;
            String title = StoryView.title(node);
            screen.add(Button.builder(Component.literal(StoryView.glyph(node.type()) + " " + title), b -> {
                        view.select(screen, node);
                        screen.rebuild();
                    })
                    .tooltip(Tooltip.create(DevUi.text("scene.flow.open_node", title, node.id().toString())))
                    .bounds(x, y, bw, 17).build());
            if (removable) {
                screen.add(Button.builder(Component.literal("✕"), b -> {
                            if (isBefore) {
                                view.unlinkFrom(screen, node, scene);
                            } else {
                                view.unlinkSelected(screen, node);
                            }
                        })
                        .tooltip(Tooltip.create(DevUi.text("links.remove")))
                        .bounds(x + w - 19, y, 19, 17).build());
            }
            y += 19;
        }
        if (nodes.size() > shown) {
            notes.add(new Note(DevUi.str("links.more", nodes.size() - shown), DevUi.MUTED, y + 1));
            y += 12;
        }
        return y;
    }

    /** Nodes that follow the scene (started at its end or waiting on its finish), excluding shot anchors and talks. */
    private static List<NodeKey> sceneAfter(NodeKey scene) {
        List<NodeKey> found = new ArrayList<>();
        for (StoryLinks.Edge edge : ClientDevStore.collectEdges()) {
            if (edge.from().equals(scene) && !edge.to().equals(scene)
                    && !edge.label().equals("anchor") && !edge.label().equals("look")
                    && !edge.label().equals("talk") && !edge.label().equals("in_scene")
                    && !found.contains(edge.to()) && ClientDevStore.getJson(edge.to().type(), edge.to().id()) != null) {
                found.add(edge.to());
            }
        }
        return found;
    }

    /** What plays this scene: a new or existing story event, dialogue, quest, or another scene. */
    private void pickSceneBefore(DevModeScreen screen, NodeKey scene) {
        List<NodeKey> already = callers(scene);
        List<Catalog.Entry> entries = new ArrayList<>();
        entries.add(new Catalog.Entry(Catalog.SECTION + "new", DevUi.str("vanilla_script.section_new"), ItemStack.EMPTY));
        entries.add(new Catalog.Entry(NEW_CALLER + Template.EVENT.name(), DevUi.str("vanilla_script.new_event"), new ItemStack(Items.REDSTONE_TORCH)));
        entries.add(new Catalog.Entry(NEW_CALLER + Template.DIALOGUE_SCREEN.name(), DevUi.str("vanilla_script.new_dialogue"), new ItemStack(Items.WRITABLE_BOOK)));
        entries.add(new Catalog.Entry(NEW_CALLER + Template.QUEST_MAIN.name(), DevUi.str("vanilla_script.new_quest"), new ItemStack(Items.FILLED_MAP)));
        entries.add(new Catalog.Entry(NEW_CALLER + Template.SCENE.name(), DevUi.str("scene.flow.new_scene_before"), new ItemStack(Items.SPYGLASS)));
        appendExistingNodes(entries, ClientDevStore.TYPE_EVENT, DevUi.str("vanilla_script.section_event"), scene, already);
        appendExistingNodes(entries, ClientDevStore.TYPE_DIALOGUE, DevUi.str("vanilla_script.section_dialogue"), scene, already);
        appendExistingNodes(entries, ClientDevStore.TYPE_QUEST, DevUi.str("vanilla_script.section_quest"), scene, already);
        appendExistingNodes(entries, ClientDevStore.TYPE_SCENE, DevUi.str("scene.flow.section_scene_before"), scene, already);
        screen.catalog().openList(DevUi.text("scene.flow.before_title"), entries, (kind, entry) -> {
            if (entry.id().startsWith(NEW_CALLER)) {
                try {
                    view.createLinked(screen, scene, Template.valueOf(entry.id().substring(NEW_CALLER.length())), true);
                } catch (IllegalArgumentException ignored) {
                }
            } else {
                NodeKey caller = parseNodeKey(entry.id());
                if (caller != null) {
                    view.saveEdits(screen);
                    view.link(screen, caller, scene);
                }
            }
            screen.rebuild();
        });
    }

    /** What follows this scene: a new or existing quest, dialogue, scene, script, or document. */
    private void pickSceneAfter(DevModeScreen screen, NodeKey scene) {
        List<NodeKey> already = sceneAfter(scene);
        List<Catalog.Entry> entries = new ArrayList<>();
        entries.add(new Catalog.Entry(Catalog.SECTION + "new", DevUi.str("vanilla_script.section_new"), ItemStack.EMPTY));
        entries.add(new Catalog.Entry(NEW_CALLER + Template.QUEST_MAIN.name(), DevUi.str("scene.flow.new_quest_after"), new ItemStack(Items.FILLED_MAP)));
        entries.add(new Catalog.Entry(NEW_CALLER + Template.DIALOGUE_SCREEN.name(), DevUi.str("scene.flow.new_dialogue_after"), new ItemStack(Items.WRITABLE_BOOK)));
        entries.add(new Catalog.Entry(NEW_CALLER + Template.SCENE.name(), DevUi.str("scene.flow.new_scene_after"), new ItemStack(Items.SPYGLASS)));
        entries.add(new Catalog.Entry(NEW_CALLER + Template.VANILLA_SCRIPT.name(), DevUi.str("scene.flow.new_script_after"), new ItemStack(Items.COMMAND_BLOCK)));
        entries.add(new Catalog.Entry(NEW_CALLER + Template.DOCUMENT.name(), DevUi.str("scene.flow.new_document_after"), new ItemStack(Items.BOOK)));
        appendExistingNodes(entries, ClientDevStore.TYPE_QUEST, DevUi.str("scene.flow.section_quest_after"), scene, already);
        appendExistingNodes(entries, ClientDevStore.TYPE_DIALOGUE, DevUi.str("scene.flow.section_dialogue_after"), scene, already);
        appendExistingNodes(entries, ClientDevStore.TYPE_SCENE, DevUi.str("scene.flow.section_scene_after"), scene, already);
        appendExistingNodes(entries, ClientDevStore.TYPE_VANILLA_SCRIPT, DevUi.str("scene.flow.section_script_after"), scene, already);
        appendExistingNodes(entries, ClientDevStore.TYPE_DOCUMENT, DevUi.str("scene.flow.section_document_after"), scene, already);
        screen.catalog().openList(DevUi.text("scene.flow.after_title"), entries, (kind, entry) -> {
            if (entry.id().startsWith(NEW_CALLER)) {
                try {
                    view.createLinked(screen, scene, Template.valueOf(entry.id().substring(NEW_CALLER.length())), false);
                } catch (IllegalArgumentException ignored) {
                }
            } else {
                NodeKey target = parseNodeKey(entry.id());
                if (target != null) {
                    view.saveEdits(screen);
                    view.link(screen, scene, target);
                }
            }
            screen.rebuild();
        });
    }

    private static void appendExistingNodes(List<Catalog.Entry> entries, ResourceLocation type, String heading, NodeKey self, List<NodeKey> skip) {
        List<Catalog.Entry> rows = new ArrayList<>();
        ClientDevStore.byType(type).forEach((id, raw) -> {
            NodeKey node = new NodeKey(type, id);
            if (!node.equals(self) && !skip.contains(node)) {
                rows.add(new Catalog.Entry(type + "|" + id, StoryView.title(node), StoryView.icon(node, ClientDevStore.parseObject(raw))));
            }
        });
        if (!rows.isEmpty()) {
            rows.sort(Comparator.comparing(Catalog.Entry::label));
            entries.add(new Catalog.Entry(Catalog.SECTION + DevUi.shortId(type.toString()), heading, ItemStack.EMPTY));
            entries.addAll(rows);
        }
    }

    private static @Nullable NodeKey parseNodeKey(String encoded) {
        int bar = encoded.indexOf('|');
        if (bar <= 0 || bar >= encoded.length() - 1) {
            return null;
        }
        ResourceLocation type = ResourceLocation.tryParse(encoded.substring(0, bar));
        ResourceLocation id = ResourceLocation.tryParse(encoded.substring(bar + 1));
        return type != null && id != null ? new NodeKey(type, id) : null;
    }

    // --- phrases: which NPCs use them

    /** Shows which NPCs use this phrases node (clickable rows with quick unlink) plus "+" to assign to an NPC on click or chatter. */
    private int phrasesUsage(DevModeScreen screen, NodeKey key, int x, int y, int w) {
        notes.add(new Note(DevUi.str("phrases.usage.title"), DevUi.ACCENT, y + 4));
        screen.add(Button.builder(Component.literal("+"), b -> pickPhrasesNpc(screen, key))
                .tooltip(Tooltip.create(DevUi.text("phrases.usage.add_tooltip")))
                .bounds(x + w - 19, y, 19, 17).build());
        y += 19;
        List<NodeKey> users = callers(key);
        if (users.isEmpty()) {
            notes.add(new Note("⚠ " + DevUi.str("phrases.usage.empty"), DevUi.WARN, y + 1));
            return y + 17;
        }
        int shown = Math.min(users.size(), screen.height >= 460 ? 3 : 2);
        for (int i = 0; i < shown; i++) {
            NodeKey npc = users.get(i);
            flowShown.add("false " + npc);
            String raw = ClientDevStore.getJson(npc.type(), npc.id());
            boolean removable = raw != null && StoryEdits.unlink(ClientDevStore.parseObject(raw), key);
            int bw = removable ? w - 21 : w;
            String title = StoryView.title(npc);
            screen.add(Button.builder(Component.literal(StoryView.glyph(npc.type()) + " " + title), b -> {
                        view.select(screen, npc);
                        screen.rebuild();
                    })
                    .tooltip(Tooltip.create(DevUi.text("scene.flow.open_node", title, npc.id().toString())))
                    .bounds(x, y, bw, 17).build());
            if (removable) {
                screen.add(Button.builder(Component.literal("✕"), b -> view.unlinkFrom(screen, npc, key))
                        .tooltip(Tooltip.create(DevUi.text("links.remove")))
                        .bounds(x + w - 19, y, 19, 17).build());
            }
            y += 19;
        }
        if (users.size() > shown) {
            notes.add(new Note(DevUi.str("links.more", users.size() - shown), DevUi.MUTED, y + 1));
            y += 12;
        }
        return y + 4;
    }

    private void pickPhrasesNpc(DevModeScreen screen, NodeKey phrases) {
        List<Catalog.Entry> clickRows = new ArrayList<>();
        List<Catalog.Entry> chatterRows = new ArrayList<>();
        ClientDevStore.byType(ClientDevStore.TYPE_NPC).forEach((id, raw) -> {
            NodeKey npc = new NodeKey(ClientDevStore.TYPE_NPC, id);
            JsonObject obj = ClientDevStore.parseObject(raw);
            String title = StoryView.title(npc);
            ItemStack icon = StoryView.icon(npc, obj);
            if (StoryEdits.linkClickPhrases(obj.deepCopy(), phrases.id())) {
                clickRows.add(new Catalog.Entry("click|" + id, title, icon));
            }
            if (StoryEdits.linkChatterPhrases(obj.deepCopy(), phrases.id())) {
                chatterRows.add(new Catalog.Entry("chatter|" + id, title, icon));
            }
        });
        clickRows.sort(Comparator.comparing(Catalog.Entry::label));
        chatterRows.sort(Comparator.comparing(Catalog.Entry::label));
        List<Catalog.Entry> entries = new ArrayList<>();
        if (!clickRows.isEmpty()) {
            entries.add(new Catalog.Entry(Catalog.SECTION + "click", DevUi.str("phrases.usage.section_click"), ItemStack.EMPTY));
            entries.addAll(clickRows);
        }
        if (!chatterRows.isEmpty()) {
            entries.add(new Catalog.Entry(Catalog.SECTION + "chatter", DevUi.str("phrases.usage.section_chatter"), ItemStack.EMPTY));
            entries.addAll(chatterRows);
        }
        screen.catalog().openList(DevUi.text("phrases.usage.pick_title"), entries, (kind, entry) -> {
            int bar = entry.id().indexOf('|');
            if (bar > 0 && bar < entry.id().length() - 1) {
                boolean onClick = entry.id().startsWith("click|");
                ResourceLocation npcId = ResourceLocation.tryParse(entry.id().substring(bar + 1));
                if (npcId != null) {
                    view.linkPhrases(screen, new NodeKey(ClientDevStore.TYPE_NPC, npcId), phrases, onClick);
                }
            }
            screen.rebuild();
        });
    }

    /**
     * How the commands parsed on the server, in two rows: all of them, or the first problem and how many more, or
     * that the check waits for a save; then the lines' syntax.
     */
    private void renderScriptCheck(DevModeScreen screen, GuiGraphics graphics, int left) {
        NodeKey key = view.selected;
        if (scriptCheckY < 0 || key == null || view.editing == null) {
            return;
        }
        int commands = 0;
        if (view.editing.get("lines") instanceof JsonArray lines) {
            for (JsonElement line : lines) {
                if (line instanceof JsonPrimitive text && !VanillaScriptDefinition.skipped(text.getAsString())
                        && VanillaScriptDefinition.waitSeconds(text.getAsString()) == null) {
                    commands++;
                }
            }
        }
        List<String> problems = new ArrayList<>();
        String needle = key.type() + " " + key.id() + ": ";
        for (String issue : ClientDevStore.issuesFor(key.type(), key.id())) {
            int at = issue.indexOf(needle);
            String message = at >= 0 ? issue.substring(at + needle.length()) : issue;
            if (!message.equals(VanillaScripts.NO_COMMANDS)) {
                Matcher line = SCRIPT_LINE.matcher(message);
                problems.add(line.matches() ? DevUi.str("vanilla_script.line", line.group(1), line.group(2)) : message);
            }
        }
        String first;
        int color;
        if (view.dirty) {
            first = DevUi.str("vanilla_script.unsaved");
            color = DevUi.MUTED;
        } else if (commands == 0) {
            first = "⚠ " + DevUi.str("vanilla_script.empty");
            color = DevUi.WARN;
        } else if (!problems.isEmpty()) {
            first = "✗ " + problems.get(0);
            color = DevUi.ERROR;
        } else {
            first = "✓ " + DevUi.str("vanilla_script.all_parsed", commands);
            color = DevUi.GOOD;
        }
        int width = DevUi.RIGHT_PANEL_W - 16;
        screen.drawCut(graphics, first, left + 8, scriptCheckY + 1, width, color);
        boolean more = !view.dirty && commands > 0 && problems.size() > 1;
        screen.drawCut(graphics, more ? DevUi.str("vanilla_script.more", problems.size() - 1) : DevUi.str("vanilla_script.syntax"),
                left + 8, scriptCheckY + 13, width, more ? DevUi.ERROR : DevUi.MUTED);
    }

    // --- links

    /** The node's links, listed above the save button; a link that can be taken out gets a ✕. */
    private void addLinks(DevModeScreen screen, NodeKey key, JsonObject json, int x, int w) {
        links.clear();
        Set<String> listed = new HashSet<>();
        for (StoryLinks.Edge edge : ClientDevStore.collectEdges()) {
            boolean outgoing = edge.from().equals(key);
            if (!outgoing && !edge.to().equals(key)) {
                continue;
            }
            NodeKey partner = outgoing ? edge.to() : edge.from();
            if (listed.add(outgoing + " " + partner)) {
                String partnerRaw = ClientDevStore.getJson(partner.type(), partner.id());
                boolean missing = partnerRaw == null;
                if (!missing && flowShown.contains(outgoing + " " + partner)
                        && (!outgoing || (!edge.label().equals("anchor") && !edge.label().equals("look") && !edge.label().equals("talk")))) {
                    continue;
                }
                boolean removable = outgoing
                        ? StoryEdits.unlink(json.deepCopy(), partner)
                        : !missing && StoryEdits.unlink(ClientDevStore.parseObject(partnerRaw), key);
                links.add(new Link(partner, outgoing, StoryView.linkPhrase(edge.label(), outgoing), missing, removable));
            }
        }
        // Broken links first: they are the ones to fix.
        links.sort(Comparator.comparing(link -> !link.missing()));
        int rows = Math.min(links.size(), MAX_LINKS);
        linksTop = screen.height - 34 - rows * LINK_H - (links.size() > rows ? LINK_H : 0);
        for (int i = 0; i < rows; i++) {
            Link link = links.get(i);
            if (link.removable()) {
                screen.add(Button.builder(Component.literal("✕"), b -> {
                            if (link.outgoing()) {
                                view.unlinkSelected(screen, link.partner());
                            } else {
                                view.unlinkFrom(screen, link.partner(), key);
                            }
                        })
                        .tooltip(Tooltip.create(DevUi.text("links.remove"))).bounds(x + w - 13, linksTop + i * LINK_H, 13, 11).build());
            }
        }
    }

    private void renderLinks(Font font, GuiGraphics graphics, int left) {
        if (links.isEmpty()) {
            return;
        }
        int width = DevUi.RIGHT_PANEL_W - 30;
        graphics.fill(left + 6, linksTop - 14, left + DevUi.RIGHT_PANEL_W - 6, linksTop - 13, DevUi.PANEL_EDGE);
        graphics.drawString(font, DevUi.text("links.title", links.size()), left + 8, linksTop - 11, DevUi.ACCENT, false);
        int rows = Math.min(links.size(), MAX_LINKS);
        for (int i = 0; i < rows; i++) {
            Link link = links.get(i);
            // In words: "← Gives it: 🧑 The elder" rather than "← elder (talk)".
            String partner = link.missing() ? link.partner().id().getPath() : StoryView.glyph(link.partner().type()) + " " + StoryView.title(link.partner());
            String line = (link.outgoing() ? "→ " : "← ") + link.label() + ": " + partner
                    + (link.missing() ? " — " + DevUi.str("links.missing") : "");
            graphics.drawString(font, font.plainSubstrByWidth(line, width), left + 8, linksTop + i * LINK_H + 2, link.missing() ? DevUi.ERROR : DevUi.LABEL, false);
        }
        if (links.size() > rows) {
            graphics.drawString(font, DevUi.text("links.more", links.size() - rows), left + 8, linksTop + rows * LINK_H + 2, DevUi.MUTED, false);
        }
    }

    // --- drawing

    void render(DevModeScreen screen, GuiGraphics graphics) {
        Font font = screen.font();
        NodeKey key = view.selected;
        int left = screen.width - DevUi.RIGHT_PANEL_W;
        DevUi.sidePanel(graphics, left, screen.width, screen.height, false);
        if (key == null || view.editing == null || screen.modalOpen()) {
            return;
        }
        boolean chapter = key.type().equals(ClientDevStore.TYPE_CHAPTER);
        if (pageMode && !nameShown) {
            // Beside the quest's page: the form alone, under the breadcrumbs that say which part it is.
            renderGiver(font, graphics, left);
            if (testsY >= 0) {
                graphics.drawString(font, DevUi.text("inspector.tests"), left + 8, testsY + 1, DevUi.ACCENT, false);
            }
            form.render(graphics, font);
            return;
        }
        // The label of the name below.
        Component header = view.selection.size() > 1 ? DevUi.text("inspector.header_many", view.selection.size())
                : DevUi.text(chapter ? "chapter.header" : "rename.label");
        graphics.drawString(font, header, left + 8, DevUi.TOP_BAR_H + 6, DevUi.ACCENT, false);
        if (chapter) {
            String title = ClientDevStore.readStoryText(view.editing, "title", key.id().getPath());
            screen.drawCut(graphics, title, left + 8, DevUi.TOP_BAR_H + 20, DevUi.RIGHT_PANEL_W - 16, DevUi.TEXT);
        }
        List<String> issues = ClientDevStore.issuesFor(key.type(), key.id());
        if (renameable(key)) {
            // Under the name: why the typed one cannot be, else the validator's first word on the node.
            Optional<StoryRenames.Problem> problem = key.equals(renameFor) ? renameProblem(key) : Optional.empty();
            String line = problem.isPresent() && problem.get() != StoryRenames.Problem.SAME
                    ? DevUi.str("rename.problem." + problem.get().name().toLowerCase(Locale.ROOT),
                    StoryRenames.parse(renameText != null ? renameText : "", key.id()).map(StoryRenames::relationshipScale).map(Object::toString).orElse(""))
                    : issues.isEmpty() ? "" : "⚠ " + issues.get(0);
            screen.drawCut(graphics, line, left + 8, DevUi.TOP_BAR_H + 34, DevUi.RIGHT_PANEL_W - 16, DevUi.BAD);
        } else if (chapter) {
            // Under the icon and the title: its id, or its first issue.
            String second = issues.isEmpty() ? key.id().toString() : "⚠ " + issues.get(0);
            screen.drawCut(graphics, second, left + 8, DevUi.TOP_BAR_H + 34, DevUi.RIGHT_PANEL_W - 16, issues.isEmpty() ? DevUi.MUTED : DevUi.BAD);
        } else {
            // The id line turns into the first issue, in red, when the validator has something to say about this node.
            String second = issues.isEmpty() ? key.id().toString() : "⚠ " + issues.get(0);
            screen.drawCut(graphics, second, left + 8, DevUi.TOP_BAR_H + 18, DevUi.RIGHT_PANEL_W - 16, issues.isEmpty() ? DevUi.MUTED : DevUi.BAD);
        }
        if (textLabel != null) {
            graphics.drawString(font, textLabel, left + 8, textLabelY, textLabelColor, false);
        }
        if (testsY >= 0) {
            graphics.drawString(font, DevUi.text("inspector.tests"), left + 8, testsY + 1, DevUi.ACCENT, false);
        }
        renderScriptState(font, graphics, left);
        for (Note note : notes) {
            screen.drawCut(graphics, note.text(), left + 8, note.y(), DevUi.RIGHT_PANEL_W - 16, note.color());
        }
        renderScriptCheck(screen, graphics, left);
        renderGiver(font, graphics, left);
        form.render(graphics, font);
        renderLinks(font, graphics, left);
    }
}
