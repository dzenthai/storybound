package dev.dzenthai.storybound.core.logic;

import dev.dzenthai.storybound.core.CoreDefinitions;
import dev.dzenthai.storybound.core.data.ValidationService;
import dev.dzenthai.storybound.core.logic.trigger.TriggerEvents;
import dev.dzenthai.storybound.core.state.StoryMigrations;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.event.TagsUpdatedEvent;

public final class LogicEvents {
    private LogicEvents() {}

    public static void register(IEventBus gameBus) {
        // HIGH: subscriptions must be in place before anything reacts to the finished reload.
        gameBus.addListener(EventPriority.HIGH, LogicEvents::onTagsUpdated);
        TriggerEvents.register(gameBus);
        StoryMigrations.registerKeyPrefix(StoryEvents.ONCE_PREFIX, StoryMigrations.Kind.EVENTS, 0);
        ScheduledActions.register(gameBus);
        LogicOwners.register(CoreDefinitions.EVENTS, StoryEvents::collectReferences);
        ValidationService.registerValidator(StoryEvents::validate);
    }

    private static void onTagsUpdated(TagsUpdatedEvent event) {
        if (event.getUpdateCause() == TagsUpdatedEvent.UpdateCause.SERVER_DATA_LOAD) {
            StoryEvents.rebuild();
        }
    }
}
