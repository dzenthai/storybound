package dev.dzenthai.storybound.client;

import net.minecraft.client.Minecraft;

/**
 * A scroll that glides: the wheel, the keys or a click on a scroll bar's track say where it goes, and what is shown
 * eases there over about a quarter of a second, by the time passed and not by frames, so it is as smooth at 60 frames
 * as at 144. A scroll bar's thumb held and dragged moves it at once ({@link #jump}). In GUI pixels, from 0 to
 * {@link #max()}; drawn at {@link #onScreen()}, rounded to the screen's own pixels, so lines move by a screen pixel
 * (two or three at the usual GUI scales) and stay sharp.
 */
public final class SmoothScroll {
    /** How fast it closes on where it goes: {@code 1 − e^(−RATE·t)} of the way in {@code t} seconds. */
    private static final double RATE = 14;

    private double target;
    private double shown;
    private double max;
    private long frame;

    /** How far it can go: what is laid out beyond what is seen; where it is and where it goes kept within. */
    public void setMax(double max) {
        this.max = Math.max(0, max);
        target = clamp(target);
        shown = clamp(shown);
    }

    public double max() {
        return max;
    }

    /** Goes {@code pixels} further (down for more than 0), gliding. */
    public void by(double pixels) {
        target = clamp(target + pixels);
    }

    /** Goes to {@code pixels}, gliding. */
    public void to(double pixels) {
        target = clamp(pixels);
    }

    /** Is at {@code pixels} at once (a thumb dragged, another page). */
    public void jump(double pixels) {
        target = clamp(pixels);
        shown = target;
    }

    public void reset() {
        target = 0;
        shown = 0;
    }

    /** One frame of the glide; whether what is shown moved. */
    public boolean tick() {
        long now = System.nanoTime();
        double seconds = frame == 0 ? 0 : Math.min(0.1, (now - frame) / 1e9);
        frame = now;
        if (shown == target) {
            return false;
        }
        shown += (target - shown) * (1 - Math.exp(-seconds * RATE));
        if (Math.abs(target - shown) < 0.02) {
            shown = target;
        }
        return true;
    }

    /** Where it is now, in GUI pixels. */
    public double shown() {
        return shown;
    }

    /** Where it is going. */
    public double target() {
        return target;
    }

    /** Where it is now, rounded to whole GUI pixels: for what is laid out by them (widgets). */
    public int pixels() {
        return (int) Math.round(shown);
    }

    /** Where it is now, rounded to the screen's own pixels: for what is drawn moved by it. */
    public float onScreen() {
        double scale = Minecraft.getInstance().getWindow().getGuiScale();
        return (float) (Math.round(shown * scale) / scale);
    }

    private double clamp(double value) {
        return Math.max(0, Math.min(max, value));
    }
}
