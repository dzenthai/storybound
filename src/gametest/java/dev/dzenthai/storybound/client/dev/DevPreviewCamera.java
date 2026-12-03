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

    /** The story canvas at 100%, on the middle of the node with this id. */
    public static void closeUp(DevModeScreen screen, String id) throws ReflectiveOperationException {
        Field field = DevModeScreen.class.getDeclaredField("STORY");
        field.setAccessible(true);
        StoryView story = (StoryView) field.get(null);
        for (StoryCards.Card card : story.cards) {
            if (card.key().id().toString().equals(id)) {
                story.setZoom(1f);
                story.centerOn(screen, card.cx() + 0.5, card.cy() + 0.5);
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
