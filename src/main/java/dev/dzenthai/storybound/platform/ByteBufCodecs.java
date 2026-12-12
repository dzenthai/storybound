package dev.dzenthai.storybound.platform;

import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.EncoderException;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.IntFunction;
import java.util.function.ToIntFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** The building blocks of the mod's packet codecs: numbers, text, ids, lists, maps and optional values. */
public final class ByteBufCodecs {
    /** The longest string {@link #STRING_UTF8} reads, in characters. */
    public static final int MAX_STRING_LENGTH = 32767;

    public static final StreamCodec<ByteBuf, Boolean> BOOL = StreamCodec.of(ByteBuf::writeBoolean, ByteBuf::readBoolean);
    public static final StreamCodec<ByteBuf, Byte> BYTE = StreamCodec.of((buffer, value) -> buffer.writeByte(value), ByteBuf::readByte);
    public static final StreamCodec<ByteBuf, Integer> INT = StreamCodec.of(ByteBuf::writeInt, ByteBuf::readInt);
    public static final StreamCodec<ByteBuf, Float> FLOAT = StreamCodec.of(ByteBuf::writeFloat, ByteBuf::readFloat);
    public static final StreamCodec<ByteBuf, Double> DOUBLE = StreamCodec.of(ByteBuf::writeDouble, ByteBuf::readDouble);
    public static final StreamCodec<ByteBuf, Integer> VAR_INT = StreamCodec.of(
            (buffer, value) -> wrap(buffer).writeVarInt(value), buffer -> wrap(buffer).readVarInt());
    public static final StreamCodec<ByteBuf, Long> VAR_LONG = StreamCodec.of(
            (buffer, value) -> wrap(buffer).writeVarLong(value), buffer -> wrap(buffer).readVarLong());
    public static final StreamCodec<ByteBuf, String> STRING_UTF8 = stringUtf8(MAX_STRING_LENGTH);
    public static final StreamCodec<ByteBuf, ResourceLocation> RESOURCE_LOCATION = StreamCodec.of(
            (buffer, value) -> wrap(buffer).writeResourceLocation(value), buffer -> wrap(buffer).readResourceLocation());
    public static final StreamCodec<ByteBuf, UUID> UUID_CODEC = StreamCodec.of(
            (buffer, value) -> wrap(buffer).writeUUID(value), buffer -> wrap(buffer).readUUID());
    public static final StreamCodec<ByteBuf, BlockPos> BLOCK_POS = StreamCodec.of(
            (buffer, value) -> wrap(buffer).writeBlockPos(value), buffer -> wrap(buffer).readBlockPos());
    public static final StreamCodec<ByteBuf, Component> COMPONENT = StreamCodec.of(
            (buffer, value) -> wrap(buffer).writeComponent(value), buffer -> wrap(buffer).readComponent());
    public static final StreamCodec<ByteBuf, ItemStack> ITEM_STACK = StreamCodec.of(
            (buffer, value) -> wrap(buffer).writeItem(value), buffer -> wrap(buffer).readItem());
    public static final StreamCodec<ByteBuf, List<ItemStack>> ITEM_STACK_LIST = ITEM_STACK.apply(list());

    private ByteBufCodecs() {}

    public static StreamCodec<ByteBuf, String> stringUtf8(int maxLength) {
        return StreamCodec.of((buffer, value) -> wrap(buffer).writeUtf(value, maxLength), buffer -> wrap(buffer).readUtf(maxLength));
    }

    /** Written as the index {@code toId} gives, read back through {@code byId}. */
    public static <T> StreamCodec<ByteBuf, T> idMapper(IntFunction<T> byId, ToIntFunction<T> toId) {
        return StreamCodec.of((buffer, value) -> wrap(buffer).writeVarInt(toId.applyAsInt(value)),
                buffer -> byId.apply(wrap(buffer).readVarInt()));
    }

    public static <B extends ByteBuf, V> StreamCodec<B, Optional<V>> optional(StreamCodec<B, V> codec) {
        return StreamCodec.of((buffer, value) -> {
            buffer.writeBoolean(value.isPresent());
            value.ifPresent(present -> codec.encode(buffer, present));
        }, buffer -> buffer.readBoolean() ? Optional.of(codec.decode(buffer)) : Optional.empty());
    }

    public static <B extends ByteBuf, V, C extends Collection<V>> StreamCodec<B, C> collection(IntFunction<C> factory,
            StreamCodec<? super B, V> codec) {
        return StreamCodec.of((buffer, value) -> {
            wrap(buffer).writeVarInt(value.size());
            for (V element : value) {
                codec.encode(buffer, element);
            }
        }, buffer -> {
            int size = readCount(buffer);
            C result = factory.apply(Math.min(size, 65536));
            for (int i = 0; i < size; i++) {
                result.add(codec.decode(buffer));
            }
            return result;
        });
    }

    public static <B extends ByteBuf, V, C extends Collection<V>> StreamCodec.CodecOperation<B, V, C> collection(IntFunction<C> factory) {
        return codec -> collection(factory, codec);
    }

    public static <B extends ByteBuf, V> StreamCodec.CodecOperation<B, V, List<V>> list() {
        return codec -> collection(java.util.ArrayList::new, codec);
    }

    public static <B extends ByteBuf, K, V, M extends Map<K, V>> StreamCodec<B, M> map(IntFunction<? extends M> factory,
            StreamCodec<? super B, K> keyCodec, StreamCodec<? super B, V> valueCodec) {
        return StreamCodec.of((buffer, value) -> {
            wrap(buffer).writeVarInt(value.size());
            value.forEach((key, entry) -> {
                keyCodec.encode(buffer, key);
                valueCodec.encode(buffer, entry);
            });
        }, buffer -> {
            int size = readCount(buffer);
            M result = factory.apply(Math.min(size, 65536));
            for (int i = 0; i < size; i++) {
                K key = keyCodec.decode(buffer);
                V entry = valueCodec.decode(buffer);
                result.put(key, entry);
            }
            return result;
        });
    }

    /**
     * Written as NBT through {@code codec}, with the world's registries at hand: the server's on the server thread, the
     * connected world's on the client.
     */
    public static <T> StreamCodec<FriendlyByteBuf, T> fromCodecWithRegistries(Codec<T> codec) {
        return StreamCodec.of((buffer, value) -> {
            RegistryOps<Tag> ops = RegistryOps.create(NbtOps.INSTANCE, PlatformRegistries.access());
            Tag tag = codec.encodeStart(ops, value).getOrThrow(false, error -> {
                throw new EncoderException("Failed to encode: " + error + " " + value);
            });
            CompoundTag wrapper = new CompoundTag();
            wrapper.put("v", tag);
            buffer.writeNbt(wrapper);
        }, buffer -> {
            CompoundTag wrapper = buffer.readNbt();
            if (wrapper == null || !wrapper.contains("v")) {
                throw new DecoderException("Missing value");
            }
            RegistryOps<Tag> ops = RegistryOps.create(NbtOps.INSTANCE, PlatformRegistries.access());
            return codec.parse(ops, wrapper.get("v")).getOrThrow(false, error -> {
                throw new DecoderException("Failed to decode: " + error);
            });
        });
    }

    private static int readCount(ByteBuf buffer) {
        int size = wrap(buffer).readVarInt();
        if (size < 0) {
            throw new DecoderException("Bad element count " + size);
        }
        return size;
    }

    static FriendlyByteBuf wrap(ByteBuf buffer) {
        return buffer instanceof FriendlyByteBuf friendly ? friendly : new FriendlyByteBuf(buffer);
    }
}
