package dev.dzenthai.storybound.platform;

import net.minecraft.world.entity.player.Player;

/** What a packet handler knows: who sent it (on the server) or the local player (on the client). */
public interface IPayloadContext {
    Player player();

    /** Runs on the game's main thread; handlers already run there, so this runs at once. */
    void enqueueWork(Runnable task);
}
