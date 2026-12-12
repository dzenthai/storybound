package dev.dzenthai.storybound.platform;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.RegistryAccess;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

/** Client-only lookups, in a class of their own so a dedicated server never loads it. */
final class ClientPlatform {
    private ClientPlatform() {}

    static @Nullable RegistryAccess registryAccess() {
        ClientPacketListener connection = Minecraft.getInstance().getConnection();
        return connection != null ? connection.registryAccess() : null;
    }

    static @Nullable Player player() {
        return Minecraft.getInstance().player;
    }

    static void sendToServer(net.minecraft.network.protocol.Packet<?> packet) {
        ClientPacketListener connection = Minecraft.getInstance().getConnection();
        if (connection != null) {
            connection.send(packet);
        }
    }
}
