package dev.dzenthai.storybound.platform;

import java.util.stream.Stream;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.OnDatapackSyncEvent;

public final class DatapackSync {
    private DatapackSync() {}

    /** The player who joins, or every player after a reload. */
    public static Stream<ServerPlayer> players(OnDatapackSyncEvent event) {
        ServerPlayer player = event.getPlayer();
        return player != null ? Stream.of(player) : event.getPlayerList().getPlayers().stream();
    }
}
