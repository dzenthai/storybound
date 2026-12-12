package dev.dzenthai.storybound.network;

import dev.dzenthai.storybound.Storybound;
import io.netty.buffer.ByteBuf;
import java.util.Optional;
import dev.dzenthai.storybound.platform.ByteBufCodecs;
import dev.dzenthai.storybound.platform.StreamCodec;
import dev.dzenthai.storybound.platform.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import dev.dzenthai.storybound.platform.IPayloadContext;

/** The story's track the player should hear now; empty for vanilla's own music (see {@code StoryMusic}). */
public record MusicPayload(Optional<ResourceLocation> track) implements CustomPacketPayload {
    public static final Type<MusicPayload> TYPE = new Type<>(Storybound.id("music"));
    public static final StreamCodec<ByteBuf, MusicPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.optional(ByteBufCodecs.RESOURCE_LOCATION), MusicPayload::track, MusicPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handleOnClient(MusicPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> dev.dzenthai.storybound.client.sound.ClientStoryMusic.play(payload.track()));
    }
}
