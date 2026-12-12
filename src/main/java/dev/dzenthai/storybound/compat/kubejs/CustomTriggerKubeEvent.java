package dev.dzenthai.storybound.compat.kubejs;

import dev.latvian.mods.kubejs.player.PlayerEventJS;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

public class CustomTriggerKubeEvent extends PlayerEventJS {
    private final ServerPlayer player;
    private final ResourceLocation id;

    CustomTriggerKubeEvent(ServerPlayer player, ResourceLocation id) {
        this.player = player;
        this.id = id;
    }

    @Override
    public ServerPlayer getEntity() {
        return player;
    }

    public ResourceLocation getId() {
        return id;
    }
}
