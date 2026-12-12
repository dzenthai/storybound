package dev.dzenthai.storybound.platform;

import java.util.function.BiConsumer;
import net.minecraft.network.FriendlyByteBuf;

/** Registers the mod's packets with {@link PayloadChannel}: which side receives each, its codec and its handler. */
public final class PayloadRegistrar {
    PayloadRegistrar() {}

    public <T extends CustomPacketPayload> PayloadRegistrar playToClient(CustomPacketPayload.Type<T> type,
            StreamCodec<? super FriendlyByteBuf, T> codec, BiConsumer<T, IPayloadContext> handler) {
        PayloadChannel.register(type, codec, handler, true);
        return this;
    }

    public <T extends CustomPacketPayload> PayloadRegistrar playToServer(CustomPacketPayload.Type<T> type,
            StreamCodec<? super FriendlyByteBuf, T> codec, BiConsumer<T, IPayloadContext> handler) {
        PayloadChannel.register(type, codec, handler, false);
        return this;
    }
}
