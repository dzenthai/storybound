package dev.dzenthai.storybound.client.dev;

import dev.dzenthai.storybound.client.ScrollBar;
import dev.dzenthai.storybound.client.SmoothScroll;
import dev.dzenthai.storybound.core.story.StoryLinks.NodeKey;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * The story's problems: a window over the editor, opened from the top bar's ⚠, listing the validator's lines; a click
 * goes to the node one names (in the library when the library is open and the node is not a quest, else on the map).
 */
final class StoryFinder {
    private static final int WIDTH = 380;
    private static final int HEIGHT = 300;
    private static final int ROW_H = 14;
    private static final int HEAD_H = 24;

    /** A line of the validator and the node it is about, when it names one. */
    private record Problem(String text, boolean error, @Nullable NodeKey key) {}

    private final StoryView view;
    private boolean open;
    /** The list's scroll, in pixels, gliding; its bar can be taken. */
    private final SmoothScroll glide = new SmoothScroll();
    private final ScrollBar bar = new ScrollBar();

    StoryFinder(StoryView view) {
        this.view = view;
    }

    boolean isOpen() {
        return open;
    }

    void open() {
        open = true;
        glide.reset();
    }

    void close() {
        open = false;
    }

    private static List<Problem> problems() {
        List<Problem> list = new ArrayList<>();
        for (String line : ClientDevStore.issues()) {
            list.add(new Problem(line, line.startsWith("[ERROR]"), nodeOf(line)));
        }
        return list;
    }

    /** The node a validator line is about ("[WARNING] storybound:quest storybound:wolves: …"), or null. */
    static @Nullable NodeKey nodeOf(String line) {
        String rest = line.startsWith("[") && line.indexOf("] ") > 0 ? line.substring(line.indexOf("] ") + 2) : line;
        int colon = rest.indexOf(": ");
        if (colon < 0) {
            return null;
        }
        String[] parts = rest.substring(0, colon).split(" ");
        if (parts.length < 2) {
            return null;
        }
        ResourceLocation type = ResourceLocation.tryParse(parts[0]);
        ResourceLocation id = ResourceLocation.tryParse(parts[1]);
        return type != null && id != null ? new NodeKey(type, id) : null;
    }

    /** "Wolf hunt: Unknown stage den" rather than the validator's whole line. */
    private static String shortProblem(Problem problem) {
        String text = problem.text();
        int colon = text.indexOf(": ");
        String message = colon >= 0 ? text.substring(colon + 2) : text;
        return problem.key() == null ? message : StoryView.title(problem.key()) + ": " + message;
    }

    // --- layout

    private static int width(DevModeScreen screen) {
        return Math.min(WIDTH, screen.width - 40);
    }

    private static int height(DevModeScreen screen) {
        return Math.min(HEIGHT, screen.height - 40);
    }

    private static int left(DevModeScreen screen) {
        return (screen.width - width(screen)) / 2;
    }

    private static int top(DevModeScreen screen) {
        return (screen.height - height(screen)) / 2;
    }

    private static int listTop(DevModeScreen screen) {
        return top(screen) + HEAD_H;
    }

    private static int listBottom(DevModeScreen screen) {
        return top(screen) + height(screen) - 6;
    }

    // --- widgets and drawing

    void addWidgets(DevModeScreen screen) {
        screen.add(Button.builder(Component.literal("✕"), b -> escape(screen)).bounds(left(screen) + width(screen) - 20, top(screen) + 4, 16, 14).build());
    }

    void render(DevModeScreen screen, GuiGraphics graphics, int mouseX, int mouseY) {
        Font font = screen.font();
        int left = left(screen);
        int top = top(screen);
        int w = width(screen);
        int h = height(screen);
        graphics.fill(0, 0, screen.width, screen.height, 0x88000000);
        DevUi.window(graphics, left, top, w, h);
        List<Problem> problems = problems();
        DevIcons.drawLabel(graphics, font, DevUi.text("finder.problems", problems.size()).getString(), left + 8, top + 8, DevUi.ACCENT, DevUi.ACCENT);
        int listTop = listTop(screen);
        int listLeft = left + 4;
        int listRight = left + w - 4;
        int listBottom = listBottom(screen);
        bar.place(glide, listRight + 1, listTop, listBottom, listBottom - listTop, problems.size() * ROW_H);
        glide.tick();
        if (problems.isEmpty()) {
            graphics.drawString(font, DevUi.text("finder.problems_none"), listLeft + 4, listTop + 4, DevUi.OK, false);
            return;
        }
        boolean busy = screen.menuOpen() || ScrollBar.holding();
        boolean inList = mouseY >= listTop && mouseY < listBottom;
        // The lines move by the glide, a screen pixel at a time; cut at the list's edges.
        float offset = glide.onScreen();
        int whole = (int) Math.floor(offset);
        graphics.enableScissor(listLeft, listTop, listRight, listBottom);
        graphics.pose().pushPose();
        graphics.pose().translate(0, whole - offset, 0);
        for (int i = whole / ROW_H; i < problems.size(); i++) {
            int y = listTop + i * ROW_H - whole;
            if (y >= listBottom) {
                break;
            }
            Problem problem = problems.get(i);
            boolean hover = !busy && inList && problem.key() != null && DevUi.inside(mouseX, mouseY, listLeft, y, listRight - listLeft, ROW_H);
            if (hover) {
                graphics.fill(listLeft, y, listRight, y + ROW_H, DevUi.ROW_HOVER);
            }
            boolean seenWhole = y >= listTop && y + ROW_H <= listBottom;
            screen.drawCut(graphics, "⚠ " + shortProblem(problem), listLeft + 4, y + 3, listRight - listLeft - 8, problem.error() ? DevUi.ERROR : DevUi.WARN, seenWhole);
        }
        graphics.pose().popPose();
        graphics.disableScissor();
        DevUi.scrollBar(graphics, bar);
    }

    // --- input

    boolean mouseClicked(DevModeScreen screen, double mouseX, double mouseY, int button) {
        if (!DevUi.inside(mouseX, mouseY, left(screen), top(screen), width(screen), height(screen))) {
            // A click beside the window closes it, as menus close.
            escape(screen);
            return true;
        }
        int listTop = listTop(screen);
        if (mouseY < listTop || mouseY >= listBottom(screen)) {
            return true;
        }
        List<Problem> problems = problems();
        int index = (int) ((mouseY - listTop + glide.shown()) / ROW_H);
        if (index < 0 || index >= problems.size() || problems.get(index).key() == null) {
            return true;
        }
        go(screen, problems.get(index).key());
        return true;
    }

    /** The node a problem names: World Setup for world rules, library while it is open (a quest on the map), else the map. */
    private void go(DevModeScreen screen, NodeKey key) {
        close();
        if (key.type().equals(ClientDevStore.TYPE_WORLD_RULE)) {
            screen.openWorld(key.id());
            return;
        }
        if (screen.worldOpen()) {
            screen.closeWorld();
        }
        if (view.library.isOpen() && !key.type().equals(ClientDevStore.TYPE_QUEST)) {
            view.library.show(screen, key);
            return;
        }
        view.library.close();
        view.revealAnywhere(screen, key);
        if (key.type().equals(ClientDevStore.TYPE_QUEST)) {
            view.questWindow.open(key);
        }
        screen.rebuild();
    }

    /** The wheel: two lines a notch, gliding. */
    void scroll(double amount) {
        glide.by(-amount * 2 * ROW_H);
    }

    /** ESC, ✕ or a click beside it: closed, nothing changed. */
    boolean escape(DevModeScreen screen) {
        close();
        screen.rebuild();
        return true;
    }
}
