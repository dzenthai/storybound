package dev.dzenthai.storybound.client.dev;

import com.google.gson.JsonObject;
import dev.dzenthai.storybound.client.ScrollBar;
import dev.dzenthai.storybound.client.SmoothScroll;
import dev.dzenthai.storybound.client.dev.DevModeScreen.MenuItem;
import dev.dzenthai.storybound.core.story.StoryFlow;
import dev.dzenthai.storybound.core.story.StoryLinks.Edge;
import dev.dzenthai.storybound.core.story.StoryLinks.NodeKey;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * The story editor's library: a workspace beside the quest map (the top bar's middle switches between them, Ctrl+F
 * opens it at its search). Everything that is not a quest on the map is here, on shelves at the left: the characters
 * (NPCs and bosses, each with the dialogues and phrases it speaks under it), dialogues and phrases (with who speaks
 * them), the story events no quest has, markers, scenes, Codex entries, documents, scripts; "Everything" lists every
 * definition. The middle is the shelf's list, a window on the map's sky as a quest's page is, each line the node's own
 * icon and name, with a search and "+ New"; the right is the picked node's form, the same
 * inspector as on the map (its links say where the node is used). A click picks a line; twice opens the node's own
 * editor (a dialogue's graph, a scene's camera, a world rule's page, a quest's page on the map); a right click offers
 * what can be made from it. "+ New" makes a node of the shelf's kind and stays here, the new node picked.
 */
final class StoryLibrary {
    static final int SHELF_W = 150;
    private static final int SHELF_H = 15;
    /** A line: the node's own icon (an item, as on the map) and its name. */
    private static final int ROW_H = 20;
    /** The window's header: the shelf's sign, name and count. */
    private static final int HEADER = 22;
    /** The search and "+ New" under the header. */
    private static final int SEARCH_H = 24;
    private static final int FOOTER_H = 16;
    /** The list's window, as wide as a quest's page wants at most; narrower only when the screen is. */
    private static final int MIN_W = 260;
    private static final int MAX_W = 420;
    private static final int PAD = 6;

    /** A shelf: its sign, its name, the kinds it holds (made by its "+ New"). */
    enum Shelf {
        ALL("★", "library.shelf.all"),
        CAST("🧑", "library.shelf.cast"),
        DIALOGUES("💬", "library.shelf.dialogues"),
        LOOSE("⚡", "library.shelf.loose"),
        MARKERS("📍", "library.shelf.markers"),
        SCENES("🎬", "library.shelf.scenes"),
        CODEX("📚", "library.shelf.codex"),
        DOCUMENTS("📖", "library.shelf.documents"),
        SCRIPTS("⚙", "library.shelf.scripts");

        final String sign;
        final String label;

        Shelf(String sign, String label) {
            this.sign = sign;
            this.label = label;
        }

        List<ResourceLocation> kinds() {
            return switch (this) {
                case ALL -> StoryView.KINDS;
                case CAST -> List.of(ClientDevStore.TYPE_NPC, ClientDevStore.TYPE_BOSS);
                case DIALOGUES -> List.of(ClientDevStore.TYPE_DIALOGUE, ClientDevStore.TYPE_PHRASES);
                case LOOSE -> List.of(ClientDevStore.TYPE_EVENT);
                case MARKERS -> List.of(ClientDevStore.TYPE_WAYPOINT);
                case SCENES -> List.of(ClientDevStore.TYPE_SCENE);
                case CODEX -> List.of(ClientDevStore.TYPE_CODEX);
                case DOCUMENTS -> List.of(ClientDevStore.TYPE_DOCUMENT);
                case SCRIPTS -> List.of(ClientDevStore.TYPE_SCRIPT, ClientDevStore.TYPE_VANILLA_SCRIPT);
            };
        }
    }

    /**
     * A line of a shelf.
     *
     * @param depth 1 for what a character speaks, under it
     * @param note  at the line's end: where the node is used (a quest and its stage, who speaks it, what starts an
     *              event), else its kind on "Everything"; "not used"
     * @param icon  the node's own icon, as the map draws it
     */
    private record Row(NodeKey key, String title, int links, boolean hasError, int depth, String note, ItemStack icon) {}

    private final StoryView view;
    private boolean open;
    private Shelf shelf = Shelf.ALL;
    private String search = "";
    /** The list's scroll, in pixels, gliding; its bar can be taken. */
    private final SmoothScroll glide = new SmoothScroll();
    private final ScrollBar bar = new ScrollBar();
    private List<Row> rows = List.of();
    private final Map<Shelf, Integer> counts = new HashMap<>();
    private Map<NodeKey, Set<NodeKey>> usedBy = Map.of();
    private Map<NodeKey, Set<NodeKey>> uses = Map.of();
    private Set<NodeKey> loose = Set.of();
    /** Where each node stands in a quest, in words ("Voices of the Village · stage 2"): from the quests' pages. */
    private Map<NodeKey, String> places = Map.of();
    private long lastClickTime;
    private @Nullable NodeKey lastClicked;
    /** The search gets the keys at the next build (opened by Ctrl+F). */
    private boolean focusSearch;
    /** The node picked at the last build: a newly picked one is scrolled to once. */
    private @Nullable NodeKey seen;

    StoryLibrary(StoryView view) {
        this.view = view;
    }

    boolean isOpen() {
        return open;
    }

    /** The library instead of the map; the quest's page closes, the picked node stays picked. */
    void open(DevModeScreen screen, boolean atSearch) {
        view.saveEdits(screen);
        view.questWindow.close();
        open = true;
        focusSearch = atSearch;
        screen.rebuild();
    }

    void close() {
        open = false;
    }

    /** The node picked and shown in the list: on the shelf that has it (else "Everything"), the search cleared if it hides it. */
    void show(DevModeScreen screen, NodeKey key) {
        if (!shelf.kinds().contains(key.type())) {
            shelf = Shelf.ALL;
        }
        view.select(screen, key);
        rebuild();
        if (indexOf(key) < 0 && !search.isEmpty()) {
            search = "";
        }
        open = true;
        screen.rebuild();
    }

    private void rebuild() {
        List<Edge> edges = ClientDevStore.collectEdges();
        Map<NodeKey, Set<NodeKey>> incoming = new HashMap<>();
        Map<NodeKey, Set<NodeKey>> outgoing = new HashMap<>();
        for (Edge edge : edges) {
            if (!edge.from().equals(edge.to())) {
                outgoing.computeIfAbsent(edge.from(), key -> new LinkedHashSet<>()).add(edge.to());
                incoming.computeIfAbsent(edge.to(), key -> new LinkedHashSet<>()).add(edge.from());
            }
        }
        usedBy = incoming;
        uses = outgoing;
        loose = looseEvents(edges);
        places = places(edges);
        counts.clear();
        for (Shelf each : Shelf.values()) {
            counts.put(each, each == Shelf.LOOSE ? loose.size()
                    : each.kinds().stream().mapToInt(type -> ClientDevStore.byType(type).size()).sum());
        }
        filter();
    }

    /** The shelf's lines that match the search, from what {@link #rebuild} read (typing reads nothing again). */
    private void filter() {
        String needle = search.trim().toLowerCase(Locale.ROOT);
        List<Row> list = new ArrayList<>();
        for (ResourceLocation type : shelf.kinds()) {
            List<Row> ofType = new ArrayList<>();
            ClientDevStore.byType(type).forEach((id, raw) -> {
                NodeKey key = new NodeKey(type, id);
                if (shelf == Shelf.LOOSE && !loose.contains(key)) {
                    return;
                }
                Row row = row(key, 0);
                List<Row> spoken = shelf == Shelf.CAST ? spoken(key) : List.of();
                boolean matches = matches(row, needle);
                List<Row> shownSpoken = matches ? spoken : spoken.stream().filter(child -> matches(child, needle)).toList();
                if (matches || !shownSpoken.isEmpty()) {
                    ofType.add(row);
                    ofType.addAll(shownSpoken);
                }
            });
            if (shelf != Shelf.CAST) {
                ofType.sort((a, b) -> a.title().compareToIgnoreCase(b.title()));
            }
            list.addAll(ofType);
        }
        if (shelf == Shelf.CAST) {
            list = sortCast(list);
        }
        rows = list;
    }

    private int indexOf(NodeKey key) {
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).key().equals(key)) {
                return i;
            }
        }
        return -1;
    }

    private static boolean matches(Row row, String needle) {
        return needle.isEmpty() || row.title().toLowerCase(Locale.ROOT).contains(needle) || row.key().id().toString().contains(needle);
    }

    /** Characters by name, each with what it speaks under it, as built. */
    private static List<Row> sortCast(List<Row> list) {
        List<List<Row>> groups = new ArrayList<>();
        for (Row row : list) {
            if (row.depth() == 0 || groups.isEmpty()) {
                groups.add(new ArrayList<>());
            }
            groups.getLast().add(row);
        }
        groups.sort((a, b) -> a.getFirst().title().compareToIgnoreCase(b.getFirst().title()));
        List<Row> out = new ArrayList<>();
        groups.forEach(out::addAll);
        return out;
    }

    private Row row(NodeKey key, int depth) {
        JsonObject json = ClientDevStore.parseObject(ClientDevStore.getJson(key.type(), key.id()));
        String title = StoryView.displayTitle(key, json);
        int links = usedBy.getOrDefault(key, Set.of()).size() + uses.getOrDefault(key, Set.of()).size();
        ResourceLocation type = key.type();
        String place = places.getOrDefault(key, "");
        String note;
        if (links == 0) {
            note = DevUi.str("search.unused");
        } else if (depth == 0 && (type.equals(ClientDevStore.TYPE_NPC) || type.equals(ClientDevStore.TYPE_BOSS))) {
            // A character heads what it speaks; its line needs no words.
            note = "";
        } else if (type.equals(ClientDevStore.TYPE_DIALOGUE) || type.equals(ClientDevStore.TYPE_PHRASES)) {
            // Under its speaker the quest is enough; on the dialogues' shelf who speaks it too.
            String who = depth > 0 ? "" : speakers(key);
            note = who.isEmpty() || place.isEmpty() ? who + place : who + " · " + place;
            if (note.isEmpty() && type.equals(ClientDevStore.TYPE_PHRASES)) {
                note = StoryCards.badge(type, json);
            }
        } else if (!place.isEmpty()) {
            note = place;
        } else if (type.equals(ClientDevStore.TYPE_EVENT) && json.get("trigger") instanceof JsonObject trigger) {
            note = QuestWindow.triggerName(trigger);
        } else {
            note = shelf == Shelf.ALL ? DevUi.str("kind." + type.getPath()) : "";
        }
        return new Row(key, title, links, !ClientDevStore.issuesFor(key.type(), key.id()).isEmpty() || StoryView.scriptBroken(key), depth, note,
                StoryCards.icon(key, json));
    }

    /**
     * Where nodes stand in quests, as each quest's page lists them: how it is given, at a stage, while it runs, at its
     * end. A node in several places keeps the first and says how many more.
     */
    private static Map<NodeKey, String> places(List<Edge> edges) {
        Map<NodeKey, String> first = new HashMap<>();
        Map<NodeKey, Integer> more = new HashMap<>();
        java.util.function.BiConsumer<NodeKey, String> put = (node, words) -> {
            if (node.type().equals(ClientDevStore.TYPE_QUEST)) {
                return;
            }
            String had = first.putIfAbsent(node, words);
            if (had != null && !had.equals(words)) {
                more.merge(node, 1, Integer::sum);
            }
        };
        for (ResourceLocation id : ClientDevStore.byType(ClientDevStore.TYPE_QUEST).keySet()) {
            NodeKey quest = new NodeKey(ClientDevStore.TYPE_QUEST, id);
            String name = StoryCards.title(quest);
            QuestOutline.Outline outline = QuestOutline.of(quest, ClientDevStore::byType, edges);
            outline.starts().forEach(node -> put.accept(node, DevUi.str("library.where.start", name)));
            for (int i = 0; i < outline.stages().size(); i++) {
                String words = DevUi.str("library.where.stage", name, i + 1);
                outline.stages().get(i).attached().forEach(item -> put.accept(item.key(), words));
            }
            outline.during().forEach(item -> put.accept(item.key(), name));
            outline.after().forEach(item -> put.accept(item.key(), DevUi.str("library.where.after", name)));
        }
        Map<NodeKey, String> out = new HashMap<>(first);
        more.forEach((node, count) -> out.put(node, DevUi.str("library.where.more", first.get(node), count)));
        return out;
    }

    /** The dialogues and phrases a character speaks: what it links to of those kinds. */
    private List<Row> spoken(NodeKey character) {
        List<Row> out = new ArrayList<>();
        for (NodeKey node : uses.getOrDefault(character, Set.of())) {
            if ((node.type().equals(ClientDevStore.TYPE_DIALOGUE) || node.type().equals(ClientDevStore.TYPE_PHRASES))
                    && ClientDevStore.getJson(node.type(), node.id()) != null) {
                out.add(row(node, 1));
            }
        }
        out.sort((a, b) -> a.title().compareToIgnoreCase(b.title()));
        return out;
    }

    /** Who speaks a dialogue or phrases: the characters linking to it, by name ("Brann, Elder"); empty for none. */
    private String speakers(NodeKey node) {
        List<String> names = new ArrayList<>();
        for (NodeKey from : usedBy.getOrDefault(node, Set.of())) {
            if (from.type().equals(ClientDevStore.TYPE_NPC) || from.type().equals(ClientDevStore.TYPE_BOSS)) {
                names.add(StoryView.title(from));
            }
        }
        return String.join(", ", names);
    }

    /** The story events no quest is linked with or asked for in their trigger or conditions. */
    static Set<NodeKey> looseEvents(List<Edge> edges) {
        List<NodeKey> events = new ArrayList<>();
        Set<NodeKey> askers = new HashSet<>();
        Set<ResourceLocation> quests = ClientDevStore.byType(ClientDevStore.TYPE_QUEST).keySet();
        ClientDevStore.byType(ClientDevStore.TYPE_EVENT).forEach((id, raw) -> {
            NodeKey key = new NodeKey(ClientDevStore.TYPE_EVENT, id);
            events.add(key);
            if (QuestOutline.asksForQuest(ClientDevStore.parseObject(raw), quests)) {
                askers.add(key);
            }
        });
        return StoryFlow.unattached(edges, events, askers);
    }

    // --- layout: the shelves on the left, the list a window on the sky between them and the inspector, as a quest's
    // page stands on the map

    private static int top() {
        return DevUi.TOP_BAR_H;
    }

    private static int winWidth(DevModeScreen screen) {
        int room = screen.canvasRight() - SHELF_W;
        return Math.max(Math.min(MIN_W, room - 16), Math.min(MAX_W, room - 32));
    }

    private static int winLeft(DevModeScreen screen) {
        return SHELF_W + (screen.canvasRight() - SHELF_W - winWidth(screen)) / 2;
    }

    /** Under the top bar, where it stays from shelf to shelf (the search does not jump). */
    private static int winTop() {
        return top() + 10;
    }

    /** As tall as its lines (two for an empty shelf's words), at most down to the screen's bottom. */
    private int winHeight(DevModeScreen screen) {
        int lines = rows.isEmpty() ? 2 : rows.size();
        return Math.min(screen.height - 10 - winTop(), HEADER + SEARCH_H + lines * ROW_H + 4 + FOOTER_H);
    }

    private static int listLeft(DevModeScreen screen) {
        return winLeft(screen) + 2;
    }

    /** Short of the window's right edge by the scrollbar. */
    private static int listRight(DevModeScreen screen) {
        return winLeft(screen) + winWidth(screen) - 8;
    }

    private static int listTop() {
        return winTop() + HEADER + SEARCH_H;
    }

    /** Where the lines stop, above the footer. */
    private int listBottom(DevModeScreen screen) {
        return winTop() + winHeight(screen) - FOOTER_H - 4;
    }

    boolean holds(DevModeScreen screen, double mouseX, double mouseY) {
        return open && mouseY >= top() && mouseX < screen.canvasRight();
    }

    // --- widgets and drawing

    void addWidgets(DevModeScreen screen) {
        rebuild();
        NodeKey picked = view.selected;
        if (picked != null && !picked.equals(seen)) {
            // Newly picked (made here, or shown from elsewhere): a search that hides it is cleared, and it is scrolled to.
            if (indexOf(picked) < 0 && !search.isEmpty()) {
                search = "";
                rebuild();
            }
            int index = indexOf(picked);
            int view = listBottom(screen) - listTop();
            glide.setMax(rows.size() * ROW_H - view);
            if (index >= 0 && (index * ROW_H < glide.target() || (index + 1) * ROW_H > glide.target() + view)) {
                glide.to(index * ROW_H - (view - ROW_H) / 2.0);
            }
        }
        seen = picked;
        int top = winTop() + HEADER + 2;
        Component newLabel = DevUi.text("finder.new");
        int newW = screen.font().width(newLabel) + 12;
        int boxX = winLeft(screen) + PAD;
        int newX = winLeft(screen) + winWidth(screen) - PAD - newW;
        EditBox box = new EditBox(screen.font(), boxX, top, Math.max(40, newX - 4 - boxX), 16, DevUi.text("library.search"));
        box.setHint(DevUi.text("library.search"));
        box.setValue(search);
        box.setResponder(value -> {
            search = value;
            glide.reset();
            filter();
        });
        screen.add(box);
        if (focusSearch) {
            screen.focus(box);
            focusSearch = false;
        }
        screen.add(Button.builder(newLabel, b -> newOnShelf(screen, newX, top + 18)).bounds(newX, top, newW, 16).build());
    }

    /** "+ New": the shelf's one kind made at once, or its kinds to pick from; made here, picked, its form on the right. */
    private void newOnShelf(DevModeScreen screen, int x, int y) {
        List<MenuItem> items = view.templateMenu(screen, shelf == Shelf.ALL ? null : Set.copyOf(shelf.kinds()), false);
        if (items.size() == 1) {
            items.getFirst().action().run();
        } else {
            screen.openMenu(x, y, items);
        }
    }

    void render(DevModeScreen screen, GuiGraphics graphics, int mouseX, int mouseY) {
        Font font = screen.font();
        int top = top();
        int right = screen.canvasRight();
        // The sky the map stands on, so the library is the same desk; the shelves a strip as the chapters' is.
        view.drawSky(screen, graphics, 0, top, right, screen.height);
        graphics.fill(0, top, SHELF_W, screen.height, DevUi.PANEL);
        DevUi.vertical(graphics, SHELF_W, top, screen.height, DevUi.PANEL_EDGE);
        boolean busy = screen.menuOpen() || screen.modalOpen();
        renderShelves(screen, graphics, mouseX, mouseY, busy);

        // The list's window, framed as a quest's page.
        int winLeft = winLeft(screen);
        int winW = winWidth(screen);
        int winTop = winTop();
        int winBottom = winTop + winHeight(screen);
        graphics.fill(winLeft - 1, winTop - 1, winLeft + winW + 1, winBottom + 1, DevUi.PANEL_EDGE);
        graphics.fill(winLeft, winTop, winLeft + winW, winBottom, DevUi.PANEL);
        String sign = DevIcons.split(shelf.sign).icon();
        if (sign != null) {
            DevIcons.draw(graphics, sign, winLeft + PAD, winTop + 6, DevUi.ACCENT);
        }
        String count = String.valueOf(counts.getOrDefault(shelf, 0));
        int countW = font.width(count);
        int nameX = winLeft + PAD + DevIcons.SIZE + DevIcons.GAP;
        screen.drawCut(graphics, DevUi.str(shelf.label), nameX, winTop + 8, winLeft + winW - PAD - countW - 6 - nameX, DevUi.ACCENT);
        graphics.drawString(font, count, winLeft + winW - PAD - countW, winTop + 8, DevUi.MUTED, false);
        DevUi.horizontal(graphics, winLeft + PAD, winLeft + winW - PAD, winTop + HEADER - 2, DevUi.PANEL_EDGE);

        int listTop = listTop();
        int listLeft = listLeft(screen);
        int listRight = listRight(screen);
        int listBottom = listBottom(screen);
        bar.place(glide, listRight + 2, listTop, listBottom, listBottom - listTop, rows.size() * ROW_H);
        glide.tick();
        if (rows.isEmpty()) {
            int y = listTop + 4;
            for (var line : font.split(DevUi.text(search.isBlank() ? "library.empty_shelf" : "library.empty"), listRight - listLeft - 8)) {
                graphics.drawString(font, line, listLeft + 4, y, DevUi.MUTED, false);
                y += 11;
            }
        }
        // The lines move by the glide, a screen pixel at a time: whole pixels in the rows' places, the rest a shift;
        // cut at the list's edges.
        float offset = glide.onScreen();
        int whole = (int) Math.floor(offset);
        graphics.enableScissor(listLeft, listTop, listRight, listBottom);
        graphics.pose().pushPose();
        graphics.pose().translate(0, whole - offset, 0);
        boolean inList = mouseY >= listTop && mouseY < listBottom;
        for (int i = whole / ROW_H; i < rows.size(); i++) {
            int y = listTop + i * ROW_H - whole;
            if (y >= listBottom) {
                break;
            }
            boolean hover = !busy && inList && DevUi.inside(mouseX, mouseY, listLeft, y, listRight - listLeft, ROW_H);
            // Only a line seen whole says its whole words on hover (a cut one would answer for the search above it).
            boolean seenWhole = y >= listTop && y + ROW_H <= listBottom;
            Row row = rows.get(i);
            boolean chosen = row.key().equals(view.selected);
            if (chosen || hover) {
                graphics.fill(listLeft, y, listRight, y + ROW_H, chosen ? DevUi.ROW_SELECTED : DevUi.ROW_HOVER);
            }
            boolean unused = row.links() == 0;
            // A character on its shelf heads what it speaks under it: gold, as a form's section is.
            boolean heading = shelf == Shelf.CAST && row.depth() == 0;
            int color = row.hasError() ? DevUi.ERROR : unused ? DevUi.HINT : heading ? DevUi.ACCENT : DevUi.LABEL;
            int noteW = row.note().isEmpty() ? 0 : Math.min(font.width(row.note()), (listRight - listLeft) / 2);
            int textX = listLeft + 4 + row.depth() * 14;
            // The node's own icon, as on the map; behind the menus and tooltips drawn over the list.
            graphics.pose().pushPose();
            graphics.pose().translate(0, 0, -140);
            graphics.renderItem(row.icon(), textX, y + 2);
            graphics.pose().popPose();
            if (unused && !chosen) {
                // Not used: its icon faded as its name is.
                graphics.pose().pushPose();
                graphics.pose().translate(0, 0, 20);
                graphics.fill(textX, y + 2, textX + 16, y + 18, 0xA01B140F);
                graphics.pose().popPose();
            }
            textX += 16 + 5;
            screen.drawCut(graphics, row.title(), textX, y + 6, listRight - 10 - noteW - textX, chosen ? DevUi.TEXT : color, seenWhole);
            if (noteW > 0) {
                screen.drawCut(graphics, row.note(), listRight - 4 - noteW, y + 6, noteW, DevUi.MUTED, seenWhole);
            }
        }
        graphics.pose().popPose();
        graphics.disableScissor();
        DevUi.scrollBar(graphics, bar);
        // What a click does, once, in plain words, at the window's foot.
        DevUi.horizontal(graphics, winLeft + PAD, winLeft + winW - PAD, winBottom - FOOTER_H - 2, DevUi.PANEL_EDGE);
        screen.drawCut(graphics, DevUi.str("library.footer"), winLeft + PAD, winBottom - FOOTER_H + 3, winW - 2 * PAD, DevUi.HINT);
    }

    /** The shelves on the left, each with how many it holds; the open one lit. */
    private void renderShelves(DevModeScreen screen, GuiGraphics graphics, int mouseX, int mouseY, boolean busy) {
        Font font = screen.font();
        int x = 4;
        int w = SHELF_W - 8;
        int y = top() + 6;
        for (Shelf each : Shelf.values()) {
            boolean lit = each == shelf;
            boolean hover = !busy && DevUi.inside(mouseX, mouseY, x, y, w, SHELF_H);
            if (lit || hover) {
                graphics.fill(x, y, x + w, y + SHELF_H, lit ? DevUi.ROW_SELECTED : DevUi.ROW_HOVER);
            }
            int color = lit ? DevUi.ACCENT : hover ? DevUi.TEXT : DevUi.LABEL;
            String icon = DevIcons.split(each.sign).icon();
            if (icon != null) {
                DevIcons.draw(graphics, icon, x + 3, y + 2, color);
            }
            String count = String.valueOf(counts.getOrDefault(each, 0));
            int countW = font.width(count);
            screen.drawCut(graphics, DevUi.str(each.label), x + 3 + DevIcons.SIZE + DevIcons.GAP, y + 4, w - 10 - DevIcons.SIZE - countW - 6, color);
            graphics.drawString(font, count, x + w - 4 - countW, y + 4, DevUi.MUTED, false);
            y += SHELF_H;
        }
    }

    // --- input

    boolean mouseClicked(DevModeScreen screen, double mouseX, double mouseY, int button) {
        if (!holds(screen, mouseX, mouseY)) {
            return false;
        }
        if (mouseX < SHELF_W) {
            int index = (int) ((mouseY - top() - 6) / SHELF_H);
            if (mouseY >= top() + 6 && index >= 0 && index < Shelf.values().length) {
                shelf = Shelf.values()[index];
                glide.reset();
                screen.rebuild();
            }
            return true;
        }
        int listTop = listTop();
        if (mouseY < listTop || mouseY >= listBottom(screen) || mouseX < listLeft(screen) || mouseX >= listRight(screen)) {
            return true;
        }
        int index = (int) ((mouseY - listTop + glide.shown()) / ROW_H);
        if (index < 0 || index >= rows.size()) {
            return true;
        }
        NodeKey key = rows.get(index).key();
        if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            view.select(screen, key);
            screen.rebuild();
            screen.openMenu((int) mouseX, (int) mouseY, menu(screen, key));
            return true;
        }
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            return true;
        }
        long now = System.currentTimeMillis();
        boolean twice = key.equals(lastClicked) && now - lastClickTime < StoryView.DOUBLE_CLICK_MS;
        lastClicked = twice ? null : key;
        lastClickTime = now;
        if (twice && openEditor(screen, key)) {
            return true;
        }
        if (!key.equals(view.selected)) {
            view.select(screen, key);
        }
        screen.showInspector();
        screen.rebuild();
        return true;
    }

    /** Whether the node has an editor of its own beyond its form (or a page, for a quest). */
    private static boolean hasEditor(NodeKey key) {
        ResourceLocation type = key.type();
        return type.equals(ClientDevStore.TYPE_DIALOGUE) || type.equals(ClientDevStore.TYPE_SCENE) || type.equals(ClientDevStore.TYPE_WORLD_RULE)
                || type.equals(ClientDevStore.TYPE_QUEST);
    }

    /** Opens the node's own editor: a dialogue's graph, a scene's camera, a world rule's page, a quest's page on the map. */
    private boolean openEditor(DevModeScreen screen, NodeKey key) {
        ResourceLocation type = key.type();
        if (type.equals(ClientDevStore.TYPE_DIALOGUE)) {
            screen.openDialogue(key.id());
        } else if (type.equals(ClientDevStore.TYPE_SCENE)) {
            screen.openSceneCamera(key.id());
        } else if (type.equals(ClientDevStore.TYPE_WORLD_RULE)) {
            screen.openWorld(key.id());
        } else if (type.equals(ClientDevStore.TYPE_QUEST)) {
            close();
            view.revealAnywhere(screen, key);
            view.questWindow.open(key);
            screen.rebuild();
        } else {
            return false;
        }
        return true;
    }

    private List<MenuItem> menu(DevModeScreen screen, NodeKey key) {
        List<MenuItem> items = new ArrayList<>();
        String path = key.id().getPath();
        if (hasEditor(key)) {
            items.add(MenuItem.of(Component.literal("⤢ ").append(DevUi.text("library.open")), () -> openEditor(screen, key)));
        }
        if (StoryView.spine(key)) {
            items.add(MenuItem.of(Component.literal("📌 ").append(DevUi.text("finder.to_map")), () -> {
                close();
                view.putOnMap(screen, key);
                screen.rebuild();
            }));
        }
        if (key.type().equals(ClientDevStore.TYPE_QUEST)) {
            items.add(MenuItem.of(Component.literal("🔎 ").append(DevUi.text("menu.inside_quest")), () -> screen.openQuest(key.id())));
        }
        if (StoryView.allLinksShown()) {
            items.add(MenuItem.of(Component.literal("🕸 ").append(DevUi.text("menu.show_links")), () -> {
                close();
                view.reveal(screen, StoryView.Tab.ALL, key);
            }));
        }
        // What can be made from it: made here, the new node picked.
        items.addAll(view.linkItems(screen, key));
        items.add(MenuItem.of(Component.literal("📋 ").append(DevUi.text("menu.duplicate", path)), () -> view.duplicateFromList(screen, key)));
        items.add(MenuItem.danger(Component.literal("🗑 ").append(DevUi.text("menu.delete", path)), () -> {
            view.select(screen, key);
            view.deleteSelected(screen);
            screen.rebuild();
        }));
        return items;
    }

    /** The wheel: two lines a notch, gliding. */
    void scroll(double amount) {
        glide.by(-amount * 2 * ROW_H);
    }
}
