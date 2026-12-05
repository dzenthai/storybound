package dev.dzenthai.storybound.network;

import dev.dzenthai.storybound.Storybound;
import dev.dzenthai.storybound.client.tip.Tips;
import dev.dzenthai.storybound.core.text.ResolvedText;
import java.util.Optional;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** A tip card for the player ({@code show_tip}): its words and, if any, the name of the key it is about. */
public record TipPayload(ResolvedText text, Optional<String> key) implements CustomPacketPayload {
    public static final Type<TipPayload> TYPE = new Type<>(Storybound.id("tip"));
    public static final StreamCodec<RegistryFriendlyByteBuf, TipPayload> STREAM_CODEC = StreamCodec.composite(
            ResolvedText.STREAM_CODEC, TipPayload::text,
            ByteBufCodecs.optional(ByteBufCodecs.STRING_UTF8), TipPayload::key,
            TipPayload::new);

    @Override
    public Type<TipPayload> type() {
        return TYPE;
    }

    public static void handleOnClient(TipPayload payload, IPayloadContext context) {
        Tips.story(payload.text().toComponent(), payload.key());
    }
}
