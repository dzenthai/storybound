package dev.dzenthai.storybound.network;

import dev.dzenthai.storybound.Storybound;
import dev.dzenthai.storybound.module.dialogue.NpcBindings;
import io.netty.buffer.ByteBuf;
import dev.dzenthai.storybound.platform.ByteBufCodecs;
import dev.dzenthai.storybound.platform.StreamCodec;
import dev.dzenthai.storybound.platform.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import dev.dzenthai.storybound.platform.IPayloadContext;

/**
 * Client intent: the player pressed the talk key while looking at this entity. The server checks the entity is
 * within reach before anything happens.
 */
public record TalkPayload(int entityId) implements CustomPacketPayload {
    public static final Type<TalkPayload> TYPE = new Type<>(Storybound.id("talk"));
    public static final StreamCodec<ByteBuf, TalkPayload> STREAM_CODEC = ByteBufCodecs.VAR_INT.map(TalkPayload::new, TalkPayload::entityId);

    @Override
    public Type<TalkPayload> type() {
        return TYPE;
    }

    public static void handleOnServer(TalkPayload payload, IPayloadContext context) {
        if (context.player() instanceof ServerPlayer player) {
            NpcBindings.talkRequested(player, payload.entityId());
        }
    }
}
