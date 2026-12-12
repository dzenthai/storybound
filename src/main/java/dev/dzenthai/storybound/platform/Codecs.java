package dev.dzenthai.storybound.platform;

import com.mojang.datafixers.util.Either;
import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.MapLike;
import com.mojang.serialization.RecordBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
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
 * <li>{@link #either} and {@link #withAlternative}: two forms of one value, with both forms' errors when neither reads.</li>
 * <li>{@link #textColor}: a colour, with 1.21's range check.</li>
 * <li>{@link #JSON}: JSON whose numbers and booleans do not stand for each other.</li>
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
    public static final Codec<Component> COMPONENT = withAlternative(ExtraCodecs.FLAT_COMPONENT, ExtraCodecs.COMPONENT);

    /**
     * JSON read as 1.21 reads it: a boolean is not a number and a number is not a boolean. The library's own
     * {@link JsonOps} takes {@code true} for 1 and {@code 5} for true, so a value of the wrong type would load without
     * a word. For the files an author writes; writing is the same either way.
     */
    public static final JsonOps JSON = new StrictJsonOps();

    private Codecs() {}

    /** A failed result throws what {@code exception} makes of its message. */
    public static <E extends Throwable> Consumer<String> throwing(Function<String, E> exception) {
        return message -> Codecs.<RuntimeException>sneaky(exception.apply(message));
    }

    /**
     * A colour name or {@code #RRGGBB}, read as the game reads one in 1.21: a hex value past {@code #FFFFFF} is an error,
     * not a colour.
     */
    public static DataResult<TextColor> textColor(String text) {
        if (text.startsWith("#")) {
            try {
                int value = Integer.parseInt(text.substring(1), 16);
                return value >= 0 && value <= 0xFFFFFF
                        ? DataResult.success(TextColor.fromRgb(value))
                        : DataResult.error(() -> "Color value out of range: " + text);
            } catch (NumberFormatException e) {
                return DataResult.error(() -> "Invalid color value: " + text);
            }
        }
        TextColor named = TextColor.parseColor(text);
        return named != null ? DataResult.success(named) : DataResult.error(() -> "Invalid color name: " + text);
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
        return either(primary, alternative).xmap(either -> either.map(Function.identity(), Function.identity()), Either::left);
    }

    /**
     * One of two forms, the first tried first. When neither reads, the error names both, and a partial result of either
     * is kept; the library's own {@code Codec.either} gives only the second form's error (a typo in a single condition
     * would read "Not a list").
     */
    public static <F, S> Codec<Either<F, S>> either(Codec<F> first, Codec<S> second) {
        return new Codec<>() {
            @Override
            public <T> DataResult<Pair<Either<F, S>, T>> decode(DynamicOps<T> ops, T input) {
                DataResult<Pair<Either<F, S>, T>> firstRead = first.decode(ops, input).map(read -> read.mapFirst(Either::left));
                if (firstRead.result().isPresent()) {
                    return firstRead;
                }
                DataResult<Pair<Either<F, S>, T>> secondRead = second.decode(ops, input).map(read -> read.mapFirst(Either::right));
                if (secondRead.result().isPresent()) {
                    return secondRead;
                }
                if (firstRead.resultOrPartial(IGNORE).isPresent()) {
                    return firstRead;
                }
                if (secondRead.resultOrPartial(IGNORE).isPresent()) {
                    return secondRead;
                }
                return DataResult.error(() -> "Failed to parse either. First: " + firstRead.error().orElseThrow().message()
                        + "; Second: " + secondRead.error().orElseThrow().message());
            }

            @Override
            public <T> DataResult<T> encode(Either<F, S> input, DynamicOps<T> ops, T prefix) {
                return input.map(value -> first.encode(value, ops, prefix), value -> second.encode(value, ops, prefix));
            }

            @Override
            public String toString() {
                return "Either[" + first + ", " + second + "]";
            }
        };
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

    /** {@link #JSON}: the library's JSON, minus its turning numbers and booleans into each other. */
    private static final class StrictJsonOps extends JsonOps {
        StrictJsonOps() {
            super(false);
        }

        @Override
        public DataResult<Number> getNumberValue(JsonElement input) {
            if (input instanceof JsonPrimitive primitive && primitive.isBoolean()) {
                return DataResult.error(() -> "Not a number: " + input);
            }
            return super.getNumberValue(input);
        }

        @Override
        public DataResult<Boolean> getBooleanValue(JsonElement input) {
            if (input instanceof JsonPrimitive primitive && primitive.isNumber()) {
                return DataResult.error(() -> "Not a boolean: " + input);
            }
            return super.getBooleanValue(input);
        }

        @Override
        public String toString() {
            return "JSON";
        }
    }
}
