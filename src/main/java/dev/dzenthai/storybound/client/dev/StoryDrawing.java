package dev.dzenthai.storybound.client.dev;

import dev.dzenthai.storybound.core.state.QuestProgress;
import dev.dzenthai.storybound.core.story.StoryLinks.NodeKey;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.util.FormattedCharSequence;

/**
 * The story editor's drawing ({@link StoryView}): the widgets, the canvas, its nodes and arrows, the
 * players' progress on it.
 * <p>
 * One layer of the story editor, split by topic, each seeing the ones below it; the rest of the editor uses StoryView:
 * StoryCards &larr; StoryChapters &larr; StoryEditing &larr; StoryDrawing &larr; StoryView.
 */
abstract class StoryDrawing extends StoryEditing {
    /** Off, then each online player, then off again. */
    private void nextProgressPlayer(DevModeScreen screen) {
        List<String> names = new ArrayList<>();
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != null) {
            names.add(minecraft.player.getGameProfile().getName());
        }
        if (minecraft.getConnection() != null) {
            minecraft.getConnection().getOnlinePlayers().stream().map(info -> info.getProfile().getName()).sorted()
                    .filter(name -> !names.contains(name)).forEach(names::add);
        }
        int at = progressOf == null ? -1 : names.indexOf(progressOf);
        progressOf = at + 1 < names.size() ? names.get(at + 1) : null;
        if (progressOf != null) {
            DevRequests.requestProgress(progressOf);
        }
        progressTicks = 0;
        screen.rebuild();
    }

    @Override
    void tick(DevModeScreen screen) {
        if (progressOf != null && tab == Tab.STORY && ++progressTicks % PROGRESS_REFRESH == 0) {
            DevRequests.requestProgress(progressOf);
        }
    }

    /** Whether the progress layer shows a quest the player does not know yet: drawn dim. */
    private boolean unknownToPlayer(Card card) {
        String player = progressOf;
        return player != null && card.key().type().equals(ClientDevStore.TYPE_QUEST) && ClientDevStore.hasProgress(player)
                && ClientDevStore.progress(player, card.key().id()) == null;
    }

    /** A quest's mark on the progress layer, above its shape: its state and stage. */
    private void renderProgress(GuiGraphics graphics, Font font, Card card) {
        String player = progressOf;
        if (player == null || !card.key().type().equals(ClientDevStore.TYPE_QUEST) || !ClientDevStore.hasProgress(player)) {
            return;
        }
        QuestProgress progress = ClientDevStore.progress(player, card.key().id());
        if (progress == null) {
            return;
        }
        String mark = switch (progress.status()) {
            case COMPLETED -> "✔";
            case FAILED -> "✘";
            case ACTIVE -> "▶ " + progress.stage().orElse("");
        };
        int color = switch (progress.status()) {
            case COMPLETED -> DevUi.GOOD;
            case FAILED -> DevUi.ERROR;
            case ACTIVE -> DevUi.ACCENT;
        };
        String shown = font.plainSubstrByWidth(mark, TITLE_W - 6);
        int width = font.width(shown) + 6;
        int x = card.cx() - width / 2;
        int y = card.cy() - card.look().radius() - 13;
        graphics.fill(x, y, x + width, y + 10, color);
        graphics.drawString(font, shown, x + 3, y + 1, DevUi.DARK_TEXT, false);
    }

    @Override
    void addWidgets(DevModeScreen screen) {
        // The progress and the problems are the top bar's (topLeft, topRight); its middle switches the workspace.
        workspaceSwitch(screen);
        if (library.isOpen()) {
            library.addWidgets(screen);
        }
        if (inspectorVisible(screen)) {
            inspector.addWidgets(screen);
        }
    }

    /** A place to work in, in the middle of the top bar: the map of quests, the library, and (debugging) every link. */
    private enum Workspace { STORY, ALL_LINKS, LIBRARY }

    private Workspace workspace() {
        return library.isOpen() ? Workspace.LIBRARY : tab == Tab.ALL ? Workspace.ALL_LINKS : Workspace.STORY;
    }

    /** The width the switch takes in the top bar's middle (the stories' button keeps out of it). */
    static int switchWidth(net.minecraft.client.gui.Font font) {
        return Math.max(DevButton.oddWidth(font, DevUi.text("workspace.story")), DevButton.oddWidth(font, DevUi.text("finder.search")));
    }

    /**
     * One button in the middle of the top bar, named after where it leads: "📚 Library" on the map, "📜 Story" in the
     * library. When debugging, a second one beside it switches the map and every link.
     */
    private void workspaceSwitch(DevModeScreen screen) {
        Workspace other = workspace() == Workspace.LIBRARY ? Workspace.STORY : Workspace.LIBRARY;
        Component label = DevUi.text(other == Workspace.STORY ? "workspace.story" : "finder.search");
        int w = DevButton.oddWidth(screen.font(), label);
        int x = (screen.width - w) / 2;
        screen.add(Button.builder(label, b -> openWorkspace(screen, other))
                .tooltip(Tooltip.create(DevUi.text(other == Workspace.STORY ? "workspace.story.tooltip" : "top.search.tooltip"))).bounds(x, 3, w, 19).build());
        if (allLinksShown() && !library.isOpen()) {
            Workspace map = tab == Tab.ALL ? Workspace.STORY : Workspace.ALL_LINKS;
            Component links = DevUi.text(map == Workspace.STORY ? "workspace.story" : "canvas.show_all_links");
            screen.add(Button.builder(links, b -> openWorkspace(screen, map)).tooltip(Tooltip.create(DevUi.text("canvas.all_links.tooltip")))
                    .bounds(x + w + 2, 3, DevButton.oddWidth(screen.font(), links), 19).build());
        }
    }

    private void openWorkspace(DevModeScreen screen, Workspace next) {
        if (next == workspace()) {
            return;
        }
        saveEdits(screen);
        if (next == Workspace.LIBRARY) {
            library.open(screen, false);
            return;
        }
        library.close();
        Tab target = next == Workspace.ALL_LINKS ? Tab.ALL : Tab.STORY;
        if (tab != target) {
            openTab(screen, target);
        } else {
            screen.rebuild();
        }
    }

    /** After the stories' button, on the map: whose progress it shows. A quest is made on the map itself. */
    @Override
    List<DevModeScreen.TopButton> topLeft(DevModeScreen screen) {
        List<DevModeScreen.TopButton> buttons = new ArrayList<>();
        if (tab == Tab.STORY && !library.isOpen()) {
            Component who = progressOf == null ? Component.literal("👤") : Component.literal("👤 " + progressOf);
            buttons.add(new DevModeScreen.TopButton(who, DevUi.text("progress.tooltip"), () -> nextProgressPlayer(screen)));
        }
        return buttons;
    }

    /**
     * An empty chapter's first quest, not made yet: a faded quest with a "+" on the origin, where the axes cross and
     * the compass rose is (under it), so the story starts in the middle of the map.
     */
    private static final Look FIRST_QUEST = new Look(NodeShapes.Shape.DIAMOND, 15);

    boolean onFirstQuest(double worldX, double worldY) {
        return NodeShapes.contains(FIRST_QUEST.shape(), FIRST_QUEST.radius(), worldX - 0.5, worldY - 0.5);
    }

    /** A quest not made yet: faded, a large "+" in it, lit under the mouse with its words under it; centred on 0, 0. */
    private void drawFirstQuest(GuiGraphics graphics, Font font, boolean lit) {
        int x = 0;
        int y = 0;
        drawNode(graphics, font, FIRST_QUEST, ItemStack.EMPTY, x, y, DevUi.str("map.first_quest"), TITLE_W, false, false, lit, !lit, false, false);
        graphics.pose().pushPose();
        graphics.pose().translate(x + 0.5f, y + 0.5f, 0);
        graphics.pose().scale(2, 2, 1);
        graphics.drawString(font, "+", -font.width("+") / 2 + 1, -4, lit ? GOLD_LIGHT : OCHRE, false);
        graphics.pose().popPose();
    }

    /** Between the language and the settings: restrictions, loot tables, and the story's problems. */
    @Override
    List<DevModeScreen.TopButton> topRight(DevModeScreen screen) {
        int problems = ClientDevStore.issues().size();
        boolean errors = ClientDevStore.issues().stream().anyMatch(line -> line.startsWith("[ERROR]"));
        Component label = problems == 0 ? Component.literal("✔") : Component.literal("⚠ " + problems)
                .withColor(errors ? DevUi.ERROR : DevUi.WARN);
        return List.of(
                new DevModeScreen.TopButton(Component.literal("🔒"), DevUi.text("world.restrictions.tab.tooltip"),
                        screen::openRestrictions),
                new DevModeScreen.TopButton(Component.literal("📦"), DevUi.text("world.loot.tab.tooltip"),
                        screen::openLoot),
                new DevModeScreen.TopButton(label, DevUi.text(problems == 0 ? "top.problems_none.tooltip" : "top.problems.tooltip"),
                        screen::openProblems));
    }

    @Override
    void render(DevModeScreen screen, GuiGraphics graphics, int mouseX, int mouseY) {
        if (library.isOpen()) {
            library.render(screen, graphics, mouseX, mouseY);
            if (inspectorVisible(screen)) {
                inspector.render(screen, graphics);
            }
            return;
        }
        if (tab == Tab.STORY) {
            panel.hover(screen, mouseX, mouseY, dragging != null || linkingFrom != null || boxSelecting);
        }
        renderCanvas(screen, graphics, mouseX, mouseY);
        if (tab == Tab.STORY && questWindow.isOpen()) {
            questWindow.render(screen, graphics, mouseX, mouseY);
        }
        if (inspectorVisible(screen)) {
            inspector.render(screen, graphics);
        }
        if (tab == Tab.STORY) {
            panel.render(screen, graphics, mouseX, mouseY);
        }
    }

    /**
     * The chapter strip, only on the map: every link is shown on the whole width.
     */
    boolean stripHolds(DevModeScreen screen, double mouseX, double mouseY) {
        return tab == Tab.STORY && !library.isOpen() && panel.holds(screen, mouseX, mouseY);
    }

    /** "On the map" from the search: a quest or a story event goes on the open chapter, in the middle of what is seen. */
    void putOnMap(DevModeScreen screen, NodeKey key) {
        if (tab != Tab.STORY) {
            openTab(screen, Tab.STORY);
        }
        dropOnCanvas(screen, key, (canvasLeft() + screen.canvasRight()) / 2.0, (DevUi.TOP_BAR_H + screen.height) / 2.0);
    }

    private void renderCanvas(DevModeScreen screen, GuiGraphics graphics, int mouseX, int mouseY) {
        Font font = screen.font();
        beginCanvas(screen, graphics, DevUi.GRID_LINE);
        Map<NodeKey, Card> byKey = new HashMap<>();
        for (Card card : cards) {
            byKey.put(card.key(), card);
        }
        double worldX = worldX(mouseX);
        double worldY = worldY(mouseY);
        boolean idle = onCanvas(screen, mouseX, mouseY) && dragging == null && linkingFrom == null && !boxSelecting && !screen.modalOpen() && !questWindow.isOpen() && !stripHolds(screen, mouseX, mouseY);
        // Hovering a node (or its port) lights its links and dims what is not linked with it.
        Card port = idle ? portAt(worldX, worldY) : null;
        Card focus = port != null ? port : idle ? cardAt(worldX, worldY) : null;
        Set<NodeKey> lit = new java.util.HashSet<>();
        if (focus != null) {
            lit.add(focus.key());
            for (Arrow arrow : arrows) {
                if (arrow.from().equals(focus.key())) {
                    lit.add(arrow.to());
                } else if (arrow.to().equals(focus.key())) {
                    lit.add(arrow.from());
                }
            }
        }
        List<Runnable> words = new ArrayList<>();
        for (Arrow arrow : arrows) {
            Card from = byKey.get(arrow.from());
            Card to = byKey.get(arrow.to());
            if (from != null && to != null) {
                boolean bright = focus != null ? arrow.from().equals(focus.key()) || arrow.to().equals(focus.key())
                        : selection.contains(arrow.from()) || selection.contains(arrow.to()) || arrow.from().equals(selected) || arrow.to().equals(selected);
                // On the map the quests' own chain is always there; a story event's links only while it or its partner
                // is hovered or selected, so many events do not tangle the map.
                boolean chain = arrow.from().type().equals(ClientDevStore.TYPE_QUEST) && arrow.to().type().equals(ClientDevStore.TYPE_QUEST);
                if (tab == Tab.STORY && !chain && !bright) {
                    continue;
                }
                // At rest only the quests' chain is a line one sees; the rest a trace, there when looked for.
                int color = bright ? GOLD_LIGHT : focus != null ? DevUi.blend(OCHRE_DARK, DevUi.BACKGROUND, 0.35f) : chain ? 0x8C775025 : 0x38775025;
                double[] a = from.towards(to.cx() + 0.5, to.cy() + 0.5, 4);
                double[] b = to.towards(from.cx() + 0.5, from.cy() + 0.5, 4);
                // Straight and quiet; their words only while lit.
                NodeShapes.link(graphics, a[0], a[1], b[0], b[1], color);
                String label = bright ? arrow.litLabel() : "";
                if (!label.isEmpty()) {
                    int mx = (int) Math.round((a[0] + b[0]) / 2);
                    int my = (int) Math.round((a[1] + b[1]) / 2) + 6;
                    words.add(() -> backedText(graphics, font, label, mx, my, GOLD_LIGHT));
                }
            }
        }
        Card source = linkingFrom != null ? byKey.get(linkingFrom) : null;
        if (source != null) {
            double[] a = source.towards(worldX, worldY, 4);
            NodeShapes.link(graphics, a[0], a[1], worldX, worldY, GOLD_LIGHT);
        }
        // A small node is named while it or a node linked with it is hovered or selected.
        Set<NodeKey> named = new java.util.HashSet<>(lit);
        for (Arrow arrow : arrows) {
            if (arrow.from().equals(selected) || selection.contains(arrow.from())) {
                named.add(arrow.to());
            } else if (arrow.to().equals(selected) || selection.contains(arrow.to())) {
                named.add(arrow.from());
            }
        }
        for (Card card : cards) {
            boolean primary = card.key().equals(selected);
            boolean multi = selection.contains(card.key());
            boolean hovered = focus != null && focus.key().equals(card.key());
            boolean dim = focus != null && !lit.contains(card.key()) || tab == Tab.STORY && unknownToPlayer(card);
            // On the map, show short titles at working zoom so quests are readable at a glance; hide when zoomed out.
            boolean titled = tab == Tab.STORY
                    ? zoom >= 0.75f || hovered || primary || multi
                    : !card.look().small() || primary || multi || named.contains(card.key());
            renderNode(graphics, font, card, primary, multi, hovered, dim, card.hasError(), titled);
            if (tab == Tab.STORY && !dim) {
                renderProgress(graphics, font, card);
            }
        }
        // The lit links' words over the nodes, so a node never hides them.
        words.forEach(Runnable::run);
        if (boxSelecting) {
            int x1 = (int) Math.min(boxStartX, boxEndX);
            int y1 = (int) Math.min(boxStartY, boxEndY);
            int x2 = (int) Math.max(boxStartX, boxEndX);
            int y2 = (int) Math.max(boxStartY, boxEndY);
            graphics.fill(x1, y1, x2, y2, 0x33E1B34D);
            DevUi.horizontal(graphics, x1, x2, y1, 0xFFE1B34D);
            DevUi.horizontal(graphics, x1, x2, y2, 0xFFE1B34D);
            DevUi.vertical(graphics, x1, y1, y2, 0xFFE1B34D);
            DevUi.vertical(graphics, x2, y1, y2, 0xFFE1B34D);
        }
        if (tab == Tab.STORY && cards.isEmpty()) {
            drawFirstQuest(graphics, font, idle && onFirstQuest(worldX, worldY));
        }
        endCanvas(graphics);
        if (tab == Tab.STORY && cards.isEmpty()) {
            emptyHint(screen, graphics, font);
        } else if (tab == Tab.STORY && !QuestWindow.everOpened()) {
            mapHint(screen, graphics, font);
        }
        if (port != null && grows(port.key())) {
            graphics.renderComponentTooltip(font, List.of(DevUi.text("map.port.link").copy().withColor(DevUi.TEXT),
                    DevUi.text("map.port.drop").copy().withColor(DevUi.TEXT)), mouseX, mouseY);
        } else if (focus != null) {
            graphics.renderComponentTooltip(font, nodeTooltip(focus), mouseX, mouseY);
        }
    }

    /**
     * A node: a dark shape in a thin bronze ring (a main quest's gold, red when it or one of its own nodes has a
     * problem), its gold icon, its title under it on a patch of the ground, so links pass under the words. Hovered: a
     * warm glow, the ring and the icon a step lighter, its link port. Selected: the shape gold, its icon dark. Dim
     * (another node hovered and this one not linked with it, or a quest the player does not know yet): ring, icon and
     * title faded.
     */
    private void renderNode(GuiGraphics graphics, Font font, Card card, boolean primary, boolean multi, boolean hovered, boolean dim,
                            boolean problem, boolean titled) {
        drawNode(graphics, font, card.look(), card.item(), card.cx(), card.cy(), titled ? card.title() : "", TITLE_W, primary, multi, hovered, dim,
                problem, card.missingTranslation());
        if (hovered || primary) {
            int px = card.rightX();
            graphics.fill(px - 3, card.cy() - 3, px + 4, card.cy() + 4, DevUi.DARK_TEXT);
            graphics.fill(px - 2, card.cy() - 2, px + 3, card.cy() + 3, GOLD_LIGHT);
        }
    }

    /**
     * A node as every canvas draws it (the story's, a quest's inside, a dialogue's): its shape centred on the pixel
     * {@code cx, cy}, dark, in a thin bronze ring (gold when selected or hovered, red when it or one of its own nodes
     * has a problem), its item in the middle, its title under it ({@code titleWidth} at most) on a patch of the ground.
     * Hovered: a warm glow and the shape lit over its item. Dim: the shape shaded over its item, its title faded.
     */
    static void drawNode(GuiGraphics graphics, Font font, Look look, ItemStack item, int cx, int cy, String title, int titleWidth,
                         boolean primary, boolean multi, boolean hovered, boolean dim, boolean problem, boolean missingTranslation) {
        int ringColor = problem ? DevUi.ERROR : primary ? GOLD_GLINT : hovered || multi ? GOLD_LIGHT : OCHRE;
        int glow = hovered ? 0x66E1B34D : 0;
        shape(graphics, look, cx, cy, () -> NodeShapes.draw(graphics, look.shape(), look.full(), 0, 0, glow, primary ? SELECTED_FILL : NODE_FILL, ringColor));
        graphics.pose().pushPose();
        // The item behind the canvas's own overlays and words (an item is drawn far in front otherwise).
        // As large as the shape grew: a whole number of times, so its pixels stay even at every zoom step.
        float itemScale = NodeShapes.SCALE * look.scale();
        graphics.pose().translate(cx + 0.5f, cy + 0.5f - NodeShapes.iconLift(look.shape(), look.radius()), -140);
        graphics.pose().scale(itemScale, itemScale, 1);
        graphics.renderItem(item, -8, -8);
        graphics.pose().popPose();
        if (hovered) {
            shape(graphics, look, cx, cy, () -> NodeShapes.overlay(graphics, look.shape(), look.full(), 0, 0, 0x30FFF4C4));
        } else if (dim) {
            shape(graphics, look, cx, cy, () -> NodeShapes.overlay(graphics, look.shape(), look.full(), 0, 0, 0x99140E0A));
        }
        if (missingTranslation) {
            int dot = cx + look.radius() - 2;
            graphics.fill(dot, cy - look.radius(), dot + 3, cy - look.radius() + 3, DevUi.WARN);
        }
        if (!title.isEmpty()) {
            String shown = font.plainSubstrByWidth(title, titleWidth);
            int titleColor = hovered || primary ? DevUi.TEXT : dim ? DevUi.blend(DevUi.LABEL, DevUi.BACKGROUND, 0.5f) : DevUi.LABEL;
            backedText(graphics, font, shown, cx, cy + look.radius() + 5, titleColor);
        }
    }

    /** Draws a node's shape (at 0, 0, full size) centred on the pixel {@code cx, cy}, a small node's at half size. */
    private static void shape(GuiGraphics graphics, Look look, int cx, int cy, Runnable draw) {
        float k = look.scale();
        graphics.pose().pushPose();
        graphics.pose().translate(cx + 0.5f - 0.5f * k, cy + 0.5f - 0.5f * k, 0);
        graphics.pose().scale(k, k, 1);
        draw.run();
        graphics.pose().popPose();
    }

    /** What an empty chapter (or an empty story) is for, at the canvas's top left. */
    private void emptyHint(DevModeScreen screen, GuiGraphics graphics, Font font) {
        int left = canvasLeft() + 16;
        int y = DevUi.TOP_BAR_H + 26;
        for (FormattedCharSequence line : font.split(DevUi.text(Chapters.quests().equals(storyChapter) ? "map.empty" : "map.empty_chapter"),
                screen.canvasRight() - left - 16)) {
            graphics.drawString(font, line, left, y, DevUi.HINT, false);
            y += 11;
        }
    }

    /** How the map is used, at the canvas's bottom: until a quest's window is first opened. */
    private void mapHint(DevModeScreen screen, GuiGraphics graphics, Font font) {
        int left = canvasLeft() + 16;
        List<FormattedCharSequence> lines = font.split(DevUi.text("map.hint"), screen.canvasRight() - left - 16);
        int y = screen.height - 10 - lines.size() * 11;
        for (FormattedCharSequence line : lines) {
            graphics.drawString(font, line, left, y, DevUi.HINT, false);
            y += 11;
        }
    }

    /** Words centred on {@code cx}, on a patch of the canvas's ground (lines under them stop at its edge). */
    static void backedText(GuiGraphics graphics, Font font, String text, int cx, int y, int color) {
        int w = font.width(text);
        int x = cx - w / 2 + 1;
        graphics.fill(x - 2, y - 2, x + w + 1, y + 9, DevUi.BACKGROUND);
        graphics.drawString(font, text, x, y, color, false);
    }

    /** What a hovered node is: its whole title, its kind, its id, its first problem. */
    private static List<Component> nodeTooltip(Card card) {
        List<Component> lines = new ArrayList<>();
        lines.add(Component.literal(card.title()).withColor(DevUi.TEXT));
        lines.add(Component.literal(card.badge()).withColor(card.color()));
        lines.add(Component.literal(card.key().id().toString()).withColor(DevUi.HINT));
        List<String> issues = ClientDevStore.issuesFor(card.key().type(), card.key().id());
        if (!issues.isEmpty()) {
            lines.add(Component.literal("⚠ " + issues.getFirst()).withColor(DevUi.ERROR));
        }
        return lines;
    }

    /**
     * A link in the inspector's words: what it is to the selected node, as seen from it ({@code outgoing}: the selected
     * node holds the link), else the link's own name.
     */
    static String linkPhrase(String kind, boolean outgoing) {
        String key = "storybound.dev.links.rel." + kind + (outgoing ? ".out" : ".in");
        return Language.getInstance().has(key) ? Component.translatable(key).getString() : edgeLabel(kind);
    }
}
