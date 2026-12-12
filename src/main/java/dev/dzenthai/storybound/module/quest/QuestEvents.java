package dev.dzenthai.storybound.module.quest;

import dev.dzenthai.storybound.platform.DatapackSync;
import dev.dzenthai.storybound.Storybound;
import dev.dzenthai.storybound.core.CoreDefinitions;
import dev.dzenthai.storybound.core.data.DefinitionType;
import dev.dzenthai.storybound.core.data.ProjectSettings;
import dev.dzenthai.storybound.core.data.StoryProjects;
import dev.dzenthai.storybound.core.data.ValidationIssue;
import dev.dzenthai.storybound.core.data.ValidationService;
import dev.dzenthai.storybound.core.event.PartyEvent;
import dev.dzenthai.storybound.core.logic.Action;
import dev.dzenthai.storybound.core.logic.Conditions;
import dev.dzenthai.storybound.core.logic.LogicOwners;
import dev.dzenthai.storybound.core.logic.References;
import dev.dzenthai.storybound.core.logic.StoryEvents;
import dev.dzenthai.storybound.core.logic.StoryTrace;
import dev.dzenthai.storybound.core.logic.Trigger;
import dev.dzenthai.storybound.core.logic.trigger.Subscription;
import dev.dzenthai.storybound.core.logic.trigger.TriggerDispatcher;
import dev.dzenthai.storybound.core.state.StoryScope;
import dev.dzenthai.storybound.core.state.StoryState;
import dev.dzenthai.storybound.network.ModulesPayload;
import dev.dzenthai.storybound.network.StoryboundNetwork;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.event.OnDatapackSyncEvent;
import net.minecraftforge.event.TagsUpdatedEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.event.TickEvent;
import org.jetbrains.annotations.Nullable;

public final class QuestEvents {
    private static final String SOURCE = Storybound.id("quests").toString();
    /** How often {@code fail_when} is checked; conditions are cheap, but every quest times every player adds up. */
    private static final int FAIL_CHECK_INTERVAL = 20;

    private QuestEvents() {}

    public static void register(IEventBus gameBus) {
        // HIGH, like story events: subscriptions must exist before anything reacts to the finished reload.
        gameBus.addListener(EventPriority.HIGH, QuestEvents::onTagsUpdated);
        // LOW: the client needs the quest definitions before the progress that refers to them.
        gameBus.addListener(EventPriority.LOW, QuestEvents::onDatapackSync);
        gameBus.addListener(QuestEvents::onPartyJoined);
        gameBus.addListener(QuestEvents::onPartyLeft);
        gameBus.addListener(QuestEvents::onServerTick);
        gameBus.addListener((PlayerEvent.PlayerLoggedOutEvent event) -> QuestHints.forget(event.getEntity().getUUID()));
        // Logged in, not data sync: by then the player is in the world, for the actions a reward may run.
        gameBus.addListener((PlayerEvent.PlayerLoggedInEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) {
                QuestRewards.payOwed(player);
            }
        });
        gameBus.addListener((ServerStoppedEvent event) -> QuestHints.reset());
        LogicOwners.register(QuestRegistries.QUESTS, QuestEvents::collectReferences);
        ValidationService.registerValidator(QuestEvents::validate);
    }

    /** Subscribes quest starts and objectives to their triggers; nothing while the module is disabled. */
    public static void rebuild() {
        // The game's own default: the primary story's; only quests from another story with a different setting need entries.
        DifficultyScale primaryScale = DifficultyScale.load(StoryProjects.primaryRoot());
        boolean primaryTracking = ProjectSettings.trackGivenQuests(StoryProjects.primaryRoot());
        Map<Path, DifficultyScale> scales = new HashMap<>();
        Map<ResourceLocation, DifficultyScale> questScales = new HashMap<>();
        Map<Path, Boolean> tracking = new HashMap<>();
        Map<ResourceLocation, Boolean> questTracking = new HashMap<>();
        QuestRegistries.QUESTS.serverStore().all().keySet().forEach(id -> {
            var root = StoryProjects.owner(QuestRegistries.QUESTS, id);
            DifficultyScale scale = scales.computeIfAbsent(root, DifficultyScale::load);
            if (!scale.equals(primaryScale)) {
                questScales.put(id, scale);
            }
            boolean track = tracking.computeIfAbsent(root, ProjectSettings::trackGivenQuests);
            if (track != primaryTracking) {
                questTracking.put(id, track);
            }
        });
        DifficultyScale.setAll(primaryScale, questScales);
        Quests.setTrackGiven(primaryTracking);
        Quests.setProjectTracking(questTracking);
        List<Subscription<?>> subscriptions = new ArrayList<>();
        if (Quests.isEnabled()) {
            QuestRegistries.QUESTS.serverStore().all().forEach((quest, definition) -> {
                definition.start().ifPresent(start -> subscriptions.add(subscribe("quest " + quest + " start", start.trigger(), context -> {
                    String refused = Quests.whyNotStart(context.player(), quest);
                    if (refused != null) {
                        StoryTrace.note(context.player(), "quest " + quest + " start", "skipped: " + refused);
                    } else if (Conditions.check(start.conditions(), context, "quest " + quest + " start")) {
                        Quests.start(context.player(), quest);
                    }
                }, context -> Quests.whyNotStart(context.player(), quest) == null && start.conditions().test(context))));
                for (QuestDefinition.Stage stage : definition.stages()) {
                    for (int i = 0; i < stage.objectives().size(); i++) {
                        int index = i;
                        stage.objectives().get(i).trigger().ifPresent(trigger -> subscriptions.add(subscribe(
                                "quest " + quest + " objective " + stage.id() + "/" + stage.objectiveId(index), trigger,
                                context -> Quests.objectiveTriggered(context, quest, stage.id(), index),
                                context -> Quests.wouldCount(context, quest, stage.id(), index))));
                    }
                }
            });
        }
        TriggerDispatcher.setSubscriptions(SOURCE, subscriptions);
    }

    private static void onTagsUpdated(TagsUpdatedEvent event) {
        if (event.getUpdateCause() == TagsUpdatedEvent.UpdateCause.SERVER_DATA_LOAD) {
            rebuild();
        }
    }

    private static void onDatapackSync(OnDatapackSyncEvent event) {
        DatapackSync.players(event).forEach(player -> {
            StoryboundNetwork.sendToPlayer(player, ModulesPayload.fromConfig());
            // After the migrations (HIGHEST), so a renamed stage is moved, not taken for a lost one.
            Quests.adoptScopes(player);
            Quests.repairStages(player);
            Quests.sync(player);
        });
    }

    // Joining or leaving a party switches which party-scoped quests the player sees; who skipped a completed one is paid.
    private static void onPartyJoined(PartyEvent.Joined event) {
        QuestRewards.payCaughtUp(event);
        syncPlayer(event);
    }

    private static void onPartyLeft(PartyEvent.Left event) {
        syncPlayer(event);
    }

    // The whole party: a newcomer may have brought quests the others now share.
    private static void syncPlayer(PartyEvent event) {
        ServerPlayer player = event.getServer().getPlayerList().getPlayer(event.getPlayer());
        if (player != null) {
            Quests.sync(player);
        }
        for (ServerPlayer member : StoryState.onlinePlayersOf(event.getServer(), StoryScope.PARTY, event.getPartyId())) {
            if (member != player) {
                Quests.sync(member);
            }
        }
    }

    private static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (!Quests.isEnabled() || QuestRegistries.QUESTS.serverStore().all().isEmpty()) {
            return;
        }
        int tick = event.getServer().getTickCount();
        for (ServerPlayer player : List.copyOf(event.getServer().getPlayerList().getPlayers())) {
            // Each player on a tick of their own: a full server spreads the checks over the second instead of a spike.
            if (Math.floorMod(tick + player.getId(), FAIL_CHECK_INTERVAL) == 0) {
                Quests.checkFailures(player);
                Quests.checkItems(player);
                Quests.checkStates(player);
                QuestHints.check(player);
            }
        }
    }

    private static <E> Subscription<E> subscribe(String name, Trigger<E> trigger, Subscription.Listener listener, Subscription.Active active) {
        return new Subscription<>(name, trigger, listener, active);
    }

    /**
     * Checks each quest's own structure (unique stage ids, {@code next} targets, objectives with triggers)
     * and that every definition with logic refers only to existing quests and stages.
     */
    private static void validate(Consumer<ValidationIssue> sink) {
        DefinitionType<QuestDefinition> type = QuestRegistries.QUESTS;
        Map<Path, DifficultyScale> scales = new HashMap<>();
        type.serverStore().all().forEach((id, quest) -> {
            DifficultyScale scale = scales.computeIfAbsent(StoryProjects.owner(type, id), DifficultyScale::load);
            quest.difficulty().ifPresent(difficulty -> {
                if (difficulty.level().isPresent() && scale.level(difficulty).isEmpty()) {
                    sink.accept(ValidationIssue.warning(type.id(), id, "Difficulty '" + difficulty.level().get() + "' is not a level of the scale in project.json"));
                }
                if (scale.style() == DifficultyScale.Style.LEVELS && difficulty.stars().isPresent() && difficulty.stars().get() > scale.levels().size()) {
                    sink.accept(ValidationIssue.warning(type.id(), id, "Difficulty " + difficulty.stars().get() + " has no level of its own: the scale in project.json has "
                            + scale.levels().size() + " levels, so it shows as the last one"));
                }
            });
            Set<String> stageIds = new HashSet<>();
            for (QuestDefinition.Stage stage : quest.stages()) {
                if (stage.id().startsWith("@")) {
                    sink.accept(ValidationIssue.error(type.id(), id, "Stage id '" + stage.id() + "' may not start with '@'"));
                }
                if (!stageIds.add(stage.id())) {
                    sink.accept(ValidationIssue.error(type.id(), id, "Duplicate stage id '" + stage.id() + "'"));
                }
                if (stage.objectives().size() > 1 && stage.objectives().stream().anyMatch(objective -> objective.id().isEmpty())) {
                    sink.accept(ValidationIssue.warning(type.id(), id, "Stage '" + stage.id() + "' has objectives without an 'id': their progress is kept by"
                            + " position, so reordering or removing one moves players' counts to another objective"));
                }
                Set<String> objectiveIds = new HashSet<>();
                for (int i = 0; i < stage.objectives().size(); i++) {
                    if (!objectiveIds.add(stage.objectiveId(i))) {
                        sink.accept(ValidationIssue.error(type.id(), id, "Duplicate objective id '" + stage.objectiveId(i) + "' in stage '" + stage.id() + "'"));
                    }
                    if (stage.objectives().get(i).trigger().isEmpty() && stage.objectives().get(i).items().isEmpty()) {
                        sink.accept(ValidationIssue.error(type.id(), id, "Objective '" + stage.objectiveId(i) + "' in stage '" + stage.id() + "' has neither a trigger nor items"));
                    }
                }
            }
            for (QuestDefinition.Stage stage : quest.stages()) {
                stage.next().ifPresent(next -> {
                    if (!next.equals(QuestDefinition.COMPLETE) && !next.equals(QuestDefinition.FAIL) && !stageIds.contains(next)) {
                        sink.accept(ValidationIssue.error(type.id(), id, "Stage '" + stage.id() + "' leads to unknown stage '" + next + "'"));
                    }
                });
            }
        });
        LogicOwners.walkAll((owner, id) -> unknownQuests(owner, id, sink));
        // A party or world quest's changes fire for everyone online who shares it (see Quests#witnesses).
        CoreDefinitions.EVENTS.serverStore().all().forEach((id, event) -> {
            Optional<ResourceLocation> quest = Optional.empty();
            if (event.trigger() instanceof QuestLogic.StateChanged changed) {
                quest = changed.quest();
            } else if (event.trigger() instanceof QuestLogic.StageChanged changed) {
                quest = changed.quest();
            }
            QuestDefinition definition = quest.map(type.serverStore()::getOrNull).orElse(null);
            if (definition != null && definition.scope() != StoryScope.PLAYER && StoryEvents.runsForEachSharer(event, definition.scope())) {
                List<String> shared = StoryEvents.sharedActions(event.actions());
                if (!shared.isEmpty()) {
                    sink.accept(ValidationIssue.warning(CoreDefinitions.EVENTS.id(), id,
                            StoryEvents.eachSharerWarning("a change of the " + definition.scope().getSerializedName() + " quest " + quest.get(),
                                    definition.scope(), shared)));
                }
            }
        });
        // Migrations rename stages and objectives inside a quest named by its new id.
        CoreDefinitions.MIGRATIONS.serverStore().all().forEach((file, migration) -> {
            migration.stages().forEach((quest, stages) -> {
                QuestDefinition definition = type.serverStore().getOrNull(quest);
                if (definition == null) {
                    sink.accept(ValidationIssue.warning(CoreDefinitions.MIGRATIONS.id(), file, "stages of unknown quest " + quest + " (name it by its new id)"));
                    return;
                }
                stages.forEach((from, to) -> {
                    if (definition.stage(to).isEmpty()) {
                        sink.accept(ValidationIssue.warning(CoreDefinitions.MIGRATIONS.id(), file, "stages " + quest + " " + from + " → " + to + ": the quest has no stage '" + to + "'"));
                    }
                });
            });
            migration.objectives().keySet().stream().filter(quest -> type.serverStore().getOrNull(quest) == null).forEach(quest ->
                    sink.accept(ValidationIssue.warning(CoreDefinitions.MIGRATIONS.id(), file, "objectives of unknown quest " + quest + " (renamed: name it by its new id; deleted: take it out of migrations/" + file.getPath() + ".json)")));
        });
    }

    /** Walks every id a quest's logic refers to. */
    public static void collectReferences(QuestDefinition quest, References references) {
        quest.start().ifPresent(start -> {
            start.trigger().collectReferences(references);
            start.conditions().collectReferences(references);
        });
        quest.failWhen().ifPresent(condition -> condition.collectReferences(references));
        List<Action> actions = new ArrayList<>();
        actions.addAll(quest.onStart());
        actions.addAll(quest.onComplete());
        actions.addAll(quest.onFailed());
        for (QuestDefinition.Stage stage : quest.stages()) {
            actions.addAll(stage.onEnter());
        }
        // A world quest's own actions run once; its rewards, like every quest's, once per player paid.
        References own = quest.scope() == StoryScope.WORLD ? references.once() : references;
        actions.forEach(action -> action.collectReferences(own));
        quest.rewards().actions().forEach(action -> action.collectReferences(references));
        for (QuestDefinition.Stage stage : quest.stages()) {
            for (QuestDefinition.Objective objective : stage.objectives()) {
                objective.trigger().ifPresent(trigger -> trigger.collectReferences(references));
                objective.hints().forEach(hint -> hint.conditions().collectReferences(references));
                objective.conditions().collectReferences(references);
            }
        }
    }

    private static References unknownQuests(DefinitionType<?> owner, ResourceLocation ownerId, Consumer<ValidationIssue> sink) {
        return new References() {
            @Override
            public void quest(ResourceLocation quest, @Nullable String stage) {
                QuestDefinition definition = QuestRegistries.QUESTS.serverStore().getOrNull(quest);
                if (definition == null) {
                    sink.accept(ValidationIssue.error(owner.id(), ownerId, "Unknown quest " + quest));
                } else if (stage != null && definition.stage(stage).isEmpty()) {
                    sink.accept(ValidationIssue.error(owner.id(), ownerId, "Quest " + quest + " has no stage '" + stage + "'"));
                }
            }
        };
    }
}
