package dev.dzenthai.storybound.client.tip;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.jetbrains.annotations.Nullable;

/**
 * The tip cards waiting and the one shown, one at a time: a card shows for {@link #SHOW_MILLIS} of the time the screen
 * is free for it, so a dialogue, a scene or an open screen holds it and it goes on afterwards. At most
 * {@link #MAX_WAITING} wait; the same id is never twice. A card taken away early fades out over {@link #FADE_MILLIS}.
 * No Minecraft here: the caller says what time it is and whether the screen is free.
 */
final class TipQueue<T> {
    static final long SHOW_MILLIS = 8_000;
    static final long FADE_MILLIS = 250;
    static final int MAX_WAITING = 3;
    /** The most one update counts, so a frozen game does not run a card out unseen. */
    static final long MAX_STEP = 200;

    record Entry<T>(String id, T tip) {}

    private final Deque<Entry<T>> waiting = new ArrayDeque<>();
    private @Nullable Entry<T> current;
    /** How long the current card has been in sight. */
    private long shown;
    private long last = -1;

    /** Puts a card in line; false when one with its id is there already or the line is full. */
    boolean offer(String id, T tip) {
        if (contains(id) || waiting.size() >= MAX_WAITING) {
            return false;
        }
        waiting.addLast(new Entry<>(id, tip));
        return true;
    }

    boolean contains(String id) {
        if (current != null && current.id().equals(id)) {
            return true;
        }
        for (Entry<T> entry : waiting) {
            if (entry.id().equals(id)) {
                return true;
            }
        }
        return false;
    }

    /** Takes the card away: out of the line, or, shown, fading out from now. */
    void remove(String id) {
        waiting.removeIf(entry -> entry.id().equals(id));
        if (current != null && current.id().equals(id)) {
            shown = Math.max(shown, SHOW_MILLIS - FADE_MILLIS);
        }
    }

    /** Takes away every card {@code test} picks, as {@link #remove} does. */
    void removeIf(Predicate<T> test) {
        List<String> ids = new ArrayList<>();
        if (current != null && test.test(current.tip())) {
            ids.add(current.id());
        }
        for (Entry<T> entry : waiting) {
            if (test.test(entry.tip())) {
                ids.add(entry.id());
            }
        }
        ids.forEach(this::remove);
    }

    /**
     * Moves time on to {@code now}. Only while {@code free} does the shown card's time run or the next card come;
     * {@code started} hears of each card as it comes into sight.
     */
    void update(long now, boolean free, Consumer<Entry<T>> started) {
        // A freeze (a world loading, a long frame) does not eat the card's time: one step counts at most MAX_STEP.
        long step = last < 0 ? 0 : Math.min(MAX_STEP, Math.max(0, now - last));
        last = now;
        if (!free) {
            // A card taken away while out of sight goes at once, not fading in when the screen is free again.
            if (current != null && shown >= SHOW_MILLIS - FADE_MILLIS) {
                current = null;
            }
            return;
        }
        if (current != null) {
            shown += step;
            if (shown >= SHOW_MILLIS) {
                current = null;
            }
        }
        if (current == null && !waiting.isEmpty()) {
            current = waiting.pollFirst();
            shown = 0;
            started.accept(current);
        }
    }

    /** The card in sight, or null. */
    @Nullable Entry<T> current() {
        return current;
    }

    /** The shown card's opacity: fading in at its start, out at its end. */
    float alpha() {
        if (current == null) {
            return 0;
        }
        float in = Math.min(1, shown / (float) FADE_MILLIS);
        float out = Math.min(1, (SHOW_MILLIS - shown) / (float) FADE_MILLIS);
        return Math.max(0, Math.min(in, out));
    }

    /** How much of the shown card's time is left, 1 to 0. */
    float left() {
        return current == null ? 0 : Math.max(0, 1 - shown / (float) SHOW_MILLIS);
    }

    void clear() {
        waiting.clear();
        current = null;
        shown = 0;
        last = -1;
    }
}
