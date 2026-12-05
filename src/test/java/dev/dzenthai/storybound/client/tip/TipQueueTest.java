package dev.dzenthai.storybound.client.tip;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class TipQueueTest {
    /** A client tick. */
    private static final long TICK = 50;

    private final List<String> started = new ArrayList<>();
    private final TipQueue<String> queue = new TipQueue<>();
    private long now = -1;

    /** Runs the game tick by tick up to {@code to}, the screen free or busy all along. */
    private void at(long to, boolean free) {
        long t = now < 0 ? to : Math.min(now + TICK, to);
        while (true) {
            queue.update(t, free, entry -> started.add(entry.id()));
            if (t == to) {
                break;
            }
            t = Math.min(t + TICK, to);
        }
        now = to;
    }

    private String shown() {
        TipQueue.Entry<String> current = queue.current();
        return current == null ? null : current.id();
    }

    @Test
    void oneCardAtATimeEachForItsTime() {
        queue.offer("a", "A");
        queue.offer("b", "B");
        at(0, true);
        assertEquals("a", shown());
        at(TipQueue.SHOW_MILLIS - 1, true);
        assertEquals("a", shown());
        at(TipQueue.SHOW_MILLIS, true);
        assertEquals("b", shown());
        at(2 * TipQueue.SHOW_MILLIS, true);
        assertNull(shown());
        assertEquals(List.of("a", "b"), started);
    }

    @Test
    void aBusyScreenHoldsTheCardAndItsTime() {
        queue.offer("a", "A");
        at(0, false);
        at(10_000, false);
        assertNull(shown(), "a dialogue or a scene is up: nothing comes");
        at(10_050, true);
        assertEquals("a", shown());
        at(12_050, true);
        at(60_000, false);
        at(61_000, true);
        assertEquals("a", shown(), "the time while the screen was busy does not count");
        at(61_000 + TipQueue.SHOW_MILLIS - 3_000, true);
        assertNull(shown());
    }

    @Test
    void aFrozenGameDoesNotRunTheCardOut() {
        queue.offer("a", "A");
        queue.update(0, true, entry -> started.add(entry.id()));
        queue.update(30_000, true, entry -> started.add(entry.id()));
        assertEquals("a", shown(), "a world loading for half a minute counts as one short step");
        assertTrue(queue.left() > 0.9f);
    }

    @Test
    void theSameCardIsNeverTwiceAndTheLineHasRoomForThree() {
        assertTrue(queue.offer("a", "A"));
        assertFalse(queue.offer("a", "A again"));
        at(0, true);
        assertFalse(queue.offer("a", "A while shown"));
        assertTrue(queue.offer("b", "B"));
        assertTrue(queue.offer("c", "C"));
        assertTrue(queue.offer("d", "D"));
        assertFalse(queue.offer("e", "E"), "three wait already");
    }

    @Test
    void doneWhileWaitingLeavesTheLineDoneWhileShownFadesOut() {
        queue.offer("a", "A");
        queue.offer("b", "B");
        queue.remove("b");
        at(0, true);
        at(1_000, true);
        assertTrue(queue.alpha() > 0.99f);
        queue.remove("a");
        at(1_001, true);
        assertEquals("a", shown(), "it fades out rather than vanishing");
        assertTrue(queue.alpha() < 1);
        at(1_001 + TipQueue.FADE_MILLIS, true);
        assertNull(shown());
        assertEquals(List.of("a"), started, "b, done before its turn, never came");
    }

    @Test
    void doneWhileOutOfSightGoesAtOnce() {
        queue.offer("a", "A");
        at(0, true);
        at(1_000, true);
        queue.remove("a");
        at(1_050, false);
        assertNull(shown(), "the journal tab is open: the journal's card is gone when it closes, no fade-out flash");
        at(3_000, true);
        assertNull(shown());
        assertEquals(List.of("a"), started);
    }

    @Test
    void removeIfReachesTheShownAndTheWaiting() {
        queue.offer("a", "own");
        queue.offer("b", "story");
        queue.offer("c", "own");
        at(0, true);
        queue.removeIf("own"::equals);
        at(TipQueue.FADE_MILLIS * 2, true);
        assertEquals("b", shown());
    }

    @Test
    void clearForgetsEverything() {
        queue.offer("a", "A");
        at(0, true);
        queue.clear();
        assertNull(shown());
        assertTrue(queue.offer("a", "A"));
        assertEquals(0, queue.alpha());
    }
}
