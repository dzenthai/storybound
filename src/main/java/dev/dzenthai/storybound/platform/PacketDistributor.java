package dev.dzenthai.storybound.platform;

import net.minecraft.server.level.ServerPlayer;

/** Sends the mod's packets. */
public final class PacketDistributor {
    private PacketDistributor() {}

    public static void sendToServer(CustomPacketPayload payload) {
        PayloadChannel.sendToServer(payload);
    }

    public static void sendToPlayer(ServerPlayer player, CustomPacketPayload payload) {
        PayloadChannel.sendToPlayer(player, payload);
    }
}
