package dev.dzenthai.storybound.module.document;

import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import dev.dzenthai.storybound.platform.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import dev.dzenthai.storybound.platform.ByteBufCodecs;

/** The {@code storybound:document} data component: which document an item is. Everything else comes from the definition. */
public record DocumentRef(ResourceLocation id) {
    public static final Codec<DocumentRef> CODEC = ResourceLocation.CODEC.xmap(DocumentRef::new, DocumentRef::id);
    public static final StreamCodec<ByteBuf, DocumentRef> STREAM_CODEC = ByteBufCodecs.RESOURCE_LOCATION.map(DocumentRef::new, DocumentRef::id);
}
