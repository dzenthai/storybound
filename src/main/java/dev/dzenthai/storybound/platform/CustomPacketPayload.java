package dev.dzenthai.storybound.platform;

import net.minecraft.resources.ResourceLocation;

/** A packet of the mod: a record with its {@link Type}, sent through {@link PacketDistributor}. */
public interface CustomPacketPayload {
    Type<? extends CustomPacketPayload> type();

    record Type<T extends CustomPacketPayload>(ResourceLocation id) {}
}
