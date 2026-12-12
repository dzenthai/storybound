package dev.dzenthai.storybound.network;

import dev.dzenthai.storybound.Storybound;
import dev.dzenthai.storybound.client.ClientPayloads;
import io.netty.buffer.ByteBuf;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import dev.dzenthai.storybound.platform.ByteBufCodecs;
import dev.dzenthai.storybound.platform.StreamCodec;
import dev.dzenthai.storybound.platform.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import dev.dzenthai.storybound.platform.IPayloadContext;

/**
 * Opens the reading screen; the server has already marked the document as read. {@code lectern} is where the book lies
 * when it was opened from a lectern, for the "Take Book" button.
 */
public record OpenDocumentPayload(ResourceLocation document, Optional<BlockPos> lectern) implements CustomPacketPayload {
    public static final Type<OpenDocumentPayload> TYPE = new Type<>(Storybound.id("open_document"));
    public static final StreamCodec<ByteBuf, OpenDocumentPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.RESOURCE_LOCATION, OpenDocumentPayload::document,
            ByteBufCodecs.optional(ByteBufCodecs.BLOCK_POS), OpenDocumentPayload::lectern,
            OpenDocumentPayload::new);

    public OpenDocumentPayload(ResourceLocation document) {
        this(document, Optional.empty());
    }

    @Override
    public Type<OpenDocumentPayload> type() {
        return TYPE;
    }

    // ClientPayloads holds the client-only code, so this class stays loadable on a dedicated server.
    public static void handleOnClient(OpenDocumentPayload payload, IPayloadContext context) {
        ClientPayloads.openDocument(payload.document(), payload.lectern().orElse(null));
    }
}
