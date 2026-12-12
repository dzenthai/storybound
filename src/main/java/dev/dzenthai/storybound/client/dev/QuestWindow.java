package dev.dzenthai.storybound.client.dev;

import com.google.gson.JsonObject;
import dev.dzenthai.storybound.client.ScrollBar;
import dev.dzenthai.storybound.client.SmoothScroll;
import dev.dzenthai.storybound.client.dev.DevModeScreen.MenuItem;
import dev.dzenthai.storybound.client.dev.NodeTemplates.Template;
import dev.dzenthai.storybound.core.story.StoryFlow;
import dev.dzenthai.storybound.core.story.StoryLinks.Edge;
import dev.dzenthai.storybound.core.story.StoryLinks.NodeKey;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;
import dev.dzenthai.storybound.platform.Lists;

/**
 * A quest's page in the middle of the map, as a quest book's window, sized to its lines: the quest as the player lives
 * it, top to bottom. How the player gets it, what the player does (its stages, each with the story events, dialogues,
 * scenes and markers on it), what runs while it is active, and what comes when it is done (its reward, what runs after
 * it, the quests it leads to).
 * Every line is something to change: a click shows it on the right (the quest's own form there, opened on that part:
 * its start, a stage, its reward; or the node the line names), and the line stays lit, so the two sides read as one.
 * An empty part is a line that says what to add ("+ How does the player get this quest?"). A "+" on a stage puts a new
 * or an existing event, dialogue, scene or marker there. Built from {@link QuestOutline}, from the JSON alone.
 */
final class QuestWindow {
    /** The page's width follows its lines, as a quest book's window does, between these. */
    private static final int MIN_W = 240;
    private static final int MAX_W = 340;
    private static final int HEADER = 26;
    private static final int FOOTER = 28;
    private static final int LINE = 12;
    private static final int PAD = 8;
    /** Where a stage's words start after its number, and where what belongs to it starts. */
    private static final int INDENT = 12;
    private static final int PLUS = 11;
    /** The shade over the map behind the page: a quest book's (FTB Quests dims its screen so behind a quest). */
    private static final int DIM = 0xA0202020;
    /** Over the map's nodes, whose items are drawn in depth. */
    private static final float DEPTH = 200;
    /** What the right side shows when the quest is opened: its own form, first page. */
    private static final String QUEST = "quest";
    /** The empty start row: clicking offers how the player gets the quest (NPC dialogue, event trigger, or previous quest). */
    private static final String ADD_START = "add_start";
    /** The "+ Quest after this one" line's focus. */
    private static final String ADD_NEXT = "add_next";
    private static final String NEW_NPC = "@new";

    /** {@code RUNS}: under a story event's line, what the event runs (a scene, a dialogue, a document...). */
    enum Kind { HEADING, PROBLEM, PART, ADD, STAGE, ITEM, QUEST, RUNS }

    /**
     * A line of the page.
     *
     * @param part      for a line that opens a part of the quest's form (its start, a stage, its reward): the form's path
     * @param focus     what the line stands for, so it stays lit while the right side shows it
     * @param stage     the stage a stage row or its attached item belongs to, else null
     * @param stagePlus whether this row draws the stage's "+" button (first line of a stage)
     * @param note      how the node belongs there, in a few words, after its name
     */
    record Row(Kind kind, String text, @Nullable NodeKey node, @Nullable ItemStack icon, @Nullable List<Object> part, String focus,
               @Nullable String stage, boolean stagePlus, String note, boolean missing) {
        static Row heading(String text) {
            return new Row(Kind.HEADING, text, null, null, null, "", null, false, "", false);
        }

        static Row part(Kind kind, String text, List<Object> part, String focus) {
            return new Row(kind, text, null, null, part, focus, null, false, "", false);
        }

        static Row action(Kind kind, String text, String focus) {
            return new Row(kind, text, null, null, null, focus, null, false, "", false);
        }

        boolean clickable() {
            return part != null || node != null || kind == Kind.PROBLEM || focus.equals(ADD_START) || focus.equals(ADD_NEXT);
        }
    }

    private final StoryView view;
    private @Nullable NodeKey quest;
    private List<Row> rows = List.of();
    private String title = "";
    /** The width the page's lines want ({@link #naturalWidth}). */
    private int pageWidth = MIN_W;
    private ItemStack icon = ItemStack.EMPTY;
    /** The page's scroll, in pixels, gliding; its bar can be taken. */
    private final SmoothScroll glide = new SmoothScroll();
    private final ScrollBar bar = new ScrollBar();
    /** The line the right side shows: {@link #QUEST}, a part ("start", "stage:2"...) or "node:" and a node. */
    private String focus = QUEST;
    private long lastClickTime;
    private @Nullable NodeKey lastClicked;

    QuestWindow(StoryView view) {
        this.view = view;
    }

    boolean isOpen() {
        return quest != null;
    }

    @Nullable NodeKey quest() {
        return quest;
    }

    /** Whether a quest page was opened since the game started: until then the map says how to open one. */
    private static boolean everOpened;

    static boolean everOpened() {
        return everOpened;
    }

    /** Opens the quest's page; the right side shows its own form (the quest is selected by whoever opens it). */
    void open(NodeKey key) {
        everOpened = true;
        if (!key.equals(quest)) {
            glide.reset();
        }
        quest = key;
        focus = QUEST;
        refresh();
    }

    void close() {
        quest = null;
        rows = List.of();
    }

    /**
     * Reads the quest again (after an edit, an undo, the server's snapshot). A quest renamed in the inspector is
     * followed (it stays selected under its new id); one that is gone closes the page.
     */
    void refresh() {
        if (quest == null) {
            return;
        }
        String raw = ClientDevStore.getJson(quest.type(), quest.id());
        if (raw == null && view.selected != null && view.selected.type().equals(ClientDevStore.TYPE_QUEST)
                && ClientDevStore.getJson(view.selected.type(), view.selected.id()) != null) {
            quest = view.selected;
            raw = ClientDevStore.getJson(quest.type(), quest.id());
        }
        if (raw == null) {
            close();
            return;
        }
        JsonObject json = ClientDevStore.parseObject(raw);
        title = StoryCards.displayTitle(quest, json);
        icon = StoryCards.icon(quest, json);
        rows = rows(quest, json, net.minecraft.client.Minecraft.getInstance().font);
    }

    // --- what it says

    private List<Row> rows(NodeKey key, JsonObject json, Font font) {
        List<Edge> edges = ClientDevStore.collectEdges();
        QuestOutline.Outline outline = QuestOutline.of(key, ClientDevStore::byType, edges);
        Map<NodeKey, List<NodeKey>> forward = StoryFlow.forward(edges);
        List<Row> list = new ArrayList<>();
        List<NodeKey> before = new ArrayList<>();
        List<NodeKey> next = new ArrayList<>();
        for (StoryFlow.Flow flow : StoryFlow.flows(edges)) {
            if (flow.to().equals(key) && !flow.from().equals(key) && !before.contains(flow.from())) {
                before.add(flow.from());
            }
            if (flow.from().equals(key) && !flow.to().equals(key) && !next.contains(flow.to())) {
                next.add(flow.to());
            }
        }

        // Inline problems on this quest or its own nodes, shown only when something is broken.
        addProblems(list, key, outline);

        // How the player gets it: its own trigger, who gives it, the quests before it; else what to add.
        list.add(Row.heading(DevUi.str("window.starts")));
        boolean starts = false;
        if (json.get("start") instanceof JsonObject start && start.get("trigger") instanceof JsonObject trigger) {
            list.add(Row.part(Kind.PART, DevUi.str("board.self_start", triggerName(trigger)), List.of("start"), "start"));
            starts = true;
        }
        List<NodeKey> chain = outline.starts().stream().filter(node -> !node.type().equals(ClientDevStore.TYPE_QUEST)).toList();
        if (!chain.isEmpty()) {
            List<String> names = new ArrayList<>();
            chain.forEach(node -> names.add(StoryCards.title(node)));
            NodeKey last = Lists.last(chain);
            list.add(new Row(Kind.ITEM, String.join(" → ", names), last, StoryCards.icon(last, ClientDevStore.parseObject(
                    ClientDevStore.getJson(last.type(), last.id()))), null, "node:" + last, null, false, DevUi.str("window.gives"), false));
            starts = true;
        }
        for (NodeKey quest : before) {
            list.add(questRow(quest, "← ", DevUi.str("window.after_quest")));
            starts = true;
        }
        if (!starts) {
            list.add(Row.action(Kind.ADD, DevUi.str("window.add_start"), ADD_START));
        }

        // What the player does: the stages, each with what is on it.
        list.add(Row.heading(DevUi.str("window.stages")));
        List<QuestOutline.Stage> stages = outline.stages();
        for (int i = 0; i < stages.size(); i++) {
            QuestOutline.Stage stage = stages.get(i);
            // The stage's words whole for now: wrapped below, once the page's width is known.
            list.add(new Row(Kind.STAGE, (i + 1) + "\t" + stageText(stage), null, null, List.of("stages", i), "stage:" + i,
                    stage.id(), true, "", false));
            for (QuestOutline.Attached item : stage.attached()) {
                addItem(list, item, stage.id(), edges, forward, key);
            }
        }
        list.add(Row.part(Kind.ADD, DevUi.str(stages.isEmpty() ? "window.add_first_stage" : "window.add_stage"), List.of("stages"), "stages"));

        if (!outline.during().isEmpty()) {
            list.add(Row.heading(DevUi.str("window.during")));
            outline.during().forEach(item -> addItem(list, item, null, edges, forward, key));
        }

        // When it is done: the reward, what runs after it, the quests it leads to.
        list.add(Row.heading(DevUi.str("window.after")));
        String reward = json.has("rewards") ? FormStory.questSummary("rewards", questSchema(), json.get("rewards")) : null;
        list.add(reward != null && !reward.equals("—")
                ? Row.part(Kind.PART, DevUi.str("window.reward", reward), List.of("rewards"), "rewards")
                : Row.part(Kind.ADD, DevUi.str("window.add_reward"), List.of("rewards"), "rewards"));
        outline.after().stream().filter(item -> !item.key().type().equals(ClientDevStore.TYPE_QUEST))
                .forEach(item -> addItem(list, item, null, edges, forward, key));
        next.forEach(quest -> list.add(questRow(quest, "→ ", DevUi.str("window.next_quest"))));
        // Always there, also under quests it leads to already: a story branches.
        list.add(Row.action(Kind.ADD, DevUi.str("window.add_next"), ADD_NEXT));
        pageWidth = naturalWidth(list, font);
        return wrapStages(list, font, pageWidth - 2 * PAD - INDENT - PLUS - 4);
    }

    /**
     * As wide as its widest line wants (its name, the words after it, the title above), within {@link #MIN_W} and
     * {@link #MAX_W}; a stage's words wrap to it, a problem's are cut.
     */
    private int naturalWidth(List<Row> list, Font font) {
        int widest = PAD + 18 + font.width(title) + 28;
        for (Row row : list) {
            if (row.kind() == Kind.STAGE || row.kind() == Kind.PROBLEM) {
                continue;
            }
            int x = PAD + (row.kind() == Kind.ITEM || row.kind() == Kind.QUEST ? INDENT : row.kind() == Kind.RUNS ? 2 * INDENT : 0)
                    + (row.icon() != null ? 11 : 0);
            widest = Math.max(widest, x + font.width(row.text()) + (row.note().isEmpty() ? 0 : font.width(row.note()) + 16) + PAD);
        }
        return Mth.clamp(widest, MIN_W, MAX_W);
    }

    /** Each stage's words on three lines at most, the last cut with "…" when they run on. */
    private static List<Row> wrapStages(List<Row> list, Font font, int width) {
        List<Row> out = new ArrayList<>();
        for (Row row : list) {
            if (row.kind() != Kind.STAGE) {
                out.add(row);
                continue;
            }
            int tab = row.text().indexOf('\t');
            String number = row.text().substring(0, tab);
            List<FormattedCharSequence> lines = font.split(Component.literal(row.text().substring(tab + 1)), width);
            if (lines.isEmpty()) {
                out.add(new Row(Kind.STAGE, number + "\t", null, null, row.part(), row.focus(), row.stage(), true, "", false));
                continue;
            }
            for (int l = 0; l < Math.min(3, lines.size()); l++) {
                String text = plain(lines.get(l));
                if (l == 2 && lines.size() > 3) {
                    text = font.plainSubstrByWidth(text, width - font.width("…")) + "…";
                }
                out.add(new Row(Kind.STAGE, (l == 0 ? number : "") + "\t" + text, null, null, row.part(), row.focus(), row.stage(), l == 0, "", false));
            }
        }
        return List.copyOf(out);
    }

    private static void addProblems(List<Row> list, NodeKey quest, QuestOutline.Outline outline) {
        Set<NodeKey> checked = new LinkedHashSet<>();
        checked.add(quest);
        outline.starts().stream().filter(node -> !node.type().equals(ClientDevStore.TYPE_QUEST)).forEach(checked::add);
        for (QuestOutline.Stage stage : outline.stages()) {
            stage.attached().stream().map(QuestOutline.Attached::key).filter(node -> !node.type().equals(ClientDevStore.TYPE_QUEST)).forEach(checked::add);
        }
        outline.during().stream().map(QuestOutline.Attached::key).filter(node -> !node.type().equals(ClientDevStore.TYPE_QUEST)).forEach(checked::add);
        outline.after().stream().map(QuestOutline.Attached::key).filter(node -> !node.type().equals(ClientDevStore.TYPE_QUEST)).forEach(checked::add);
        record Found(NodeKey node, String text, boolean error) {}
        List<Found> found = new ArrayList<>();
        for (NodeKey node : checked) {
            String needle = node.type() + " " + node.id() + ":";
            for (String raw : ClientDevStore.issuesFor(node.type(), node.id())) {
                boolean error = !raw.startsWith("[WARNING]");
                int at = raw.indexOf(needle);
                String message = at >= 0 ? raw.substring(at + needle.length()).trim() : raw.replaceFirst("^\\[(ERROR|WARNING)]\\s*", "").trim();
                String label = node.equals(quest) ? "⚠ " + message : "⚠ " + StoryCards.title(node) + ": " + message;
                found.add(new Found(node, label, error));
            }
        }
        int shown = Math.min(2, found.size());
        for (int i = 0; i < shown; i++) {
            Found item = found.get(i);
            list.add(new Row(Kind.PROBLEM, item.text(), item.node(), null, null, "problem:" + i, null, false, "", item.error()));
        }
        if (found.size() > shown) {
            list.add(new Row(Kind.PROBLEM, "⚠ " + DevUi.str("library.more", found.size() - shown), null, null, null, "problems", null, false, "", true));
        }
    }

    private static Schemas.Node questSchema() {
        Schemas.Node node = Schemas.definition(ClientDevStore.TYPE_QUEST);
        return node != null ? node : new Schemas.Node(new JsonObject(), "", null);
    }

    private static Row questRow(NodeKey quest, String arrow, String note) {
        String raw = ClientDevStore.getJson(quest.type(), quest.id());
        JsonObject json = ClientDevStore.parseObject(raw);
        return new Row(Kind.QUEST, arrow + StoryCards.displayTitle(quest, json), quest, StoryCards.icon(quest, json), null, "node:" + quest,
                null, false, raw == null ? DevUi.str("window.missing") : note, raw == null);
    }

    /**
     * A node's line; under a story event's, a line for each node it runs (a scene it plays, a dialogue it starts, a
     * document it gives, another quest it sets), so what happens there is seen without opening the event. Not this
     * quest, and not what the event waits for. One level only: a line opens its node, which shows the rest.
     */
    private static void addItem(List<Row> list, QuestOutline.Attached item, @Nullable String stage, List<Edge> edges,
                                Map<NodeKey, List<NodeKey>> forward, NodeKey quest) {
        list.add(itemRow(item, stage));
        NodeKey event = item.key();
        if (!event.type().equals(ClientDevStore.TYPE_EVENT)) {
            return;
        }
        List<NodeKey> runs = forward.getOrDefault(event, List.of());
        Set<NodeKey> shown = new HashSet<>();
        for (Edge edge : edges) {
            NodeKey node = edge.to();
            if (edge.from().equals(event) && runs.contains(node) && !node.equals(quest) && shown.add(node)) {
                String raw = ClientDevStore.getJson(node.type(), node.id());
                JsonObject json = ClientDevStore.parseObject(raw);
                String phrase = StoryView.linkPhrase(edge.label(), true);
                String note = raw == null ? DevUi.str("window.missing")
                        : phrase.isEmpty() ? "" : Character.toLowerCase(phrase.charAt(0)) + phrase.substring(1);
                list.add(new Row(Kind.RUNS, StoryCards.displayTitle(node, json), node, StoryCards.icon(node, json), null, "node:" + node, null, false,
                        note, raw == null));
            }
        }
    }

    private static Row itemRow(QuestOutline.Attached item, @Nullable String stage) {
        NodeKey key = item.key();
        String raw = ClientDevStore.getJson(key.type(), key.id());
        JsonObject json = ClientDevStore.parseObject(raw);
        String relation = "storybound.dev.window.rel." + item.relation();
        String note = raw == null ? DevUi.str("window.missing") : Language.getInstance().has(relation) ? Language.getInstance().getOrDefault(relation) : "";
        Kind kind = key.type().equals(ClientDevStore.TYPE_QUEST) ? Kind.QUEST : Kind.ITEM;
        return new Row(kind, StoryCards.displayTitle(key, json), key, StoryCards.icon(key, json), null, "node:" + key, stage, false, note, raw == null);
    }

    /** A stage in words: its log line, else its first objective, else its id. */
    static String stageText(QuestOutline.Stage stage) {
        String log = translated(stage.log());
        if (!log.isEmpty()) {
            return log;
        }
        for (QuestOutline.Objective objective : stage.objectives()) {
            String text = translated(objective.text());
            if (!text.isEmpty()) {
                return text;
            }
        }
        return stage.id().isBlank() ? "" : DevUi.humanize(stage.id());
    }

    static String triggerName(JsonObject trigger) {
        String type = trigger.get("type") instanceof com.google.gson.JsonPrimitive name ? name.getAsString() : "";
        String key = "storybound.dev.type.trigger." + type.substring(type.indexOf(':') + 1);
        return Language.getInstance().has(key) ? Language.getInstance().getOrDefault(key) : type;
    }

    static String plain(FormattedCharSequence line) {
        StringBuilder out = new StringBuilder();
        line.accept((index, style, codePoint) -> {
            out.appendCodePoint(codePoint);
            return true;
        });
        return net.minecraft.util.StringUtil.stripColor(out.toString());
    }

    private static String translated(String key) {
        return ClientDevStore.resolveText(key);
    }

    // --- layout: in the middle of the map, as a quest book's window, as tall as its lines (the map's height at most)

    private int width(DevModeScreen screen) {
        return Math.max(160, Math.min(pageWidth, screen.canvasRight() - view.canvasLeft() - 16));
    }

    private int left(DevModeScreen screen) {
        return view.canvasLeft() + (screen.canvasRight() - view.canvasLeft() - width(screen)) / 2;
    }

    private int height(DevModeScreen screen) {
        int room = screen.height - DevUi.TOP_BAR_H - 16;
        return Math.min(room, HEADER + rows.size() * LINE + 4 + FOOTER);
    }

    private int top(DevModeScreen screen) {
        return DevUi.TOP_BAR_H + (screen.height - DevUi.TOP_BAR_H - height(screen)) / 2;
    }

    private int bodyTop(DevModeScreen screen) {
        return top(screen) + HEADER;
    }

    /** Where the page's lines stop, above the footer. */
    private int bodyBottom(DevModeScreen screen) {
        return top(screen) + height(screen) - FOOTER;
    }

    /** The "+" of a stage's line: its left edge. */
    private int plusX(DevModeScreen screen) {
        return left(screen) + width(screen) - PAD - PLUS;
    }

    private boolean onClose(DevModeScreen screen, double mouseX, double mouseY) {
        return DevUi.inside(mouseX, mouseY, left(screen) + width(screen) - 20, top(screen) + 5, 16, 14);
    }

    private boolean onHeader(DevModeScreen screen, double mouseX, double mouseY) {
        return DevUi.inside(mouseX, mouseY, left(screen), top(screen), width(screen) - 22, HEADER - 3);
    }

    boolean holds(DevModeScreen screen, double mouseX, double mouseY) {
        return DevUi.inside(mouseX, mouseY, left(screen), top(screen), width(screen), height(screen));
    }

    // --- drawing

    void render(DevModeScreen screen, GuiGraphics graphics, int mouseX, int mouseY) {
        Font font = screen.font();
        int left = left(screen);
        int top = top(screen);
        int w = width(screen);
        int h = height(screen);
        boolean idle = !screen.menuOpen() && !screen.modalOpen();
        graphics.pose().pushPose();
        graphics.pose().translate(0, 0, DEPTH);
        // The map dims behind the page as a quest book's does (its shade); the inspector beside it stays as it is.
        graphics.fill(view.canvasLeft(), DevUi.TOP_BAR_H, screen.canvasRight(), screen.height, DIM);
        DevUi.window(graphics, left, top, w, h);

        // The header: the top bar's dark band over a bronze line, the quest's icon and name in gold on it; a click on
        // it is the quest itself (its own form on the right), its name light gold under the mouse or while its form
        // is open. ✕ in gold on the band.
        boolean headerHover = idle && onHeader(screen, mouseX, mouseY);
        DevUi.header(graphics, left, top, w, HEADER - 1);
        graphics.pose().pushPose();
        graphics.pose().translate(0, 0, -140);
        graphics.renderItem(icon, left + PAD - 2, top + 3);
        graphics.pose().popPose();
        int titleColor = focus.equals(QUEST) || headerHover ? StoryCards.GOLD_LIGHT : DevUi.ACCENT;
        screen.drawCut(graphics, title, left + PAD + 18, top + 7, w - PAD - 18 - 28, titleColor);
        boolean closeHover = idle && onClose(screen, mouseX, mouseY);
        graphics.drawString(font, "✕", left + w - 15, top + 7, closeHover ? StoryCards.GOLD_GLINT : DevUi.ACCENT, false);

        int bodyTop = bodyTop(screen);
        int bodyBottom = bodyBottom(screen);
        bar.place(glide, left + w - ScrollBar.WIDTH - 1, bodyTop, bodyBottom, bodyBottom - bodyTop, rows.size() * LINE + 4);
        glide.tick();
        boolean inBody = idle && !ScrollBar.holding() && DevUi.inside(mouseX, mouseY, left, bodyTop, w, bodyBottom - bodyTop);
        int hovered = inBody ? (int) ((mouseY - bodyTop + glide.shown()) / LINE) : -1;
        String hoveredFocus = hovered >= 0 && hovered < rows.size() && rows.get(hovered).clickable() ? rows.get(hovered).focus() : null;
        Component plusTip = null;
        // The lines move by the glide, a screen pixel at a time: whole pixels in the rows' places, the rest a shift;
        // cut at the page's edges.
        float offset = glide.onScreen();
        int whole = (int) Math.floor(offset);
        graphics.enableScissor(left, bodyTop - 1, left + w, bodyBottom);
        graphics.pose().pushPose();
        graphics.pose().translate(0, whole - offset, 0);
        for (int i = Math.max(0, (whole - 1) / LINE); i < rows.size(); i++) {
            Row row = rows.get(i);
            int y = bodyTop + i * LINE - whole;
            if (y - 1 >= bodyBottom) {
                break;
            }
            boolean seenWhole = y >= bodyTop && y + LINE <= bodyBottom;
            int x = left + PAD;
            // What belongs to a stage, and what runs during or after, sits under its heading's words.
            if (row.kind() == Kind.ITEM || row.kind() == Kind.QUEST) {
                x += INDENT;
            } else if (row.kind() == Kind.RUNS) {
                x += 2 * INDENT;
            }
            boolean lit = !row.focus().isEmpty() && row.focus().equals(focus);
            boolean hover = hoveredFocus != null && row.focus().equals(hoveredFocus);
            if (lit || hover) {
                graphics.fill(left + 2, y - 1, left + w - 2, y + LINE - 1, lit ? DevUi.ROW_SELECTED : DevUi.ROW_HOVER);
            }
            if (row.kind() == Kind.STAGE && row.stagePlus()) {
                boolean onPlus = i == hovered && mouseX >= plusX(screen);
                int px = plusX(screen);
                // A small plate, as the buttons, square and odd-sided, the "+" drawn in its exact middle (the font's
                // glyph sits a pixel high in any box).
                int py = y - 1;
                DevUi.plate(graphics, px, py, PLUS, PLUS, true, onPlus);
                int cross = onPlus ? DevUi.WARN : DevUi.LABEL;
                int mid = PLUS / 2;
                graphics.fill(px + mid - 2, py + mid, px + mid + 3, py + mid + 1, cross);
                graphics.fill(px + mid, py + mid - 2, px + mid + 1, py + mid + 3, cross);
                if (onPlus) {
                    plusTip = DevUi.text("window.plus.tooltip");
                }
            }
            if (row.icon() != null) {
                graphics.pose().pushPose();
                graphics.pose().translate(x, y + 1, -140);
                graphics.pose().scale(0.5f, 0.5f, 1);
                graphics.renderItem(row.icon(), 0, 0);
                graphics.pose().popPose();
                x += 11;
            }
            int color = switch (row.kind()) {
                case HEADING -> DevUi.ACCENT;
                case PROBLEM -> row.missing() ? DevUi.ERROR : DevUi.WARN;
                case STAGE -> lit || hover ? DevUi.TEXT : DevUi.LABEL;
                case ADD -> lit || hover ? DevUi.ACCENT : DevUi.MUTED;
                default -> row.missing() ? DevUi.BAD : lit || hover ? DevUi.TEXT : DevUi.LABEL;
            };
            String text = row.text();
            int tab = text.indexOf('\t');
            if (tab >= 0) {
                graphics.drawString(font, text.substring(0, tab), x, y + 1, StoryCards.GOLD, false);
                x += INDENT;
                text = text.substring(tab + 1);
            }
            int right = left + w - PAD - (row.kind() == Kind.STAGE ? PLUS + 4 : 0);
            int noteW = row.note().isEmpty() ? 0 : font.width(row.note()) + 6;
            screen.drawCut(graphics, text, x, y + 1, right - x - noteW, color, seenWhole);
            if (noteW > 0) {
                graphics.drawString(font, row.note(), right - noteW + 6, y + 1, row.missing() ? DevUi.BAD : DevUi.MUTED, false);
            }
        }
        graphics.pose().popPose();
        graphics.disableScissor();
        DevUi.scrollBar(graphics, bar);

        // The footer: what a click does, once, in plain words.
        int footerTop = top + h - FOOTER;
        DevUi.horizontal(graphics, left + PAD, left + w - PAD, footerTop + 1, DevUi.PANEL_EDGE);
        int y = footerTop + 6;
        for (FormattedCharSequence line : font.split(DevUi.text("window.footer"), w - 2 * PAD)) {
            graphics.drawString(font, line, left + PAD, y, DevUi.HINT, false);
            y += 10;
        }
        if (plusTip != null) {
            graphics.renderTooltip(font, font.split(plusTip, 220), mouseX, mouseY);
        }
        graphics.pose().popPose();
    }

    // --- input

    boolean mouseClicked(DevModeScreen screen, double mouseX, double mouseY, int button) {
        if (quest == null) {
            return false;
        }
        if (onClose(screen, mouseX, mouseY)) {
            return escape(screen);
        }
        if (onHeader(screen, mouseX, mouseY)) {
            if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                showPart(screen, QUEST, List.of());
            }
            return true;
        }
        int bodyTop = bodyTop(screen);
        if (mouseY < bodyTop || mouseY >= bodyBottom(screen)) {
            return true;
        }
        int index = (int) ((mouseY - bodyTop + glide.shown()) / LINE);
        if (index < 0 || index >= rows.size()) {
            return true;
        }
        Row row = rows.get(index);
        if (row.kind() == Kind.STAGE && row.stage() != null && ((row.stagePlus() && mouseX >= plusX(screen)) || button == GLFW.GLFW_MOUSE_BUTTON_RIGHT)) {
            screen.openMenu((int) mouseX, (int) mouseY, stageMenu(screen, quest, row.stage()));
            return true;
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT && row.node() != null && !row.missing()) {
            List<MenuItem> items = itemMenu(screen, quest, row);
            if (!items.isEmpty()) {
                screen.openMenu((int) mouseX, (int) mouseY, items);
            }
            return true;
        }
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT || !row.clickable()) {
            return true;
        }
        if (row.kind() == Kind.PROBLEM) {
            if (row.node() == null) {
                screen.openProblems();
            } else if (row.node().equals(quest)) {
                showPart(screen, QUEST, List.of());
            } else {
                focus = "node:" + row.node();
                view.showAside(screen, row.node());
            }
            return true;
        }
        if (row.focus().equals(ADD_START)) {
            screen.openMenu((int) mouseX, (int) mouseY, startMenu(screen, quest));
            return true;
        }
        if (row.focus().equals(ADD_NEXT)) {
            StoryView.grow(screen, nextMenu(screen, quest), mouseX, mouseY);
            return true;
        }
        if (row.part() != null) {
            showPart(screen, row.focus(), row.part());
            return true;
        }
        if (row.missing()) {
            screen.status(DevUi.text("quest.missing", row.node().id().toString()), DevUi.BAD);
            return true;
        }
        if (row.node().type().equals(ClientDevStore.TYPE_QUEST)) {
            // Another quest: its own page.
            view.select(screen, row.node());
            open(row.node());
            screen.rebuild();
            return true;
        }
        long now = System.currentTimeMillis();
        boolean twice = row.node().equals(lastClicked) && now - lastClickTime < StoryView.DOUBLE_CLICK_MS;
        lastClicked = row.node();
        lastClickTime = now;
        if (twice && openEditor(screen, row.node())) {
            lastClicked = null;
            return true;
        }
        focus = row.focus();
        view.showAside(screen, row.node());
        return true;
    }

    /** Opens a node's own full editor when it has one (dialogue graph or scene camera). */
    private static boolean openEditor(DevModeScreen screen, NodeKey node) {
        if (node.type().equals(ClientDevStore.TYPE_DIALOGUE)) {
            screen.openDialogue(node.id());
            return true;
        }
        if (node.type().equals(ClientDevStore.TYPE_SCENE)) {
            screen.openSceneCamera(node.id());
            return true;
        }
        return false;
    }

    /** Right-click menu on an attached row: open its dedicated editor, or detach it from this stage / quest link. */
    private List<MenuItem> itemMenu(DevModeScreen screen, NodeKey quest, Row row) {
        NodeKey node = row.node();
        if (node == null) {
            return List.of();
        }
        List<MenuItem> items = new ArrayList<>();
        if (node.type().equals(ClientDevStore.TYPE_DIALOGUE)) {
            items.add(MenuItem.of(Component.literal("⤢ ").append(DevUi.text("menu.open_dialogue")), () -> screen.openDialogue(node.id())));
        } else if (node.type().equals(ClientDevStore.TYPE_SCENE)) {
            items.add(MenuItem.of(Component.literal("🎥 ").append(DevUi.text("scene.camera")), () -> screen.openSceneCamera(node.id())));
            items.add(MenuItem.of(Component.literal("▶ ").append(DevUi.text("scene.watch")), () -> screen.watchScene(node.id())));
        }
        if (row.kind() == Kind.ITEM && row.stage() != null && canDetach(quest, row.stage(), node)) {
            String stage = row.stage();
            items.add(MenuItem.danger(Component.literal("✕ ").append(DevUi.text("window.remove_from_stage")), () -> detach(screen, quest, stage, node)));
        } else if (row.kind() == Kind.QUEST) {
            boolean previous = row.text().startsWith("← ");
            NodeKey from = previous ? node : quest;
            NodeKey to = previous ? quest : node;
            // Only a link one quest writes about the other: a quest that follows through a dialogue (its giver's
            // "gives the quest") or a condition is unlinked where that is written, so it is not offered here.
            if (!StoryEdits.unlink(ClientDevStore.parseObject(ClientDevStore.getJson(from.type(), from.id())), to)) {
                return items;
            }
            items.add(MenuItem.danger(Component.literal("✕ ").append(DevUi.text("window.unlink_quest")), () -> {
                view.unlinkFrom(screen, from, to);
                refresh();
                screen.rebuild();
            }));
        }
        return items;
    }

    /** Options for "+ How does the player get this quest?": an NPC giver, an automatic trigger, or a previous quest. */
    private List<MenuItem> startMenu(DevModeScreen screen, NodeKey quest) {
        List<MenuItem> items = new ArrayList<>();
        items.add(MenuItem.of(Component.literal("🧑 ").append(DevUi.text("window.start_npc")), () -> pickGiver(screen, quest.id())));
        items.add(MenuItem.of(Component.literal("⚡ ").append(DevUi.text("window.start_trigger")), () -> showPart(screen, "start", List.of("start"))));
        if (ClientDevStore.byType(ClientDevStore.TYPE_QUEST).size() > 1) {
            items.add(MenuItem.of(Component.literal("📜 ").append(DevUi.text("window.start_after_quest")), () -> pickPreviousQuest(screen, quest)));
        }
        return items;
    }

    private void pickGiver(DevModeScreen screen, ResourceLocation questId) {
        List<Catalog.Entry> entries = new ArrayList<>();
        ClientDevStore.byType(ClientDevStore.TYPE_NPC).forEach((id, raw) -> {
            NodeKey node = new NodeKey(ClientDevStore.TYPE_NPC, id);
            entries.add(new Catalog.Entry(id.toString(), StoryCards.title(node), StoryCards.icon(node, ClientDevStore.parseObject(raw))));
        });
        if (entries.isEmpty()) {
            view.assignGiver(screen, questId, null);
            return;
        }
        entries.sort(Comparator.comparing(Catalog.Entry::label));
        entries.add(0, new Catalog.Entry(NEW_NPC, DevUi.str("window.start_new_npc"), new ItemStack(Items.VILLAGER_SPAWN_EGG)));
        screen.catalog().openList(DevUi.text("window.start_npc"), entries, (kind, entry) -> {
            if (NEW_NPC.equals(entry.id())) {
                view.assignGiver(screen, questId, null);
                return;
            }
            ResourceLocation id = ResourceLocation.tryParse(entry.id());
            if (id != null) {
                view.assignGiver(screen, questId, new NodeKey(ClientDevStore.TYPE_NPC, id));
            }
        });
    }

    /**
     * Options for "+ Quest after this one": a new quest of each kind, in the free place to its right on the map and
     * linked, its own page opened; or an existing quest, linked.
     */
    private List<MenuItem> nextMenu(DevModeScreen screen, NodeKey quest) {
        List<MenuItem> items = new ArrayList<>(view.growItems(screen, quest, null, () -> {
            if (view.selected != null && !view.selected.equals(quest)) {
                open(view.selected);
            }
        }));
        if (ClientDevStore.byType(ClientDevStore.TYPE_QUEST).size() > 1) {
            items.add(MenuItem.of(Component.literal("📜 ").append(DevUi.text("window.next_existing")), () -> pickNextQuest(screen, quest)));
        }
        return items;
    }

    private void pickNextQuest(DevModeScreen screen, NodeKey quest) {
        List<Catalog.Entry> entries = new ArrayList<>();
        ClientDevStore.byType(ClientDevStore.TYPE_QUEST).forEach((id, raw) -> {
            if (!id.equals(quest.id())) {
                NodeKey node = new NodeKey(ClientDevStore.TYPE_QUEST, id);
                entries.add(new Catalog.Entry(id.toString(), StoryCards.title(node), StoryCards.icon(node, ClientDevStore.parseObject(raw))));
            }
        });
        entries.sort(Comparator.comparing(Catalog.Entry::label));
        screen.catalog().openList(DevUi.text("window.next_existing"), entries, (kind, entry) -> {
            ResourceLocation id = ResourceLocation.tryParse(entry.id());
            if (id != null && view.link(screen, quest, new NodeKey(ClientDevStore.TYPE_QUEST, id))) {
                refresh();
            }
            screen.rebuild();
        });
    }

    private void pickPreviousQuest(DevModeScreen screen, NodeKey quest) {
        List<Catalog.Entry> entries = new ArrayList<>();
        ClientDevStore.byType(ClientDevStore.TYPE_QUEST).forEach((id, raw) -> {
            if (!id.equals(quest.id())) {
                NodeKey node = new NodeKey(ClientDevStore.TYPE_QUEST, id);
                entries.add(new Catalog.Entry(id.toString(), StoryCards.title(node), StoryCards.icon(node, ClientDevStore.parseObject(raw))));
            }
        });
        entries.sort(Comparator.comparing(Catalog.Entry::label));
        screen.catalog().openList(DevUi.text("window.start_after_quest"), entries, (kind, entry) -> {
            ResourceLocation id = ResourceLocation.tryParse(entry.id());
            if (id != null && view.link(screen, new NodeKey(ClientDevStore.TYPE_QUEST, id), quest)) {
                refresh();
            }
            screen.rebuild();
        });
    }

    private static boolean canDetach(NodeKey quest, String stage, NodeKey node) {
        ResourceLocation type = node.type();
        if (type.equals(ClientDevStore.TYPE_EVENT)) {
            return StageEdits.waitsForStage(ClientDevStore.parseObject(ClientDevStore.getJson(type, node.id())), quest.id(), stage);
        }
        JsonObject questJson = ClientDevStore.parseObject(ClientDevStore.getJson(quest.type(), quest.id()));
        if (type.equals(ClientDevStore.TYPE_DIALOGUE)) {
            return StageEdits.hasOnEnter(questJson, stage, "start_dialogue", "dialogue", node.id());
        }
        if (type.equals(ClientDevStore.TYPE_SCENE)) {
            return StageEdits.hasOnEnter(questJson, stage, "play_scene", "scene", node.id());
        }
        if (type.equals(ClientDevStore.TYPE_WAYPOINT)) {
            return StageEdits.hasWaypoint(questJson, stage, node.id());
        }
        return false;
    }

    private void detach(DevModeScreen screen, NodeKey quest, String stage, NodeKey node) {
        ResourceLocation type = node.type();
        NodeKey owner = type.equals(ClientDevStore.TYPE_EVENT) ? node : quest;
        Predicate<JsonObject> change;
        if (type.equals(ClientDevStore.TYPE_EVENT)) {
            change = json -> StageEdits.leaveStage(json, quest.id(), stage);
        } else if (type.equals(ClientDevStore.TYPE_DIALOGUE)) {
            change = json -> StageEdits.removeOnEnter(json, stage, "start_dialogue", "dialogue", node.id());
        } else if (type.equals(ClientDevStore.TYPE_SCENE)) {
            change = json -> StageEdits.removeOnEnter(json, stage, "play_scene", "scene", node.id());
        } else {
            change = json -> StageEdits.removeWaypoint(json, stage, node.id());
        }
        String name = StoryCards.title(node);
        if (view.editDefinition(screen, owner, change, DevUi.str("history.stage_remove", name))) {
            refresh();
            if (node.equals(view.selected)) {
                showPart(screen, QUEST, List.of());
            } else {
                screen.rebuild();
            }
            screen.status(DevUi.text("window.removed", name, stage), DevUi.WARN);
        }
    }

    /** The quest's own form on the right, opened on that part (its first page for none); the line stays lit. */
    private void showPart(DevModeScreen screen, String line, List<Object> part) {
        if (quest == null) {
            return;
        }
        focus = line;
        if (!quest.equals(view.selected)) {
            view.select(screen, quest);
        }
        screen.showInspector();
        view.inspector.openPart(quest, part);
        screen.rebuild();
    }

    void scroll(double amount) {
        glide.by(-amount * 2 * LINE);
    }

    /** ESC, ✕ or a click on the map beside it: closed, and nothing else; the quest stays selected, its form beside the map. */
    boolean escape(DevModeScreen screen) {
        close();
        screen.rebuild();
        return true;
    }

    // --- putting things on a stage

    private record Put(String icon, String newLabel, String pickLabel, Template template, ResourceLocation type) {}

    private static final List<Put> PUTS = List.of(
            new Put("⚡", "window.new_event", "window.pick_event", Template.EVENT, ClientDevStore.TYPE_EVENT),
            new Put("💬", "window.new_dialogue", "window.pick_dialogue", Template.DIALOGUE_SCREEN, ClientDevStore.TYPE_DIALOGUE),
            new Put("🎬", "window.new_scene", "window.pick_scene", Template.SCENE, ClientDevStore.TYPE_SCENE),
            new Put("📍", "window.new_waypoint", "window.pick_waypoint", Template.WAYPOINT, ClientDevStore.TYPE_WAYPOINT));

    private List<MenuItem> stageMenu(DevModeScreen screen, NodeKey quest, String stage) {
        List<MenuItem> items = new ArrayList<>();
        for (Put put : PUTS) {
            items.add(MenuItem.of(Component.literal(put.icon() + " ").append(DevUi.text(put.newLabel())), () -> putNew(screen, quest, stage, put)));
        }
        for (Put put : PUTS) {
            if (!ClientDevStore.byType(put.type()).isEmpty()) {
                items.add(MenuItem.of(Component.literal(put.icon() + " ").append(DevUi.text(put.pickLabel())), () -> pick(screen, quest, stage, put)));
            }
        }
        return items;
    }

    /** A new node of the kind, put on the stage; the page stays, the new node's form on the right (a dialogue: its graph). */
    private void putNew(DevModeScreen screen, NodeKey quest, String stage, Put put) {
        NodeKey created = view.create(screen, put.template());
        if (created == null) {
            screen.rebuild();
            return;
        }
        attach(screen, quest, stage, created);
        refresh();
        focus = "node:" + created;
        if (created.type().equals(ClientDevStore.TYPE_DIALOGUE)) {
            screen.openDialogue(created.id());
            return;
        }
        screen.showInspector();
        screen.rebuild();
    }

    /** An existing node of the kind, from a list, put on the stage; the page stays. */
    private void pick(DevModeScreen screen, NodeKey quest, String stage, Put put) {
        List<Catalog.Entry> entries = new ArrayList<>();
        ClientDevStore.byType(put.type()).forEach((id, raw) -> {
            NodeKey node = new NodeKey(put.type(), id);
            entries.add(new Catalog.Entry(id.toString(), StoryCards.title(node), StoryCards.icon(node, ClientDevStore.parseObject(raw))));
        });
        entries.sort(Comparator.comparing(Catalog.Entry::label));
        screen.catalog().openList(DevUi.text(put.pickLabel()), entries, (kind, entry) -> {
            ResourceLocation id = ResourceLocation.tryParse(entry.id());
            if (id != null) {
                attach(screen, quest, stage, new NodeKey(put.type(), id));
                refresh();
            }
            screen.rebuild();
        });
    }

    /** Writes the node onto the stage: an event waits for it, a dialogue or a scene runs at its start, a marker shows. */
    private void attach(DevModeScreen screen, NodeKey quest, String stage, NodeKey node) {
        ResourceLocation type = node.type();
        NodeKey owner = type.equals(ClientDevStore.TYPE_EVENT) ? node : quest;
        Predicate<JsonObject> change;
        if (type.equals(ClientDevStore.TYPE_EVENT)) {
            change = json -> StageEdits.waitForStage(json, quest.id(), stage);
        } else if (type.equals(ClientDevStore.TYPE_DIALOGUE)) {
            change = json -> StageEdits.runOnEnter(json, stage, "start_dialogue", "dialogue", node.id());
        } else if (type.equals(ClientDevStore.TYPE_SCENE)) {
            change = json -> StageEdits.runOnEnter(json, stage, "play_scene", "scene", node.id());
        } else {
            change = json -> StageEdits.showWaypoint(json, stage, node.id());
        }
        String name = StoryCards.title(node);
        if (view.editDefinition(screen, owner, change, DevUi.str("history.stage_put", name))) {
            screen.status(DevUi.text("window.put", name, stage), DevUi.OK);
        } else {
            screen.status(DevUi.text("window.already", name), DevUi.WARN);
        }
    }
}
