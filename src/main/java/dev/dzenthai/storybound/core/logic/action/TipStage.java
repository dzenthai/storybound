package dev.dzenthai.storybound.core.logic.action;

import dev.dzenthai.storybound.core.state.QuestProgress;
import dev.dzenthai.storybound.core.state.QuestStatus;
import java.util.Optional;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * The quest, and its stage if any, whose start shows a tip: a {@code show_tip} in a quest's {@code on_start} belongs to
 * the quest while it is active, one in a stage's {@code on_enter} to that stage while the quest is at it. A card waiting
 * for a dialogue or a scene to end goes once what it belongs to is over, so it never tells of a step already done.
 * Actions run later ({@code schedule}) belong to nothing.
 */
public record TipStage(ResourceLocation quest, Optional<String> stage) {
    public static final StreamCodec<RegistryFriendlyByteBuf, TipStage> STREAM_CODEC = StreamCodec.composite(
            ResourceLocation.STREAM_CODEC, TipStage::quest,
            ByteBufCodecs.optional(ByteBufCodecs.STRING_UTF8), TipStage::stage,
            TipStage::new);

    /** What the actions running now belong to; a stack, as a stage's start may move another quest on. */
    private static final ThreadLocal<TipStage> CURRENT = new ThreadLocal<>();

    /** Whether the quest, as the player's progress says, is still where the tip came from. */
    public boolean holds(@Nullable QuestProgress progress) {
        return progress != null && progress.status() == QuestStatus.ACTIVE && (stage.isEmpty() || progress.stage().equals(stage));
    }

    /** What the actions running now belong to, if a quest's or a stage's start runs them. */
    public static Optional<TipStage> current() {
        return Optional.ofNullable(CURRENT.get());
    }

    /** Runs {@code actions} as the start of the quest ({@code stage} null) or of its stage. */
    public static void during(ResourceLocation quest, @Nullable String stage, Runnable actions) {
        runAs(new TipStage(quest, Optional.ofNullable(stage)), actions);
    }

    /**
     * Runs {@code actions} belonging to nothing: a quest's end and its rewards, also when a stage's start ended the
     * quest, so their tips are not taken for that stage's.
     */
    public static void outside(Runnable actions) {
        runAs(null, actions);
    }

    private static void runAs(@Nullable TipStage owner, Runnable actions) {
        TipStage before = CURRENT.get();
        if (owner == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(owner);
        }
        try {
            actions.run();
        } finally {
            if (before == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(before);
            }
        }
    }
}
