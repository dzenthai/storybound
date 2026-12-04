package dev.dzenthai.storybound.client.dev;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.Minecraft;

/** Points the editor's story canvas at its nodes, for the dev mode preview's screenshots; not in the release jar. */
public final class DevPreviewCamera {
    /** Room under a node for its title and badges, in canvas units. */
    private static final int LABEL_ROOM = 48;
    /** A gap this wide between nodes, in canvas units, parts two groups (a chapter laid out far from another). */
    private static final int GROUP_GAP = 600;

    private DevPreviewCamera() {}

    private static StoryView story() throws ReflectiveOperationException {
        Field field = DevModeScreen.class.getDeclaredField("STORY");
        field.setAccessible(true);
        return (StoryView) field.get(null);
    }


    /** The story's first chapter on the map. */
    public static void showFirstChapter(DevModeScreen screen) throws ReflectiveOperationException {
        StoryView story = story();
        story.openTab(screen, StoryCards.Tab.STORY);
        story.showChapter(screen, Chapters.sorted().getFirst().getKey());
    }

    /** The quest's window over the map, as a click on the quest opens it. */
    public static void openQuestWindow(DevModeScreen screen, String id) throws ReflectiveOperationException {
        StoryView story = story();
        dev.dzenthai.storybound.core.story.StoryLinks.NodeKey key = new dev.dzenthai.storybound.core.story.StoryLinks.NodeKey(ClientDevStore.TYPE_QUEST,
                net.minecraft.resources.ResourceLocation.parse(id));
        story.select(screen, key);
        story.questWindow.open(key);
        screen.rebuild();
    }

    /** The quest's page with one of its lines clicked: that part of its form on the right ("stage:1", "stages", 1). */
    public static void openQuestPart(DevModeScreen screen, String id, String line, Object... path) throws ReflectiveOperationException {
        openQuestWindow(screen, id);
        java.lang.reflect.Method show = QuestWindow.class.getDeclaredMethod("showPart", DevModeScreen.class, String.class, List.class);
        show.setAccessible(true);
        show.invoke(story().questWindow, screen, line, List.of(path));
    }

    /** The library open on a shelf (by its name, e.g. "CAST"), the node with this type and id picked, or none for null. */
    public static void openLibrary(DevModeScreen screen, String shelf, @org.jetbrains.annotations.Nullable String type,
            @org.jetbrains.annotations.Nullable String id) throws ReflectiveOperationException {
        StoryView story = story();
        story.library.open(screen, false);
        Field shelfField = StoryLibrary.class.getDeclaredField("shelf");
        shelfField.setAccessible(true);
        shelfField.set(story.library, StoryLibrary.Shelf.valueOf(shelf));
        story.select(screen, type == null ? null : new dev.dzenthai.storybound.core.story.StoryLinks.NodeKey(
                net.minecraft.resources.ResourceLocation.parse(type), net.minecraft.resources.ResourceLocation.parse(id)));
        screen.rebuild();
    }

    /** The open library's wheel turned {@code notches} down (after a frame drawn, which says how far it goes). */
    public static void scrollLibrary(DevModeScreen screen, double notches) throws ReflectiveOperationException {
        story().library.scroll(-notches);
    }

    /** Drops one node on another, as dragging its link port does (offline, so nothing is written to the story). */
    public static void link(DevModeScreen screen, String fromType, String fromId, String toType, String toId) throws ReflectiveOperationException {
        Field field = DevModeScreen.class.getDeclaredField("STORY");
        field.setAccessible(true);
        StoryView story = (StoryView) field.get(null);
        story.link(screen, new dev.dzenthai.storybound.core.story.StoryLinks.NodeKey(dev.dzenthai.storybound.Storybound.id(fromType),
                        net.minecraft.resources.ResourceLocation.parse(fromId)),
                new dev.dzenthai.storybound.core.story.StoryLinks.NodeKey(dev.dzenthai.storybound.Storybound.id(toType),
                        net.minecraft.resources.ResourceLocation.parse(toId)));
    }

    /** "Show all links": every node with every link. */
    public static void showAllLinks(DevModeScreen screen) throws ReflectiveOperationException {
        Field field = DevModeScreen.class.getDeclaredField("STORY");
        field.setAccessible(true);
        StoryView story = (StoryView) field.get(null);
        story.openTab(screen, StoryCards.Tab.ALL);
        screen.rebuild();
    }

    /** The map at 100% on the quest with this id, the mouse on its link port (what a drag from it does). */
    public static void hoverPort(DevModeScreen screen, String id) throws ReflectiveOperationException {
        StoryView story = story();
        story.library.close();
        story.questWindow.close();
        story.selected = null;
        story.selection.clear();
        screen.rebuild();
        closeUp(screen, id);
        for (StoryCards.Card card : story.cards) {
            if (card.key().id().toString().equals(id)) {
                moveMouse(story.canvasLeft() + story.panX + (card.rightX() - 0.5) * story.zoom,
                        DevUi.TOP_BAR_H + story.panY + (card.cy() + 0.5) * story.zoom);
                return;
            }
        }
    }

    /** The map as an empty chapter shows it (its quests taken off the canvas), the mouse on its "+" or away. */
    public static void emptyChapter(DevModeScreen screen, boolean hovered) throws ReflectiveOperationException {
        StoryView story = story();
        story.cards.clear();
        story.centerOn(screen, 0, 0);
        moveMouse(hovered ? story.canvasLeft() + story.panX + 0.5 * story.zoom : 4,
                hovered ? DevUi.TOP_BAR_H + story.panY + 0.5 * story.zoom : 4);
    }

    /** Puts the mouse at a point of the GUI, as the screen reads it. */
    private static void moveMouse(double guiX, double guiY) throws ReflectiveOperationException {
        Minecraft minecraft = Minecraft.getInstance();
        double scale = minecraft.getWindow().getGuiScale();
        Field x = net.minecraft.client.MouseHandler.class.getDeclaredField("xpos");
        Field y = net.minecraft.client.MouseHandler.class.getDeclaredField("ypos");
        x.setAccessible(true);
        y.setAccessible(true);
        x.setDouble(minecraft.mouseHandler, guiX * scale);
        y.setDouble(minecraft.mouseHandler, guiY * scale);
    }

    /** The story canvas at 100%, on the middle of the node with this id. */
    public static void closeUp(DevModeScreen screen, String id) throws ReflectiveOperationException {
        Field field = DevModeScreen.class.getDeclaredField("STORY");
        field.setAccessible(true);
        StoryView story = (StoryView) field.get(null);
        for (StoryCards.Card card : story.cards) {
            // Of nodes sharing the id (an NPC and its Codex entry), the first one.
            if (card.key().id().toString().equals(id)) {
                story.setZoom(1f);
                story.centerOn(screen, card.cx() + 0.5, card.cy() + 0.5);
                return;
            }
        }
    }

    /** Selects the story node with this id (its links lit), or none for null. */
    public static void select(DevModeScreen screen, @org.jetbrains.annotations.Nullable String id) throws ReflectiveOperationException {
        Field field = DevModeScreen.class.getDeclaredField("STORY");
        field.setAccessible(true);
        StoryView story = (StoryView) field.get(null);
        story.selected = null;
        for (StoryCards.Card card : story.cards) {
            if (card.key().id().toString().equals(id)) {
                story.selected = card.key();
            }
        }
    }

    /**
     * The zoom, in whole screen pixels, with which the largest group of nodes of the open canvas shows, and the canvas
     * on its middle.
     */
    public static void frameStory(DevModeScreen screen) throws ReflectiveOperationException {
        Field field = DevModeScreen.class.getDeclaredField("STORY");
        field.setAccessible(true);
        StoryView story = (StoryView) field.get(null);
        List<StoryCards.Card> group = largestGroup(story.cards);
        if (group.isEmpty()) {
            return;
        }
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE;
        for (StoryCards.Card card : group) {
            minX = Math.min(minX, card.x());
            minY = Math.min(minY, card.y());
            maxX = Math.max(maxX, card.x() + StoryCards.NODE_W);
            maxY = Math.max(maxY, card.y() + StoryCards.NODE_H + LABEL_ROOM);
        }
        double guiScale = Minecraft.getInstance().getWindow().getGuiScale();
        double width = screen.canvasRight() - story.canvasLeft();
        double height = screen.height - DevUi.TOP_BAR_H;
        double fit = Math.min(width / (maxX - minX + StoryCards.NODE_W), height / (maxY - minY + StoryCards.NODE_H));
        int level = Math.max((int) Math.ceil(0.35 * guiScale), Math.min((int) Math.floor(2 * guiScale), (int) Math.floor(fit * guiScale)));
        story.setZoom((float) (level / guiScale));
        story.centerOn(screen, (minX + maxX) / 2.0, (minY + maxY) / 2.0);
    }

    /** The nodes split where a gap of {@link #GROUP_GAP} runs between them across, the group with the most. */
    private static List<StoryCards.Card> largestGroup(List<StoryCards.Card> cards) {
        List<StoryCards.Card> sorted = new ArrayList<>(cards);
        sorted.sort(Comparator.comparingInt(StoryCards.Card::x));
        List<StoryCards.Card> best = List.of();
        List<StoryCards.Card> current = new ArrayList<>();
        int reach = Integer.MIN_VALUE;
        for (StoryCards.Card card : sorted) {
            if (!current.isEmpty() && card.x() - reach > GROUP_GAP) {
                if (current.size() > best.size()) best = current;
                current = new ArrayList<>();
            }
            current.add(card);
            reach = Math.max(reach, card.x() + StoryCards.NODE_W);
        }
        return current.size() > best.size() ? current : best;
    }
}
