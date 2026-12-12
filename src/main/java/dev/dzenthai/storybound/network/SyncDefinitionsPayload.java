package dev.dzenthai.storybound.network;

import dev.dzenthai.storybound.Storybound;
import dev.dzenthai.storybound.core.data.DefinitionType;
import dev.dzenthai.storybound.core.data.DefinitionTypes;
import io.netty.handler.codec.DecoderException;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.network.FriendlyByteBuf;
import dev.dzenthai.storybound.platform.StreamCodec;
import dev.dzenthai.storybound.platform.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import dev.dzenthai.storybound.platform.IPayloadContext;
import dev.dzenthai.storybound.platform.ByteBufCodecs;

/** All synced definitions of one type; fully replaces the client store. */
public record SyncDefinitionsPayload(Content<?> content) implements CustomPacketPayload {
    public static final Type<SyncDefinitionsPayload> TYPE = new Type<>(Storybound.id("sync_definitions"));
    public static final StreamCodec<FriendlyByteBuf, SyncDefinitionsPayload> STREAM_CODEC =
            StreamCodec.of((buf, payload) -> write(buf, payload.content()), SyncDefinitionsPayload::read);

    public static <T> SyncDefinitionsPayload of(DefinitionType<T> type) {
        return new SyncDefinitionsPayload(new Content<>(type, type.valuesToSync()));
    }

    @Override
    public Type<SyncDefinitionsPayload> type() {
        return TYPE;
    }

    public static void handleOnClient(SyncDefinitionsPayload payload, IPayloadContext context) {
        payload.content().applyToClient();
    }

    private static <T> void write(FriendlyByteBuf buf, Content<T> content) {
        ByteBufCodecs.RESOURCE_LOCATION.encode(buf, content.type().id());
        buf.writeVarInt(content.values().size());
        content.values().forEach((id, value) -> {
            ByteBufCodecs.RESOURCE_LOCATION.encode(buf, id);
            content.type().streamCodec().encode(buf, value);
        });
    }

    private static SyncDefinitionsPayload read(FriendlyByteBuf buf) {
        ResourceLocation typeId = ByteBufCodecs.RESOURCE_LOCATION.decode(buf);
        DefinitionType<?> type = DefinitionTypes.get(typeId);
        if (type == null) {
            throw new DecoderException("Unknown Storybound definition type: " + typeId);
        }
        return new SyncDefinitionsPayload(readContent(buf, type));
    }

    private static <T> Content<T> readContent(FriendlyByteBuf buf, DefinitionType<T> type) {
        int size = buf.readVarInt();
        Map<ResourceLocation, T> values = new LinkedHashMap<>(size);
        for (int i = 0; i < size; i++) {
            values.put(ByteBufCodecs.RESOURCE_LOCATION.decode(buf), type.streamCodec().decode(buf));
        }
        return new Content<>(type, values);
    }

    public record Content<T>(DefinitionType<T> type, Map<ResourceLocation, T> values) {
        void applyToClient() {
            type.clientStore().replace(values);
            Storybound.LOGGER.debug("Storybound: received {} definitions of {}", values.size(), type.id());
        }
    }
}
