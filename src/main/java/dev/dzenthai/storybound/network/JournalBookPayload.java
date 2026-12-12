package dev.dzenthai.storybound.network;

import dev.dzenthai.storybound.Storybound;
import dev.dzenthai.storybound.client.ClientJournal;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import dev.dzenthai.storybound.platform.ByteBufCodecs;
import dev.dzenthai.storybound.platform.StreamCodec;
import dev.dzenthai.storybound.platform.CustomPacketPayload;
import dev.dzenthai.storybound.platform.IPayloadContext;

/** A kept signed book's pages, asked for to read it from the Journal; the client opens it. */
public record JournalBookPayload(String title, String author, List<Component> pages) implements CustomPacketPayload {
    public static final Type<JournalBookPayload> TYPE = new Type<>(Storybound.id("journal_book"));
    public static final StreamCodec<FriendlyByteBuf, JournalBookPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, JournalBookPayload::title,
            ByteBufCodecs.STRING_UTF8, JournalBookPayload::author,
            ByteBufCodecs.COMPONENT.apply(ByteBufCodecs.list()), JournalBookPayload::pages,
            JournalBookPayload::new);

    @Override
    public Type<JournalBookPayload> type() {
        return TYPE;
    }

    public static void handleOnClient(JournalBookPayload payload, IPayloadContext context) {
        ClientJournal.openBook(payload.pages());
    }
}
