package dev.dzenthai.storybound.platform;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.MapLike;
import com.mojang.serialization.RecordBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.chat.Component;
import net.minecraft.util.ExtraCodecs;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Codec helpers the game's DataFixerUpper lacks.
 * <ul>
 * <li>{@link #optionalFieldOf}: an optional field whose value, when present, must be valid; the library's own
 * {@code optionalFieldOf} drops a wrong value silently, as if the field were absent.</li>
 * <li>{@link #THROW} and {@link #throwing}: what {@code getOrThrow(false, ...)} is given, so a failed result throws
 * {@link IllegalStateException} or the exception the caller names.</li>
 * <li>{@link #COMPONENT}: a text component that comes back from NBT as it went in.</li>
 * </ul>
 */
public final class Codecs {
    /** A failed result throws {@link IllegalStateException} with its message. */
    public static final Consumer<String> THROW = message -> {
        throw new IllegalStateException(message);
    };
    /** The error is dropped: the partial result, if any, is what is left. */
    public static final Consumer<String> IGNORE = message -> {};

    /** A compound tag written as SNBT text. */
    public static final Codec<CompoundTag> SNBT = Codec.STRING.comapFlatMap(text -> {
        try {
            return DataResult.success(TagParser.parseTag(text));
        } catch (CommandSyntaxException e) {
            return DataResult.error(e::getMessage);
        }
    }, CompoundTag::toString);

    /**
     * A text component kept as its JSON in a string, the way the game keeps one in NBT; the tree form is read too. Through
     * NBT the tree brings {@code bold} and the other flags back as bytes, which the component reader takes for false.
     */
    public static final Codec<Component> COMPONENT = withAlternative(Codec.STRING.<Component>comapFlatMap(json -> {
        try {
            Component component = Component.Serializer.fromJson(json);
            return component != null ? DataResult.success(component) : DataResult.error(() -> "Not a text component: " + json);
        } catch (RuntimeException e) {
            return DataResult.error(e::getMessage);
        }
    }, Component.Serializer::toJson), ExtraCodecs.COMPONENT);

    private Codecs() {}

    /** A failed result throws what {@code exception} makes of its message. */
    public static <E extends Throwable> Consumer<String> throwing(Function<String, E> exception) {
        return message -> Codecs.<RuntimeException>sneaky(exception.apply(message));
    }

    @SuppressWarnings("unchecked")
    private static <E extends Throwable> void sneaky(Throwable exception) throws E {
        throw (E) exception;
    }

    public static <A> MapCodec<Optional<A>> optionalFieldOf(Codec<A> codec, String name) {
        return new StrictOptionalField<>(name, codec);
    }

    /** The default is not written out. */
    public static <A> MapCodec<A> optionalFieldOf(Codec<A> codec, String name, A defaultValue) {
        return optionalFieldOf(codec, name).xmap(value -> value.orElse(defaultValue),
                value -> Objects.equals(value, defaultValue) ? Optional.empty() : Optional.of(value));
    }

    /** A list of {@code min} to {@code max} elements. */
    public static <A> Codec<List<A>> listOf(Codec<A> codec, int min, int max) {
        return ExtraCodecs.validate(codec.listOf(), list -> list.size() < min || list.size() > max
                ? DataResult.error(() -> "List is too " + (list.size() < min ? "short" : "long") + ": " + list.size() + ", expected range [" + min + "-" + max + "]")
                : DataResult.success(list));
    }

    /** The first codec, else the second; written with the first. */
    public static <A> Codec<A> withAlternative(Codec<A> primary, Codec<A> alternative) {
        return Codec.either(primary, alternative).xmap(either -> either.map(Function.identity(), Function.identity()), Either::left);
    }

    public static <A> Codec<A> lazyInitialized(Supplier<Codec<A>> codec) {
        return ExtraCodecs.lazyInitializedCodec(codec);
    }

    private static final class StrictOptionalField<A> extends MapCodec<Optional<A>> {
        private final String name;
        private final Codec<A> codec;

        StrictOptionalField(String name, Codec<A> codec) {
            this.name = name;
            this.codec = codec;
        }

        @Override
        public <T> Stream<T> keys(DynamicOps<T> ops) {
            return Stream.of(ops.createString(name));
        }

        @Override
        public <T> DataResult<Optional<A>> decode(DynamicOps<T> ops, MapLike<T> input) {
            T value = input.get(name);
            return value == null ? DataResult.success(Optional.empty()) : codec.parse(ops, value).map(Optional::of);
        }

        @Override
        public <T> RecordBuilder<T> encode(Optional<A> input, DynamicOps<T> ops, RecordBuilder<T> prefix) {
            return input.isPresent() ? prefix.add(name, codec.encodeStart(ops, input.get())) : prefix;
        }

        @Override
        public String toString() {
            return "StrictOptionalField[" + name + ": " + codec + "]";
        }
    }
}
