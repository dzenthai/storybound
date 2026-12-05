package dev.dzenthai.storybound.core.logic.action;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.dzenthai.storybound.core.state.QuestProgress;
import dev.dzenthai.storybound.core.state.QuestStatus;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

class TipStageTest {
    private static final ResourceLocation ROAD = ResourceLocation.fromNamespaceAndPath("mypack", "road_home");
    private static final ResourceLocation OTHER = ResourceLocation.fromNamespaceAndPath("mypack", "other");

    @Test
    void aStageTipHoldsOnlyWhileTheQuestIsAtThatStage() {
        TipStage waiting = new TipStage(ROAD, Optional.of("wait_evening"));
        QuestProgress there = QuestProgress.started("wait_evening");
        assertTrue(waiting.holds(there), "at its stage");
        assertFalse(waiting.holds(there.withStage("feast")), "moved on to the next stage");
        assertFalse(waiting.holds(there.withStatus(QuestStatus.COMPLETED)), "the quest done (entered and left in one go)");
        assertFalse(waiting.holds(there.withStatus(QuestStatus.FAILED)), "the quest failed");
        assertFalse(waiting.holds(null), "the quest forgotten");
    }

    @Test
    void aQuestStartTipHoldsWhileTheQuestIsActive() {
        TipStage start = new TipStage(ROAD, Optional.empty());
        QuestProgress active = QuestProgress.started("first");
        assertTrue(start.holds(active));
        assertTrue(start.holds(active.withStage("second")), "any stage of the active quest");
        assertFalse(start.holds(active.withStatus(QuestStatus.COMPLETED)));
    }

    @Test
    void actionsBelongToTheInnermostStartAndAnEndToNothing() {
        AtomicReference<Optional<TipStage>> inner = new AtomicReference<>();
        AtomicReference<Optional<TipStage>> end = new AtomicReference<>();
        AtomicReference<Optional<TipStage>> after = new AtomicReference<>();
        assertEquals(Optional.empty(), TipStage.current(), "nothing outside a start");
        TipStage.during(ROAD, "wait_evening", () -> {
            // The stage's start moves another quest on: that quest's stage starts inside it.
            TipStage.during(OTHER, "next", () -> inner.set(TipStage.current()));
            // And ends its own quest: the end belongs to no stage.
            TipStage.outside(() -> end.set(TipStage.current()));
            after.set(TipStage.current());
        });
        assertEquals(Optional.of(new TipStage(OTHER, Optional.of("next"))), inner.get());
        assertEquals(Optional.empty(), end.get());
        assertEquals(Optional.of(new TipStage(ROAD, Optional.of("wait_evening"))), after.get(), "back to the outer start");
        assertEquals(Optional.empty(), TipStage.current(), "and to nothing at the end");
    }

    @Test
    void aStartThatThrowsLeavesNothingBehind() {
        try {
            TipStage.during(ROAD, null, () -> {
                throw new IllegalStateException("an action failed");
            });
        } catch (IllegalStateException expected) {
            // The actions' failure is the caller's to report.
        }
        assertEquals(Optional.empty(), TipStage.current());
    }
}
