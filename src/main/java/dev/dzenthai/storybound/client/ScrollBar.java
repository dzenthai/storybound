package dev.dzenthai.storybound.client;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import org.jetbrains.annotations.Nullable;

/**
 * A scroll bar one can take hold of, for those without a wheel: its thumb dragged moves the list at once, a click on
 * its track glides the list there and the thumb stays held. Drawn {@link #WIDTH} pixels wide, it is taken a few pixels
 * either side too. Each bar drawn in a frame is noted ({@link #render}); a screen asks {@link #press} on a click, and
 * hands the held bar the mouse's moves ({@link #dragHeld}) and its release ({@link #releaseHeld}). A window drawn over
 * others starts the frame's notes again ({@link #newFrame}), so a bar under it cannot be taken through it.
 */
public final class ScrollBar {
    public static final int WIDTH = 3;
    /** How far either side of the bar a click still takes it. */
    private static final int GRAB = 3;
    private static final int MIN_THUMB = 12;

    private static final List<ScrollBar> drawn = new ArrayList<>();
    private static @Nullable ScrollBar held;

    private SmoothScroll scroll = new SmoothScroll();
    private int x;
    private int top;
    private int bottom;
    private double view;
    private double content;
    /** Where on the thumb it was taken, from its top. */
    private double grab;

    /**
     * Where the bar runs (from {@code top} to {@code bottom} at {@code x}) for a list showing {@code view} pixels of
     * {@code content}; sets how far the scroll can go.
     */
    public void place(SmoothScroll scroll, int x, int top, int bottom, double view, double content) {
        this.scroll = scroll;
        this.x = x;
        this.top = top;
        this.bottom = bottom;
        this.view = view;
        this.content = content;
        scroll.setMax(content - view);
    }

    /** Whether there is more than is seen, so the bar is drawn and can be taken. */
    public boolean shown() {
        return content > view + 0.5 && bottom - top > MIN_THUMB;
    }

    /** Whether this specific scroll bar is currently being dragged. */
    public boolean isHeld() {
        return held == this;
    }

    /** Draws it, noted for this frame's clicks: the track, the thumb lit while held or under the mouse. */
    public void render(GuiGraphics graphics, double mouseX, double mouseY, int track, int thumb, int lit) {
        if (!shown()) {
            return;
        }
        drawn.add(this);
        graphics.fill(x, top, x + WIDTH, bottom, track);
        int thumbTop = (int) Math.round(thumbTop());
        boolean light = held == this || onBar(mouseX, mouseY);
        graphics.fill(x, thumbTop, x + WIDTH, thumbTop + thumbHeight(), light ? lit : thumb);
    }

    private int thumbHeight() {
        int track = bottom - top;
        return Math.max(MIN_THUMB, (int) Math.round(track * view / content));
    }

    private double thumbTop() {
        double room = bottom - top - thumbHeight();
        return top + (scroll.max() <= 0 ? 0 : room * scroll.shown() / scroll.max());
    }

    private boolean onBar(double mouseX, double mouseY) {
        return mouseX >= x - GRAB && mouseX < x + WIDTH + GRAB && mouseY >= top && mouseY < bottom;
    }

    private double scrollAt(double mouseY) {
        double room = bottom - top - thumbHeight();
        return room <= 0 ? 0 : (mouseY - grab - top) / room * scroll.max();
    }

    /** A new frame, or a window over what was drawn: no bar under it can be taken. */
    public static void newFrame() {
        drawn.clear();
    }

    /**
     * A click: on a bar drawn this frame, its thumb is taken where it was clicked; on its track, the list glides so
     * the thumb's middle comes to the mouse, and the thumb is taken by its middle. Whether a bar took it.
     */
    public static boolean press(double mouseX, double mouseY) {
        // A bar still held from a release that went to another screen lets go: a new click is never its drag.
        held = null;
        for (int i = drawn.size() - 1; i >= 0; i--) {
            ScrollBar bar = drawn.get(i);
            if (!bar.onBar(mouseX, mouseY)) {
                continue;
            }
            double thumbTop = bar.thumbTop();
            if (mouseY >= thumbTop && mouseY < thumbTop + bar.thumbHeight()) {
                bar.grab = mouseY - thumbTop;
            } else {
                bar.grab = bar.thumbHeight() / 2.0;
                bar.scroll.to(bar.scrollAt(mouseY));
            }
            held = bar;
            return true;
        }
        return false;
    }

    /** The mouse moved with a bar held: the list follows at once. Whether a bar is held. */
    public static boolean dragHeld(double mouseY) {
        if (held == null) {
            return false;
        }
        held.scroll.jump(held.scrollAt(mouseY));
        return true;
    }

    /** The mouse let go: whether it held a bar. */
    public static boolean releaseHeld() {
        boolean was = held != null;
        held = null;
        return was;
    }

    public static boolean holding() {
        return held != null;
    }
}
