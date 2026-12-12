package dev.dzenthai.storybound.core.state;

import dev.dzenthai.storybound.platform.DatapackSync;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.event.OnDatapackSyncEvent;

public final class StateEvents {
    private StateEvents() {}

    public static void register(IEventBus gameBus) {
        // LOW: the client must receive flag declarations before their values.
        gameBus.addListener(EventPriority.LOW, StateEvents::onDatapackSync);
        StoryMigrations.register(gameBus);
    }

    // On login only to that player, after /reload to everyone: the set of sync flags may have changed.
    private static void onDatapackSync(OnDatapackSyncEvent event) {
        DatapackSync.players(event).forEach(StateSync::sendFull);
    }
}
