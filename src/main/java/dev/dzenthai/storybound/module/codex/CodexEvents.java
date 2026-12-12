package dev.dzenthai.storybound.module.codex;

import dev.dzenthai.storybound.platform.DatapackSync;
import dev.dzenthai.storybound.Storybound;
import dev.dzenthai.storybound.core.data.DefinitionType;
import dev.dzenthai.storybound.core.data.ValidationIssue;
import dev.dzenthai.storybound.core.data.ValidationService;
import dev.dzenthai.storybound.core.logic.LogicOwners;
import dev.dzenthai.storybound.core.logic.References;
import dev.dzenthai.storybound.core.logic.StoryContext;
import dev.dzenthai.storybound.core.logic.Trigger;
import dev.dzenthai.storybound.core.logic.TriggerType;
import dev.dzenthai.storybound.core.logic.EntitySelector;
import dev.dzenthai.storybound.core.logic.trigger.BuiltinTriggers;
import dev.dzenthai.storybound.core.logic.trigger.CoreTriggers;
import dev.dzenthai.storybound.core.logic.trigger.Subscription;
import dev.dzenthai.storybound.core.logic.trigger.TriggerDispatcher;
import dev.dzenthai.storybound.module.document.DocumentLogic;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Unit;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.event.OnDatapackSyncEvent;
import net.minecraftforge.event.TagsUpdatedEvent;

public final class CodexEvents {
    private static final String SOURCE = Storybound.id("codex").toString();

    private CodexEvents() {}

    public static void register(IEventBus gameBus) {
        gameBus.addListener(EventPriority.HIGH, CodexEvents::onTagsUpdated);
        // LOW: the client needs the entries before the progress that refers to them.
        gameBus.addListener(EventPriority.LOW, CodexEvents::onDatapackSync);
        LogicOwners.register(CodexRegistries.CODEX, CodexEvents::collectReferences);
        ValidationService.registerValidator(CodexEvents::validate);
    }

    /**
     * The unlock sources are ordinary triggers: {@code seen} is {@code entity_seen}, {@code killed} is a shared
     * {@code entity_killed}, {@code observed:<seconds>} is {@code observed}, {@code read:<doc>} is {@code document_read}. One subscription per entry and source,
     * so a sighting is counted once however many sections wait for it.
     */
    public static void rebuild() {
        List<Subscription<?>> subscriptions = new ArrayList<>();
        if (Codex.isEnabled()) {
            CodexRegistries.CODEX.serverStore().all().forEach((entry, definition) -> {
                Set<Unlock.Source> sources = new LinkedHashSet<>();
                definition.sections().forEach(section -> sources.addAll(section.unlock().on()));
                if (definition.showKills() && definition.entity().isPresent()) {
                    // Kills are counted for "Killed: N" even when no section opens on them.
                    sources.add(Unlock.Source.KILLED);
                }
                for (Unlock.Source source : sources) {
                    Trigger<?> trigger = null;
                    if (source instanceof Unlock.Source.Seen) {
                        trigger = definition.entity().<Trigger<?>>map(set -> new CoreTriggers.EntitySeen(Optional.of(EntitySelector.ofTypes(set)))).orElse(null);
                    } else if (source instanceof Unlock.Source.Killed) {
                        trigger = definition.entity().<Trigger<?>>map(set -> new CoreTriggers.EntityKilled(Optional.of(EntitySelector.ofTypes(set)), true, false)).orElse(null);
                    } else if (source instanceof Unlock.Source.Visited) {
                        trigger = definition.place().filter(place -> !place.isEmpty()).<Trigger<?>>map(PlaceVisited::new).orElse(null);
                    } else if (source instanceof Unlock.Source.Read read) {
                        trigger = new DocumentLogic.Read(Optional.of(read.document()), false);
                    } else if (source instanceof Unlock.Source.Observed observed) {
                        trigger = definition.entity().<Trigger<?>>map(set -> CoreTriggers.Observed.of(
                                EntitySelector.ofTypes(set), observed.seconds())).orElse(null);
                    }
                    if (trigger != null) {
                        subscriptions.add(subscribe("codex " + entry + " " + source, trigger, entry, source));
                    }
                }
            });
        }
        TriggerDispatcher.setSubscriptions(SOURCE, subscriptions);
    }

    private static <E> Subscription<E> subscribe(String name, Trigger<E> trigger, ResourceLocation entry, Unlock.Source source) {
        return new Subscription<>(name, trigger, context -> Codex.observed(context, entry, source), context -> Codex.wouldOpen(context, entry, source));
    }

    private static void onTagsUpdated(TagsUpdatedEvent event) {
        if (event.getUpdateCause() == TagsUpdatedEvent.UpdateCause.SERVER_DATA_LOAD) {
            rebuild();
        }
    }

    private static void onDatapackSync(OnDatapackSyncEvent event) {
        DatapackSync.players(event).forEach(player -> {
            Codex.catchUpReads(player);
            Codex.sync(player);
        });
    }

    /** The place, conditions, and documents of every section's unlock. */
    public static void collectReferences(CodexDefinition definition, References references) {
        definition.place().ifPresent(place -> references.place(place.worldPlace()));
        for (CodexDefinition.Section section : definition.sections()) {
            collectReferences(section.unlock(), references);
        }
    }

    public static void collectReferences(Unlock unlock, References references) {
        unlock.conditions().collectReferences(references);
        for (Unlock.Source source : unlock.on()) {
            if (source instanceof Unlock.Source.Read read) {
                references.document(read.document());
            }
        }
    }

    /** Each entry's sections (ids, sources that need an entity) and references to entries everywhere. */
    private static void validate(Consumer<ValidationIssue> sink) {
        DefinitionType<CodexDefinition> type = CodexRegistries.CODEX;
        type.serverStore().all().forEach((id, entry) -> {
            if (entry.sections().isEmpty()) {
                sink.accept(ValidationIssue.error(type.id(), id, "Has no sections"));
            }
            if (entry.place().isPresent() && entry.place().get().isEmpty()) {
                sink.accept(ValidationIssue.warning(type.id(), id, "'place' has no dimension, biome, structure, poi or area"));
            }
            Set<String> ids = new HashSet<>();
            for (CodexDefinition.Section section : entry.sections()) {
                if (!ids.add(section.id())) {
                    sink.accept(ValidationIssue.error(type.id(), id, "Duplicate section id '" + section.id() + "'"));
                }
                if (section.unlock().on().isEmpty()) {
                    sink.accept(ValidationIssue.error(type.id(), id, "Section '" + section.id() + "' has no unlock source; use \"manual\" for actions and commands"));
                }
                boolean needsEntity = section.unlock().on().stream().anyMatch(source -> source instanceof Unlock.Source.Seen || source instanceof Unlock.Source.Killed
                        || source instanceof Unlock.Source.Observed);
                if (needsEntity && entry.entity().isEmpty()) {
                    sink.accept(ValidationIssue.error(type.id(), id, "Section '" + section.id() + "' opens on seen, killed or observed, but the entry has no 'entity'"));
                }
                boolean needsPlace = section.unlock().on().stream().anyMatch(source -> source instanceof Unlock.Source.Visited);
                if (needsPlace && (entry.place().isEmpty() || entry.place().get().isEmpty())) {
                    sink.accept(ValidationIssue.error(type.id(), id, "Section '" + section.id() + "' opens on visited, but the entry has no 'place'"));
                }
            }
        });
        LogicOwners.walkAll((owner, ownerId) -> new References() {
            @Override
            public void codex(ResourceLocation entry, String section) {
                CodexDefinition definition = type.serverStore().getOrNull(entry);
                if (definition == null) {
                    sink.accept(ValidationIssue.error(owner.id(), ownerId, "Unknown Codex entry " + entry));
                } else if (section != null && definition.section(section).isEmpty()) {
                    sink.accept(ValidationIssue.error(owner.id(), ownerId, "Codex entry " + entry + " has no section '" + section + "'"));
                }
            }
        });
    }

    /** Internal trigger fired when a player enters a Codex entry's {@code place}; polled via {@link TriggerDispatcher#tickAreas}. */
    private record PlaceVisited(CodexDefinition.Place place) implements CoreTriggers.Entered {
        @Override
        public TriggerType<?, Unit> type() {
            return BuiltinTriggers.AREA_ENTERED.get();
        }

        @Override
        public boolean fireOnLogin() {
            return true;
        }

        @Override
        public boolean matches(StoryContext context, Unit event) {
            return place.matches(context.player());
        }
    }
}
