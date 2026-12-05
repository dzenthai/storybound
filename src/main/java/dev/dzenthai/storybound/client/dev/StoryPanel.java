package dev.dzenthai.storybound.client.dev;

import com.google.gson.JsonObject;
import dev.dzenthai.storybound.client.ScrollBar;
import dev.dzenthai.storybound.client.SmoothScroll;
import dev.dzenthai.storybound.client.dev.DevModeScreen.MenuItem;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * The story editor's chapters, as FTB Quests shows them: a narrow strip on the left, each chapter by its number (never
 * an item, so a chapter never looks like a quest), ★ for all quests, ◌ for the quests in no chapter, + for a new one. Hovering it
 * slides the names out over the canvas; moving away folds them back. A chapter's row, hovered or open, has a "⋯" at its
 * end for what can be done with it, editing it, its icon, deleting it, the same as a right click. Search and the
 * problems are buttons of the top bar ({@link StoryFinder}).
 */
final class StoryPanel {
    /** The strip's width: where the map's canvas begins. */
    static final int STRIP_W = 24;

    /** The strip opened over the canvas: as wide as the other views' left panels, and its rows. */
    private static int expandedWidth() {
        return DevUi.LEFT_PANEL_W + 22;
    }
    /** The strip with the names slid out. */
    private static final int SLOT = 21;
    private static final int ROW_STEP = 23;
    private static final int TOP = DevUi.TOP_BAR_H + 4;

    /** A chapter to open (the whole story, a chapter, the nodes in none), or "+ Chapter" ({@code chapter} null). */
    private record ChapterRow(@Nullable ResourceLocation chapter, String name, String sign, int count) {}

    private final StoryView view;
    /** The chapters' scroll, in pixels, gliding; its bar, on the slid-out panel, can be taken. */
    private final SmoothScroll glide = new SmoothScroll();
    private final ScrollBar bar = new ScrollBar();
    /** The names are slid out: the mouse came onto the strip and has not left the slid-out panel since. */
    private boolean expanded;
    /** The chapter whose menu was opened from the strip, while it may still be open. */
    private @Nullable ResourceLocation menuFor;

    StoryPanel(StoryView view) {
        this.view = view;
    }

    private List<ChapterRow> rows() {
        List<ChapterRow> list = new ArrayList<>();
        list.add(new ChapterRow(Chapters.quests(), DevUi.str("chapter.all_story"), "★", view.questCount()));
        int number = 0;
        for (Map.Entry<ResourceLocation, JsonObject> entry : Chapters.sorted()) {
            String name = ClientDevStore.readStoryText(entry.getValue(), "title", entry.getKey().getPath());
            int quests = (int) Chapters.positions(entry.getValue()).keySet().stream().filter(StoryView::spine).count();
            list.add(new ChapterRow(entry.getKey(), name, String.valueOf(++number), quests));
        }
        int unsorted = view.unsortedCount();
        if (unsorted > 0) {
            list.add(new ChapterRow(StoryView.UNSORTED, DevUi.str("chapter.unsorted"), "◌", unsorted));
        }
        list.add(new ChapterRow(null, DevUi.str("chapter.new"), "+", -1));
        return list;
    }

    private static int listBottom(DevModeScreen screen) {
        return screen.height - 4;
    }

    /** The strip, or the panel slid out, holds the point. */
    boolean holds(DevModeScreen screen, double mouseX, double mouseY) {
        int width = expanded ? expandedWidth() : STRIP_W;
        return mouseX >= 0 && mouseX < width && mouseY >= DevUi.TOP_BAR_H && mouseY < screen.height;
    }

    /** Slides the names out while the mouse is on the strip or the slid-out panel; never while something is dragged. */
    void hover(DevModeScreen screen, double mouseX, double mouseY, boolean busy) {
        if ((menuFor != null && screen.menuOpen()) || bar.isHeld()) {
            // A chapter's menu is open or its scrollbar is dragged: the panel stays out.
            return;
        }
        menuFor = null;
        if (busy || screen.modalOpen()) {
            expanded = false;
        } else if (mouseX >= 0 && mouseX < STRIP_W && mouseY >= DevUi.TOP_BAR_H) {
            expanded = true;
        } else if (expanded && !holds(screen, mouseX, mouseY)) {
            expanded = false;
        }
    }

    void render(DevModeScreen screen, GuiGraphics graphics, int mouseX, int mouseY) {
        Font font = screen.font();
        List<ChapterRow> list = rows();
        int width = expanded ? expandedWidth() : STRIP_W;
        int listBottom = listBottom(screen);
        bar.place(glide, width - 2 - ScrollBar.WIDTH, TOP, listBottom, listBottom - TOP, list.size() * ROW_STEP);
        glide.tick();
        graphics.pose().pushPose();
        if (expanded) {
            // Over the canvas, its cards, and QuestWindow (whose 3D item stacks sit above Z=200).
            graphics.pose().translate(0, 0, 230);
        }
        DevUi.sidePanel(graphics, 0, width, screen.height, true);
        // The chapters move by the glide, a screen pixel at a time; cut under the top bar, inside the panel's edge.
        float offset = glide.onScreen();
        int whole = (int) Math.floor(offset);
        graphics.enableScissor(0, DevUi.TOP_BAR_H, width - 1, screen.height);
        graphics.pose().pushPose();
        graphics.pose().translate(0, whole - offset, 0);
        boolean pointing = mouseY >= DevUi.TOP_BAR_H && !ScrollBar.holding();
        for (int i = whole / ROW_STEP; i < list.size(); i++) {
            ChapterRow row = list.get(i);
            int y = TOP + i * ROW_STEP - whole;
            if (y - 1 >= screen.height) {
                break;
            }
            boolean open = row.chapter() != null && view.isOpenChapter(row.chapter());
            boolean menuHere = menuFor != null && menuFor.equals(row.chapter()) && screen.menuOpen();
            boolean hover = menuHere || (menuFor == null && pointing && DevUi.inside(mouseX, mouseY, 0, y - 1, width, ROW_STEP));
            if (expanded && (open || hover)) {
                graphics.fill(1, y - 1, width - 2, y + SLOT + 1, open ? DevUi.ROW_SELECTED : DevUi.ROW_HOVER);
            }
            // One pixel on each side within the strip (its edge is its last column).
            int slotX = 1;
            // The open page lit bronze in gold; the others plates, as the buttons.
            if (open) {
                graphics.fill(slotX, y, slotX + SLOT, y + SLOT, DevUi.ROW_SELECTED);
                DevUi.frame(graphics, slotX, y, SLOT, SLOT, DevUi.ACCENT);
            } else {
                DevUi.plate(graphics, slotX, y, SLOT, SLOT, true, hover);
            }
            int color = row.chapter() == null ? DevUi.LINK : open ? DevUi.ACCENT : hover ? DevUi.TEXT : DevUi.LABEL;
            String icon = DevIcons.split(row.sign()).icon();
            if (icon != null) {
                DevIcons.draw(graphics, icon, slotX + (SLOT - DevIcons.SIZE) / 2, y + (SLOT - DevIcons.SIZE) / 2, color);
            } else {
                graphics.drawString(font, row.sign(), slotX + (SLOT - font.width(row.sign())) / 2 + 1, y + 7, color, false);
            }
            if (expanded) {
                String count = row.count() >= 0 ? String.valueOf(row.count()) : "";
                int countW = font.width(count);
                int countRight = width - 8;
                if (editable(row) && (hover || open)) {
                    // "⋯": three dots at the row's end, no frame, in the count's colour, gold under the mouse or while
                    // its menu is open.
                    int mx = moreX(width);
                    boolean onMore = menuHere || (menuFor == null && DevUi.inside(mouseX, mouseY, mx, y + 4, MORE, MORE));
                    int dots = onMore ? DevUi.WARN : DevUi.MUTED;
                    for (int d = 0; d < 3; d++) {
                        graphics.fill(mx + 2 + d * 4, y + 10, mx + 4 + d * 4, y + 12, dots);
                    }
                    countRight = mx - 4;
                }
                int nameW = countRight - countW - 6 - (SLOT + 8);
                graphics.drawString(font, font.plainSubstrByWidth(row.name(), nameW), SLOT + 8, y + 7,
                        row.chapter() == null ? DevUi.LINK : open ? DevUi.WARN : hover ? DevUi.TEXT : DevUi.LABEL, false);
                graphics.drawString(font, count, countRight - countW, y + 7, DevUi.MUTED, false);
            }
        }
        graphics.pose().popPose();
        graphics.disableScissor();
        if (expanded) {
            // The strip alone has no room for a bar; it slides out under the mouse, and the bar with it.
            DevUi.scrollBar(graphics, bar);
        }
        graphics.pose().popPose();
    }

    boolean mouseClicked(DevModeScreen screen, double mouseX, double mouseY, int button) {
        List<ChapterRow> list = rows();
        int index = (int) Math.floor((mouseY - TOP + 1 + glide.shown()) / ROW_STEP);
        if (mouseY < TOP - 1 || index < 0 || index >= list.size()) {
            return true;
        }
        ChapterRow row = list.get(index);
        if (row.chapter() == null) {
            view.createChapter(screen);
            screen.rebuild();
            return true;
        }
        int y = TOP + index * ROW_STEP - glide.pixels();
        boolean onMore = expanded && button == GLFW.GLFW_MOUSE_BUTTON_LEFT && DevUi.inside(mouseX, mouseY, moreX(expandedWidth()), y + 4, MORE, MORE);
        if (editable(row) && (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT || onMore)) {
            ResourceLocation id = row.chapter();
            // Under the "⋯" when it was clicked, else where the right click was.
            int menuX = onMore ? moreX(expandedWidth()) : (int) mouseX;
            int menuY = onMore ? y + 4 + MORE : (int) mouseY;
            menuFor = id;
            screen.openMenu(menuX, menuY, List.of(
                    MenuItem.of(Component.literal("✏ ").append(DevUi.text("chapter.edit")), () -> view.renameChapter(screen, id)),
                    MenuItem.danger(Component.literal("🗑 ").append(DevUi.text("chapter.delete", row.name())), () -> view.deleteChapter(screen, id))));
            return true;
        }
        view.showChapter(screen, row.chapter());
        return true;
    }

    /** The "⋯" button: its size, and where it starts in a panel this wide. */
    private static final int MORE = 13;

    private static int moreX(int width) {
        return width - 8 - MORE;
    }

    /** A chapter of the author's (not the whole story, the nodes in none, or "+ Chapter"): it can be edited. */
    private static boolean editable(ChapterRow row) {
        return row.chapter() != null && !Chapters.hidden(row.chapter()) && !StoryView.UNSORTED.equals(row.chapter());
    }

    /** The wheel over the strip scrolls a long list of chapters. */
    boolean scroll(DevModeScreen screen, double mouseX, double mouseY, double amount) {
        if (!holds(screen, mouseX, mouseY)) {
            return false;
        }
        glide.by(-amount * ROW_STEP);
        return true;
    }
}
