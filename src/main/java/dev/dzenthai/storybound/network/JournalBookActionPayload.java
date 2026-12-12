package dev.dzenthai.storybound.network;

import dev.dzenthai.storybound.Storybound;
import dev.dzenthai.storybound.module.journal.JournalBooks;
import io.netty.buffer.ByteBuf;
import dev.dzenthai.storybound.platform.ByteBufCodecs;
import dev.dzenthai.storybound.platform.StreamCodec;
import dev.dzenthai.storybound.platform.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import dev.dzenthai.storybound.platform.IPayloadContext;

/** Client intent from the Journal: read a kept signed book ({@code remove} false), or take it out. */
public record JournalBookActionPayload(String key, boolean remove) implements CustomPacketPayload {
    public static final Type<JournalBookActionPayload> TYPE = new Type<>(Storybound.id("journal_book_action"));
    public static final StreamCodec<ByteBuf, JournalBookActionPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, JournalBookActionPayload::key,
            ByteBufCodecs.BOOL, JournalBookActionPayload::remove,
            JournalBookActionPayload::new);

    @Override
    public Type<JournalBookActionPayload> type() {
        return TYPE;
    }

    public static void handleOnServer(JournalBookActionPayload payload, IPayloadContext context) {
        if (context.player() instanceof ServerPlayer player) {
            JournalBooks.act(player, payload.key(), payload.remove());
        }
    }
}
