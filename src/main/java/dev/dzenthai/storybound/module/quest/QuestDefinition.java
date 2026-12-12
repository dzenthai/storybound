package dev.dzenthai.storybound.module.quest;

import com.mojang.datafixers.util.Either;
import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.dzenthai.storybound.Storybound;
import dev.dzenthai.storybound.core.data.StoryIds;
import dev.dzenthai.storybound.core.logic.Action;
import dev.dzenthai.storybound.core.logic.Condition;
import dev.dzenthai.storybound.core.notify.NotifyKind;
import dev.dzenthai.storybound.core.logic.ItemMatcher;
import dev.dzenthai.storybound.core.logic.LogicCodecs;
import dev.dzenthai.storybound.core.logic.Trigger;
import dev.dzenthai.storybound.core.logic.condition.LogicConditions;
import dev.dzenthai.storybound.core.state.QuestProgress;
import dev.dzenthai.storybound.core.state.QuestStatus;
import dev.dzenthai.storybound.core.state.StoryScope;
import dev.dzenthai.storybound.core.text.StoryText;
import java.util.List;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;
import dev.dzenthai.storybound.platform.Codecs;

/**
 * {@code data/<ns>/storybound/quests/<path>.json}: a story record with a status and stages.
 *
 * @param onComplete story effects, run once (in the context of the player who finished it)
 * @param rewards    for every online player sharing the quest, so each party member is paid: given at once or claimed in the Journal (see {@link QuestRewards})
 * @param announce   JSON {@code notify}: show toasts when the quest starts, advances and ends
 * @param repeatable the quest may be started again after it ends
 * @param difficulty shown in the Journal, on the scale the modpack picks in {@code project.json}
 * @param timeLimit  seconds of game time from the start; then the quest fails
 * @param screenText words on the screen when it starts, is completed and fails, under its title (see {@link ScreenText})
 */
public record QuestDefinition(ResourceLocation category, StoryScope scope, StoryText title, Optional<StoryText> description,
                              Texts text, Optional<Start> start, List<Stage> stages, Optional<Condition> failWhen,
                              List<Action> onStart, List<Action> onComplete, List<Action> onFailed, QuestRewards.Rewards rewards,
                              boolean announce, Optional<Repeatable> repeatable, Optional<Difficulty> difficulty, Optional<Double> timeLimit,
                              ScreenText screenText) {
    public static final String COMPLETE = "@complete";
    public static final String FAIL = "@fail";

    // A record codec takes at most 16 fields: the rest is paired with it.
    private static final MapCodec<QuestDefinition> FIELDS = RecordCodecBuilder.mapCodec(instance -> instance.group(
            Codecs.optionalFieldOf(StoryIds.CODEC, "category", Storybound.id("side")).forGetter(QuestDefinition::category),
            Codecs.optionalFieldOf(StoryScope.CODEC, "scope", StoryScope.PLAYER).forGetter(QuestDefinition::scope),
            StoryText.CODEC.fieldOf("title").forGetter(QuestDefinition::title),
            Codecs.optionalFieldOf(StoryText.CODEC, "description").forGetter(QuestDefinition::description),
            Codecs.optionalFieldOf(Texts.CODEC, "text", Texts.EMPTY).forGetter(QuestDefinition::text),
            Codecs.optionalFieldOf(Start.CODEC, "start").forGetter(QuestDefinition::start),
            Codecs.optionalFieldOf(Stage.CODEC.listOf(), "stages", List.of()).forGetter(QuestDefinition::stages),
            Codecs.optionalFieldOf(LogicCodecs.CONDITION, "fail_when").forGetter(QuestDefinition::failWhen),
            Codecs.optionalFieldOf(LogicCodecs.ACTIONS, "on_start", List.of()).forGetter(QuestDefinition::onStart),
            Codecs.optionalFieldOf(LogicCodecs.ACTIONS, "on_complete", List.of()).forGetter(QuestDefinition::onComplete),
            Codecs.optionalFieldOf(LogicCodecs.ACTIONS, "on_failed", List.of()).forGetter(QuestDefinition::onFailed),
            Codecs.optionalFieldOf(QuestRewards.Rewards.CODEC, "rewards", QuestRewards.Rewards.NONE).forGetter(QuestDefinition::rewards),
            Codecs.optionalFieldOf(Codec.BOOL, "notify", true).forGetter(QuestDefinition::announce),
            Codecs.optionalFieldOf(Repeatable.CODEC, "repeatable").forGetter(QuestDefinition::repeatable),
            Codecs.optionalFieldOf(Difficulty.CODEC, "difficulty").forGetter(QuestDefinition::difficulty),
            Codecs.optionalFieldOf(Codec.doubleRange(1, 10_000_000), "time_limit").forGetter(QuestDefinition::timeLimit)
    ).apply(instance, (category, scope, title, description, text, start, stages, failWhen, onStart, onComplete, onFailed, rewards,
            announce, repeatable, difficulty, timeLimit) -> new QuestDefinition(category, scope, title, description, text, start, stages,
            failWhen, onStart, onComplete, onFailed, rewards, announce, repeatable, difficulty, timeLimit, ScreenText.EMPTY)));

    public static final Codec<QuestDefinition> CODEC = Codec.mapPair(FIELDS, Codecs.optionalFieldOf(ScreenText.CODEC, "screen_text", ScreenText.EMPTY))
            .xmap(pair -> pair.getFirst().with(pair.getSecond()), quest -> Pair.of(quest, quest.screenText())).codec();

    public Optional<Stage> stage(String id) {
        for (Stage stage : stages) {
            if (stage.id().equals(id)) {
                return Optional.of(stage);
            }
        }
        return Optional.empty();
    }

    public Optional<String> firstStage() {
        return stages.isEmpty() ? Optional.empty() : Optional.of(stages.get(0).id());
    }

    /** Where a finished stage leads: its {@code next}, else the following stage, else completion. */
    public String nextAfter(Stage stage) {
        if (stage.next().isPresent()) {
            return stage.next().get();
        }
        int index = stages.indexOf(stage);
        return index >= 0 && index + 1 < stages.size() ? stages.get(index + 1).id() : COMPLETE;
    }

    /** What clients receive: texts, stages and objective counts; no triggers, conditions or actions. */
    QuestDefinition clientView() {
        return new QuestDefinition(category, scope, title, description, text, Optional.empty(),
                stages.stream().map(Stage::clientView).toList(), Optional.empty(), List.of(), List.of(), List.of(), rewards.clientView(), announce,
                repeatable, difficulty, timeLimit, screenText);
    }

    QuestDefinition with(ScreenText screenText) {
        return new QuestDefinition(category, scope, title, description, text, start, stages, failWhen, onStart, onComplete, onFailed, rewards,
                announce, repeatable, difficulty, timeLimit, screenText);
    }

    /**
     * {@code screen_text}: words in the middle of the screen, the game's own title and subtitle, the quest's title big
     * and these under it, when it starts (and is taken up again), is completed and fails; each only where written, and
     * written empty ({@code ""}) the title alone. They are besides the toast, which says what happened, and shown
     * whatever {@code notify} says, to every player sharing the quest.
     */
    public record ScreenText(Optional<StoryText> started, Optional<StoryText> completed, Optional<StoryText> failed) {
        public static final ScreenText EMPTY = new ScreenText(Optional.empty(), Optional.empty(), Optional.empty());
        public static final Codec<ScreenText> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codecs.optionalFieldOf(StoryText.CODEC, "started").forGetter(ScreenText::started),
                Codecs.optionalFieldOf(StoryText.CODEC, "completed").forGetter(ScreenText::completed),
                Codecs.optionalFieldOf(StoryText.CODEC, "failed").forGetter(ScreenText::failed)
        ).apply(instance, ScreenText::new));

        /** The words for what happened: started, completed or failed; none for an advance. */
        public Optional<StoryText> on(NotifyKind kind) {
            return switch (kind) {
                case QUEST_STARTED -> started;
                case QUEST_COMPLETED -> completed;
                case QUEST_FAILED -> failed;
                default -> Optional.empty();
            };
        }
    }

    /**
     * {@code "repeatable": { "cooldown": 1200, "times": 5 }} or {@code "repeatable": true}: after the quest is completed
     * or failed, its start trigger starts it again once {@code cooldown} seconds of game time have passed, at most
     * {@code times} completions in all.
     */
    public record Repeatable(double cooldown, Optional<Integer> times) {
        private static final Codec<Repeatable> OBJECT = RecordCodecBuilder.create(instance -> instance.group(
                Codecs.optionalFieldOf(Codec.doubleRange(0, 10_000_000), "cooldown", 0d).forGetter(Repeatable::cooldown),
                Codecs.optionalFieldOf(Codec.intRange(1, 1_000_000), "times").forGetter(Repeatable::times)
        ).apply(instance, Repeatable::new));
        public static final Codec<Repeatable> CODEC = Codecs.either(Codec.BOOL, OBJECT).comapFlatMap(
                either -> either.map(flag -> flag ? DataResult.success(new Repeatable(0, Optional.empty()))
                        : DataResult.error(() -> "Leave 'repeatable' out instead of false"), DataResult::success),
                repeatable -> repeatable.cooldown() == 0 && repeatable.times().isEmpty() ? Either.left(true) : Either.right(repeatable));

        public long cooldownTicks() {
            return Math.round(cooldown * 20);
        }
    }

    /** {@code "difficulty": 3} (stars) or {@code "difficulty": "hard"} (a level of the modpack's scale). */
    public record Difficulty(Optional<Integer> stars, Optional<String> level) {
        public static final Codec<Difficulty> CODEC = Codecs.either(Codec.intRange(1, DifficultyScale.MAX_STARS), Codec.STRING).xmap(
                either -> either.map(stars -> new Difficulty(Optional.of(stars), Optional.empty()), level -> new Difficulty(Optional.empty(), Optional.of(level))),
                difficulty -> difficulty.stars().<Either<Integer, String>>map(Either::left).orElseGet(() -> Either.right(difficulty.level().orElse(""))));
    }

    /** Description per status, shown above the stage log. */
    public record Texts(Optional<StoryText> active, Optional<StoryText> completed, Optional<StoryText> failed) {
        public static final Texts EMPTY = new Texts(Optional.empty(), Optional.empty(), Optional.empty());
        public static final Codec<Texts> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codecs.optionalFieldOf(StoryText.CODEC, "active").forGetter(Texts::active),
                Codecs.optionalFieldOf(StoryText.CODEC, "completed").forGetter(Texts::completed),
                Codecs.optionalFieldOf(StoryText.CODEC, "failed").forGetter(Texts::failed)
        ).apply(instance, Texts::new));

        public Optional<StoryText> forStatus(QuestStatus status) {
            return switch (status) {
                case ACTIVE -> active;
                case COMPLETED -> completed;
                case FAILED -> failed;
            };
        }
    }

    /** Starts the quest for the player when the trigger fires and the conditions pass. */
    public record Start(Trigger<?> trigger, Condition conditions) {
        public static final Codec<Start> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                LogicCodecs.TRIGGER.fieldOf("trigger").forGetter(Start::trigger),
                Codecs.optionalFieldOf(LogicCodecs.CONDITION, "conditions", LogicConditions.ALWAYS).forGetter(Start::conditions)
        ).apply(instance, Start::new));
    }

    /**
     * @param log  the stage's entry in the quest's story, shown from the moment the stage is reached (Witcher-style)
     * @param next      a stage id, {@code @complete} or {@code @fail}; omitted means the following stage
     * @param waypoints static waypoints shown while the quest is at this stage
     */
    public record Stage(String id, Optional<StoryText> log, List<Objective> objectives, Optional<String> next, List<Action> onEnter,
                        List<ResourceLocation> waypoints, Optional<ResourceLocation> music) {
        public static final Codec<Stage> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("id").forGetter(Stage::id),
                Codecs.optionalFieldOf(StoryText.CODEC, "log").forGetter(Stage::log),
                Codecs.optionalFieldOf(Objective.CODEC.listOf(), "objectives", List.of()).forGetter(Stage::objectives),
                Codecs.optionalFieldOf(Codec.STRING, "next").forGetter(Stage::next),
                Codecs.optionalFieldOf(LogicCodecs.ACTIONS, "on_enter", List.of()).forGetter(Stage::onEnter),
                Codecs.optionalFieldOf(ResourceLocation.CODEC.listOf(), "waypoints", List.of()).forGetter(Stage::waypoints),
                // Played while this is the stage of the player's tracked quest (see StoryMusic).
                Codecs.optionalFieldOf(ResourceLocation.CODEC, "music").forGetter(Stage::music)
        ).apply(instance, Stage::new));

        /** An objective's id, or its position when it has none. */
        public String objectiveId(int index) {
            return objectives.get(index).id().orElse(String.valueOf(index));
        }

        /** Every required objective has reached its count; a stage without required objectives waits for an action. */
        public boolean isComplete(QuestProgress progress) {
            boolean anyRequired = false;
            for (int i = 0; i < objectives.size(); i++) {
                Objective objective = objectives.get(i);
                if (objective.optional()) {
                    continue;
                }
                anyRequired = true;
                if (progress.count(objectiveId(i)) < objective.count()) {
                    return false;
                }
            }
            return anyRequired;
        }

        Stage clientView() {
            return new Stage(id, log, objectives.stream().map(Objective::clientView).toList(), next, List.of(), waypoints, music);
        }
    }

    /**
     * @param trigger required on the server (the validator reports a missing one); stripped for clients
     * @param text    the line shown in the quest view and on the HUD
     * @param hint    shown under the objective in the Quests tab until the objective is done
     */
    /**
     * @param items      {@code count} items to have (or, with {@code consume}, to hand in); without a trigger they are
     *                   looked at every second, with one when it fires
     * @param sinceStage only the trigger firing while the objective is current counts; otherwise a trigger announcing a
     *                   state ({@link Trigger#stateKind()}) also counts when that state already holds (see
     *                   {@code Quests.checkStates})
     */
    public record Objective(Optional<String> id, Optional<Trigger<?>> trigger, Condition conditions, int count,
                            Optional<StoryText> text, boolean hidden, boolean optional, Optional<StoryText> hint, Optional<Items> items,
                            List<Hint> hints, boolean sinceStage) {
        public static final Codec<Objective> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codecs.optionalFieldOf(Codec.STRING, "id").forGetter(Objective::id),
                Codecs.optionalFieldOf(LogicCodecs.TRIGGER, "trigger").forGetter(Objective::trigger),
                Codecs.optionalFieldOf(LogicCodecs.CONDITION, "conditions", LogicConditions.ALWAYS).forGetter(Objective::conditions),
                Codecs.optionalFieldOf(Codec.intRange(1, 100_000), "count", 1).forGetter(Objective::count),
                Codecs.optionalFieldOf(StoryText.CODEC, "text").forGetter(Objective::text),
                Codecs.optionalFieldOf(Codec.BOOL, "hidden", false).forGetter(Objective::hidden),
                Codecs.optionalFieldOf(Codec.BOOL, "optional", false).forGetter(Objective::optional),
                Codecs.optionalFieldOf(StoryText.CODEC, "hint").forGetter(Objective::hint),
                Codecs.optionalFieldOf(Items.CODEC, "items").forGetter(Objective::items),
                Codecs.optionalFieldOf(Hint.CODEC.listOf(), "hints", List.of()).forGetter(Objective::hints),
                Codecs.optionalFieldOf(Codec.BOOL, "since_stage", false).forGetter(Objective::sinceStage)
        ).apply(instance, Objective::new));

        public Objective(Optional<String> id, Optional<Trigger<?>> trigger, Condition conditions, int count,
                         Optional<StoryText> text, boolean hidden, boolean optional) {
            this(id, trigger, conditions, count, text, hidden, optional, Optional.empty(), Optional.empty(), List.of(), false);
        }

        Objective clientView() {
            // The items stay: the Journal and JEI show what the objective asks for.
            return new Objective(id, Optional.empty(), LogicConditions.ALWAYS, count, text, hidden, optional, hint, items,
                    hints.stream().map(Hint::clientView).toList(), sinceStage);
        }
    }

    /**
     * {@code { "text": "mypack.hint.wait_night", "conditions": { "type": "time", "period": "day" }, "after": 300 }}: shown under
     * the objective while its conditions hold and, with {@code after}, once the objective has not moved for that many
     * seconds (the player is stuck). The server decides which hints show (see {@link QuestHints}); clients get the texts.
     */
    public record Hint(StoryText text, Condition conditions, Optional<Double> after) {
        public static final Codec<Hint> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                StoryText.CODEC.fieldOf("text").forGetter(Hint::text),
                Codecs.optionalFieldOf(LogicCodecs.CONDITION, "conditions", LogicConditions.ALWAYS).forGetter(Hint::conditions),
                Codecs.optionalFieldOf(Codec.doubleRange(1, 86_400), "after").forGetter(Hint::after)
        ).apply(instance, Hint::new));

        Hint clientView() {
            return new Hint(text, LogicConditions.ALWAYS, after);
        }
    }

    /**
     * {@code "items": { "item": "minecraft:leather", "consume": true }}: the objective's {@code count} items. Without
     * {@code consume} it counts what the player holds (also what was there before the stage), never going back down;
     * with it the items are handed in as they come, taken from the inventory.
     */
    public record Items(ItemMatcher matcher, boolean consume) {
        public static final Codec<Items> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                ItemMatcher.MAP_CODEC.forGetter(Items::matcher),
                Codecs.optionalFieldOf(Codec.BOOL, "consume", false).forGetter(Items::consume)
        ).apply(instance, Items::new));
    }
}
