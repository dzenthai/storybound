package dev.dzenthai.storybound.client.dev;

import com.google.gson.JsonObject;
import dev.dzenthai.storybound.client.dev.DevModeScreen.MenuItem;
import dev.dzenthai.storybound.client.dev.NodeTemplates.Template;
import dev.dzenthai.storybound.core.story.StoryFlow;
import dev.dzenthai.storybound.core.story.StoryLinks.NodeKey;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * The story editor: one workspace: the left strip ({@link StoryPanel}: the numbered chapters), the canvas, and the
 * selected definition's inspector on the right ({@link StoryInspector}). The canvas is a quest book, as in FTB Quests:
 * the quests of the open chapter as icons, a line from each to the quests it leads to ({@link StoryFlow}). A click on a
 * quest opens its page over the map ({@link QuestWindow}); everything that is not a quest is inside a quest or in the
 * library, a workspace of its own beside the map ({@link StoryLibrary}, switched to in the top bar's middle). Hovering
 * a quest lights its lines and dims the rest. "Show all links"
 * ({@link Tab#ALL}, a debugging view) shows every definition as a card with every link as an arrow. On both, Shift
 * selects several cards; dragging from a card's port to another card writes the link into the first one's JSON
 * ({@link StoryEdits#link}).
 * <p>
 * One layer of the story editor, split by topic, each seeing the ones below it; the rest of the editor uses StoryView:
 * StoryCards &larr; StoryChapters &larr; StoryEditing &larr; StoryDrawing &larr; StoryView.
 */
final class StoryView extends StoryDrawing {
    /**
     * Escape: the quest's page; the selection (and its inspector); then the library back to the map; then nothing, and
     * the editor closes. "All links" is a way of showing the map, not a level inside it: it stays for the next opening.
     */
    @Override
    boolean escape(DevModeScreen screen) {
        if (questWindow.isOpen()) {
            return questWindow.escape(screen);
        }
        if (selected != null || !selection.isEmpty()) {
            select(screen, null);
            screen.rebuild();
            return true;
        }
        if (library.isOpen()) {
            library.close();
            screen.rebuild();
            return true;
        }
        return false;
    }

    @Override
    boolean mouseClicked(DevModeScreen screen, double mouseX, double mouseY, int button) {
        if (library.isOpen()) {
            return library.mouseClicked(screen, mouseX, mouseY, button);
        }
        if (stripHolds(screen, mouseX, mouseY)) {
            // Another chapter: the quest's page closes, the quest stays selected.
            questWindow.close();
            return clickLeftPanel(screen, mouseX, mouseY, button);
        }
        if (!onCanvas(screen, mouseX, mouseY)) {
            return false;
        }
        if (questWindow.isOpen()) {
            // A quest's page is open: its lines, or a click on the map beside it closes it and does nothing else.
            return questWindow.holds(screen, mouseX, mouseY) ? questWindow.mouseClicked(screen, mouseX, mouseY, button) : questWindow.escape(screen);
        }
        double worldX = worldX(mouseX);
        double worldY = worldY(mouseY);
        if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            // A node is placed by its corner: so it is made centred where the canvas was clicked.
            menuWorldX = (int) Math.round(worldX) - NODE_W / 2;
            menuWorldY = (int) Math.round(worldY) - NODE_H / 2;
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
        if (tab == Tab.STORY && cards.isEmpty() && onFirstQuest(worldX, worldY)) {
            // An empty chapter's "+": the first quest where it stands, centred on the origin.
            menuWorldX = -NODE_W / 2;
            menuWorldY = -NODE_H / 2;
            List<MenuItem> items = templateMenu(screen, Set.of(ClientDevStore.TYPE_QUEST), true);
            if (items.size() == 1) {
                items.getFirst().action().run();
            } else {
                screen.openMenu((int) mouseX, (int) mouseY, items);
            }
            return true;
        }
        for (int i = cards.size() - 1; i >= 0; i--) {
            Card card = cards.get(i);
            if (card.onPort(worldX, worldY)) {
                linkingFrom = card.key();
                return true;
            }
            if (card.holds(worldX, worldY)) {
                clickCard(screen, card, worldX, worldY);
                return true;
            }
        }
        if (Screen.hasShiftDown()) {
            boxSelecting = true;
            boxStartX = boxEndX = worldX;
            boxStartY = boxEndY = worldY;
            return true;
        }
        long now = System.currentTimeMillis();
        if (tab == Tab.STORY && now - emptyClickTime < DOUBLE_CLICK_MS && Math.abs(mouseX - emptyClickX) < 4 && Math.abs(mouseY - emptyClickY) < 4) {
            // A double click on an empty place: a quest there, centred where it was clicked; after the selected quest.
            emptyClickTime = 0;
            int[] at = {(int) Math.round(worldX) - NODE_W / 2, (int) Math.round(worldY) - NODE_H / 2};
            NodeKey after = selected != null && selection.size() <= 1 && selected.type().equals(ClientDevStore.TYPE_QUEST) ? selected : null;
            if (after != null) {
                grow(screen, growItems(screen, after, at, () -> { }), mouseX, mouseY);
            } else {
                menuWorldX = at[0];
                menuWorldY = at[1];
                grow(screen, templateMenu(screen, Set.of(ClientDevStore.TYPE_QUEST), true), mouseX, mouseY);
            }
            return true;
        }
        emptyClickTime = now;
        emptyClickX = mouseX;
        emptyClickY = mouseY;
        if (selection.size() > 1) {
            selection.clear();
            if (selected != null) {
                selection.add(selected);
            }
            screen.rebuild();
        }
        startPan(mouseX, mouseY);
        return true;
    }

    private boolean clickLeftPanel(DevModeScreen screen, double mouseX, double mouseY, int button) {
        return panel.mouseClicked(screen, mouseX, mouseY, button);
    }

    private void clickCard(DevModeScreen screen, Card card, double worldX, double worldY) {
        NodeKey key = card.key();
        long now = System.currentTimeMillis();
        if (key.equals(lastClicked) && now - lastClickTime < DOUBLE_CLICK_MS && key.type().equals(ClientDevStore.TYPE_DIALOGUE)) {
            lastClicked = null;
            screen.openDialogue(key.id());
            return;
        }
        if (key.equals(lastClicked) && now - lastClickTime < DOUBLE_CLICK_MS && key.type().equals(ClientDevStore.TYPE_QUEST)) {
            lastClicked = null;
            screen.openQuest(key.id());
            return;
        }
        lastClickTime = now;
        lastClicked = key;
        screen.showInspector();
        if (Screen.hasShiftDown()) {
            if (selection.remove(key)) {
                selectFromSet(screen, key.equals(selected) ? (selection.isEmpty() ? null : selection.iterator().next()) : selected);
            } else {
                selection.add(key);
                selectFromSet(screen, key);
            }
            screen.rebuild();
            return;
        }
        if (!selection.contains(key)) {
            select(screen, key);
        } else if (!key.equals(selected)) {
            selectFromSet(screen, key);
        }
        dragging = key;
        dragOffsetX = worldX - card.x();
        dragOffsetY = worldY - card.y();
        dragStart.clear();
        for (NodeKey moved : selection) {
            int[] pos = positions.get(moved);
            if (pos != null) {
                dragStart.put(moved, pos.clone());
            }
        }
        screen.rebuild();
    }

    List<MenuItem> menu(DevModeScreen screen, @Nullable Card clicked) {
        List<MenuItem> items = new ArrayList<>();
        if (selection.size() > 1) {
            items.add(MenuItem.danger(Component.literal("🗑 ").append(DevUi.text("menu.delete_selected", selection.size())), () -> deleteSelection(screen)));
            items.add(MenuItem.of(Component.literal("✕ ").append(DevUi.text("menu.clear_selection")), () -> {
                select(screen, null);
                screen.rebuild();
            }));
            return items;
        }
        if (clicked == null) {
            // The map makes its own nodes, quests; what they use is made from a quest's menu or the search's "+".
            return templateMenu(screen, tab == Tab.STORY ? Set.of(ClientDevStore.TYPE_QUEST) : null, true);
        }
        NodeKey target = clicked.key();
        select(screen, target);
        screen.rebuild();
        String path = target.id().getPath();
        items.add(MenuItem.danger(Component.literal("🗑 ").append(DevUi.text("menu.delete", path)), () -> deleteSelection(screen)));
        items.add(MenuItem.of(Component.literal("📋 ").append(DevUi.text("menu.duplicate", path)), () -> duplicate(screen, target)));
        if (tab == Tab.STORY) {
            if (allLinksShown()) {
                items.add(MenuItem.of(Component.literal("🕸 ").append(DevUi.text("menu.show_links")), () -> reveal(screen, Tab.ALL, target)));
            }
            if (!Chapters.hidden(storyChapter)) {
                ResourceLocation open = storyChapter;
                items.add(MenuItem.of(Component.literal("📤 ").append(DevUi.text("menu.out_of_chapter")), () -> setInChapter(screen, open, target, false)));
            }
            for (Map.Entry<ResourceLocation, JsonObject> entry : Chapters.sorted()) {
                if (!entry.getKey().equals(storyChapter) && !Chapters.positions(entry.getValue()).containsKey(target)) {
                    ResourceLocation id = entry.getKey();
                    items.add(MenuItem.of(Component.literal("📁 ").append(DevUi.text("menu.to_chapter", chapterName(id))),
                            () -> setInChapter(screen, id, target, true)));
                }
            }
        } else if (target.type().equals(ClientDevStore.TYPE_QUEST)) {
            items.add(MenuItem.of(Component.literal("📜 ").append(DevUi.text("menu.show_on_map")), () -> reveal(screen, Tab.STORY, target)));
            items.add(MenuItem.of(Component.literal("🔎 ").append(DevUi.text("menu.inside_quest")), () -> screen.openQuest(target.id())));
        }
        if (target.type().equals(ClientDevStore.TYPE_DIALOGUE)) {
            items.add(MenuItem.of(Component.literal("⤢ ").append(DevUi.text("menu.open_dialogue")), () -> screen.openDialogue(target.id())));
        }
        items.addAll(linkItems(screen, target));
        return items;
    }

    /**
     * What can be made linked with the node, by its kind: an NPC's dialogues, what a scene plays before or after, the
     * quest after a quest. In its menu on a canvas and in the search's, so what is not on the map can be grown too.
     */
    List<MenuItem> linkItems(DevModeScreen screen, NodeKey target) {
        List<MenuItem> items = new ArrayList<>();
        ResourceLocation type = target.type();
        if (type.equals(ClientDevStore.TYPE_NPC)) {
            items.add(linked(screen, target, "💬", "menu.link.dialogue", Template.DIALOGUE_SCREEN, false));
            items.add(linked(screen, target, "💭", "menu.link.bubble", Template.DIALOGUE_BUBBLE, false));
            items.add(MenuItem.of(Component.literal("🗨 ").append(DevUi.text("menu.link.click_phrases")), () -> {
                createClickPhrases(screen, target);
                screen.rebuild();
            }));
            items.add(linked(screen, target, "🗨", "menu.link.phrases", Template.PHRASES, false));
        } else if (type.equals(ClientDevStore.TYPE_DIALOGUE)) {
            items.add(linked(screen, target, "📜", "menu.link.quest_main", Template.QUEST_MAIN, false));
            items.add(linked(screen, target, "🗡", "menu.link.quest_side", Template.QUEST_SIDE, false));
            items.add(linked(screen, target, "📖", "menu.link.give_document", Template.DOCUMENT, false));
            items.add(linked(screen, target, "🧑", "menu.link.new_npc", Template.NPC, true));
            items.add(linked(screen, target, "📄", "menu.link.runs_vanilla_script", Template.VANILLA_SCRIPT, false));
            items.add(linked(screen, target, "🎬", "menu.link.plays_scene", Template.SCENE, false));
            if (ClientDevStore.kubejs()) {
                items.add(linked(screen, target, "⚙", "menu.link.runs_script", Template.SCRIPT, false));
            }
        } else if (type.equals(ClientDevStore.TYPE_DOCUMENT)) {
            items.add(linked(screen, target, "📜", "menu.link.quest_main", Template.QUEST_MAIN, false));
            items.add(linked(screen, target, "🗡", "menu.link.quest_side", Template.QUEST_SIDE, false));
            items.add(linked(screen, target, "💬", "menu.link.from_dialogue", Template.DIALOGUE_SCREEN, true));
        } else if (type.equals(ClientDevStore.TYPE_QUEST)) {
            items.add(linked(screen, target, "📍", "menu.link.waypoint", Template.WAYPOINT, false));
            items.add(linked(screen, target, "📜", "menu.link.next_quest", Template.QUEST_MAIN, false));
            items.add(linked(screen, target, "🗡", "menu.link.quest_side", Template.QUEST_SIDE, false));
            items.add(linked(screen, target, "🐉", "menu.link.boss", Template.BOSS, false));
            items.add(linked(screen, target, "💬", "menu.link.started_by_dialogue", Template.DIALOGUE_SCREEN, true));
            items.add(linked(screen, target, "📖", "menu.link.started_by_document", Template.DOCUMENT, true));
            items.add(linked(screen, target, "📄", "menu.link.runs_vanilla_script_on_start", Template.VANILLA_SCRIPT, false));
            items.add(linked(screen, target, "🎬", "menu.link.plays_scene_on_start", Template.SCENE, false));
            if (ClientDevStore.kubejs()) {
                items.add(linked(screen, target, "⚙", "menu.link.runs_script_on_complete", Template.SCRIPT, false));
            }
        } else if (type.equals(ClientDevStore.TYPE_WAYPOINT)) {
            items.add(linked(screen, target, "📜", "menu.link.new_quest", Template.QUEST_MAIN, true));
        } else if (type.equals(ClientDevStore.TYPE_BOSS)) {
            items.add(linked(screen, target, "🗡", "menu.link.hunt_quest", Template.QUEST_SIDE, true));
        } else if (type.equals(ClientDevStore.TYPE_SCRIPT)) {
            items.add(linked(screen, target, "📜", "menu.link.script_leads_to_quest", Template.QUEST_MAIN, false));
            items.add(linked(screen, target, "💬", "menu.link.script_run_by_dialogue", Template.DIALOGUE_SCREEN, true));
        } else if (type.equals(ClientDevStore.TYPE_EVENT)) {
            items.add(linked(screen, target, "📄", "menu.link.runs_vanilla_script_event", Template.VANILLA_SCRIPT, false));
            items.add(linked(screen, target, "🎬", "menu.link.plays_scene_event", Template.SCENE, false));
        } else if (type.equals(ClientDevStore.TYPE_VANILLA_SCRIPT)) {
            // Nothing runs a script by itself: what makes one run.
            items.add(linked(screen, target, "📜", "menu.link.script_run_by_quest", Template.QUEST_MAIN, true));
            items.add(linked(screen, target, "💬", "menu.link.script_run_by_dialogue", Template.DIALOGUE_SCREEN, true));
            items.add(linked(screen, target, "⚡", "menu.link.script_run_by_event", Template.EVENT, true));
        } else if (type.equals(ClientDevStore.TYPE_SCENE)) {
            // Nothing plays a scene by itself: what makes it play.
            items.add(linked(screen, target, "📜", "menu.link.scene_played_by_quest", Template.QUEST_MAIN, true));
            items.add(linked(screen, target, "💬", "menu.link.scene_played_by_dialogue", Template.DIALOGUE_SCREEN, true));
            items.add(linked(screen, target, "⚡", "menu.link.scene_played_by_event", Template.EVENT, true));
            // What follows it: its end starts a quest or a talk.
            items.add(linked(screen, target, "📜", "menu.link.quest_after_scene", Template.QUEST_MAIN, false));
            items.add(linked(screen, target, "💬", "menu.link.dialogue_after_scene", Template.DIALOGUE_SCREEN, false));
        }
        return items;
    }

    /** A KubeJS script block is made only where the server has KubeJS. */
    static boolean offered(TemplateItem item) {
        return !item.kind().equals(ClientDevStore.TYPE_SCRIPT) || ClientDevStore.kubejs();
    }

    /** The templates making definitions of the kind; all of them without one. */
    static List<Template> templatesFor(@Nullable ResourceLocation kind) {
        return TEMPLATES.stream().filter(item -> kind == null || item.kind().equals(kind)).filter(StoryView::offered).map(TemplateItem::template).toList();
    }

    /**
     * A line per quest template, each making the quest after {@code source} and linking it: in the free place to its
     * right ({@code at} null) or at {@code at}; then {@code after} runs (the new quest is selected by then).
     */
    List<MenuItem> growItems(DevModeScreen screen, NodeKey source, @Nullable int[] at, Runnable after) {
        List<MenuItem> items = new ArrayList<>();
        for (TemplateItem item : TEMPLATES) {
            if (item.kind().equals(ClientDevStore.TYPE_QUEST) && offered(item)) {
                items.add(MenuItem.of(Component.literal(item.icon() + " ").append(DevUi.text(item.label())), () -> {
                    if (at == null) {
                        createLinked(screen, source, item.template(), false);
                    } else {
                        createLinkedAt(screen, source, item.template(), false, at[0], at[1]);
                    }
                    after.run();
                    screen.rebuild();
                }));
            }
        }
        return items;
    }

    /** One line runs at once; several are a menu at the mouse, and Esc there makes nothing. */
    static void grow(DevModeScreen screen, List<MenuItem> items, double mouseX, double mouseY) {
        if (items.size() == 1) {
            items.getFirst().action().run();
        } else {
            screen.openMenu((int) mouseX, (int) mouseY, items);
        }
    }

    /**
     * "New …" lines for the kinds (all kinds without them): on the canvas at the menu's place, from the library's
     * "+ New" nowhere (shown in the inspector; a quest or a story event also goes on the open chapter).
     */
    List<MenuItem> templateMenu(DevModeScreen screen, @Nullable Set<ResourceLocation> kinds, boolean onCanvas) {
        List<MenuItem> items = new ArrayList<>();
        for (TemplateItem item : TEMPLATES) {
            if ((kinds == null || kinds.contains(item.kind())) && offered(item)) {
                items.add(MenuItem.of(Component.literal(item.icon() + " ").append(DevUi.text(item.label())), () -> {
                    if (onCanvas) {
                        create(screen, item.template());
                        screen.rebuild();
                    } else {
                        createFromList(screen, item.template());
                    }
                }));
            }
        }
        return items;
    }

    MenuItem linked(DevModeScreen screen, NodeKey source, String icon, String label, Template template, boolean reverse) {
        return MenuItem.of(Component.literal(icon + " ").append(DevUi.text(label)), () -> {
            createLinked(screen, source, template, reverse);
            screen.rebuild();
        });
    }

    @Override
    boolean mouseDragged(DevModeScreen screen, double mouseX, double mouseY) {
        if (questWindow.isOpen() || library.isOpen()) {
            return true;
        }
        if (boxSelecting) {
            boxEndX = worldX(mouseX);
            boxEndY = worldY(mouseY);
            double minX = Math.min(boxStartX, boxEndX);
            double minY = Math.min(boxStartY, boxEndY);
            double maxX = Math.max(boxStartX, boxEndX);
            double maxY = Math.max(boxStartY, boxEndY);
            selection.clear();
            for (Card card : cards) {
                if (card.x() + NODE_W >= minX && card.x() <= maxX && card.y() + NODE_H >= minY && card.y() <= maxY) {
                    selection.add(card.key());
                }
            }
            NodeKey primary = selection.isEmpty() ? null : selection.iterator().next();
            if (primary == null ? selected != null : !primary.equals(selected)) {
                selectFromSet(screen, primary);
            }
            return true;
        }
        if (dragging != null) {
            int[] anchor = dragStart.get(dragging);
            if (anchor != null) {
                // The grabbed card snaps to the grid and the others move with it, each onto the grid too.
                int dx = DevUi.snap(worldX(mouseX) - dragOffsetX) - anchor[0];
                int dy = DevUi.snap(worldY(mouseY) - dragOffsetY) - anchor[1];
                dragStart.forEach((key, start) -> positions.put(key, new int[]{DevUi.snap(start[0] + dx), DevUi.snap(start[1] + dy)}));
            }
            rebuildCards();
            return true;
        }
        return pan(mouseX, mouseY);
    }

    @Override
    boolean mouseReleased(DevModeScreen screen, double mouseX, double mouseY) {
        stopPan();
        if (boxSelecting) {
            boxSelecting = false;
            screen.rebuild();
            return true;
        }
        if (linkingFrom != null) {
            Card target = cardAt(worldX(mouseX), worldY(mouseY));
            NodeKey from = linkingFrom;
            linkingFrom = null;
            if (target != null && !target.key().equals(from)) {
                link(screen, from, target.key());
            } else if (grows(from) && target == null && onCanvas(screen, mouseX, mouseY) && !stripHolds(screen, mouseX, mouseY)) {
                // Dragged to an empty place: the quest after this one, there.
                int[] at = {(int) Math.round(worldX(mouseX)) - NODE_W / 2, (int) Math.round(worldY(mouseY)) - NODE_H / 2};
                grow(screen, growItems(screen, from, at, () -> { }), mouseX, mouseY);
            }
            return true;
        }
        if (dragging != null) {
            Map<NodeKey, int[]> before = new LinkedHashMap<>();
            Map<NodeKey, int[]> after = new LinkedHashMap<>();
            dragStart.forEach((key, start) -> {
                int[] now = positions.get(key);
                if (now != null && (now[0] != start[0] || now[1] != start[1])) {
                    before.put(key, start.clone());
                    after.put(key, now.clone());
                }
            });
            NodeKey released = dragging;
            dragging = null;
            dragStart.clear();
            if (!after.isEmpty()) {
                saveChapter();
                ResourceLocation moved = chapter();
                screen.remember(DevUi.str("history.move", after.size()), () -> moveBack(moved, before), () -> moveBack(moved, after));
            } else if (tab == Tab.STORY && released.type().equals(ClientDevStore.TYPE_QUEST) && selection.size() <= 1 && !Screen.hasShiftDown()) {
                // A quest clicked, not moved: its window over the map, as a quest book opens one.
                questWindow.open(released);
                screen.rebuild();
            }
            return true;
        }
        return false;
    }

    @Override
    void wheel(DevModeScreen screen, double mouseX, double mouseY, double amount) {
        if (library.isOpen()) {
            if (library.holds(screen, mouseX, mouseY)) {
                library.scroll(amount);
            }
            return;
        }
        if (questWindow.isOpen()) {
            // The page's lines scroll; the map behind it stays as it is.
            if (questWindow.holds(screen, mouseX, mouseY)) {
                questWindow.scroll(amount);
            }
            return;
        }
        zoomAt(mouseX, mouseY, amount);
    }

    @Override
    boolean scrollSidePanel(DevModeScreen screen, double mouseX, double mouseY, double amount) {
        return tab == Tab.STORY && !library.isOpen() && panel.scroll(screen, mouseX, mouseY, amount);
    }

    @Override
    void scrollInspector(double amount) {
        inspector.scroll(amount);
    }

    @Override
    boolean animateInspector() {
        return inspector.animateScroll();
    }

    @Override
    boolean keyPressed(DevModeScreen screen, int keyCode) {
        if (keyCode == GLFW.GLFW_KEY_F && Screen.hasControlDown()) {
            library.open(screen, true);
            return true;
        }
        if ((keyCode == GLFW.GLFW_KEY_DELETE || keyCode == GLFW.GLFW_KEY_BACKSPACE) && (selected != null || !selection.isEmpty())) {
            deleteSelection(screen);
            return true;
        }
        return false;
    }
}
