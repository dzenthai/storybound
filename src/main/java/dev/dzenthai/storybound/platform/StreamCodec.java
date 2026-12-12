package dev.dzenthai.storybound.platform;

import java.util.function.Function;

/**
 * Writes a value to a byte buffer and reads it back: the shape of Minecraft 1.21's network codecs, which the mod's
 * packets are written in.
 */
public interface StreamCodec<B, V> extends StreamDecoder<B, V>, StreamEncoder<B, V> {

    static <B, V> StreamCodec<B, V> of(StreamEncoder<B, V> encoder, StreamDecoder<B, V> decoder) {
        return new StreamCodec<>() {
            @Override
            public V decode(B buffer) {
                return decoder.decode(buffer);
            }

            @Override
            public void encode(B buffer, V value) {
                encoder.encode(buffer, value);
            }
        };
    }

    static <B, V> StreamCodec<B, V> ofMember(StreamMemberEncoder<B, V> encoder, StreamDecoder<B, V> decoder) {
        return of((buffer, value) -> encoder.encode(value, buffer), decoder);
    }

    /** Writes nothing and always reads {@code value}. */
    static <B, V> StreamCodec<B, V> unit(V value) {
        return of((buffer, written) -> {
            if (!written.equals(value)) {
                throw new IllegalStateException("Can't encode '" + written + "', expected '" + value + "'");
            }
        }, buffer -> value);
    }

    default <O> StreamCodec<B, O> apply(CodecOperation<B, V, O> operation) {
        return operation.apply(this);
    }

    default <O> StreamCodec<B, O> map(Function<? super V, ? extends O> factory, Function<? super O, ? extends V> getter) {
        StreamCodec<B, V> self = this;
        return of((buffer, value) -> self.encode(buffer, getter.apply(value)), buffer -> factory.apply(self.decode(buffer)));
    }

    @SuppressWarnings("unchecked")
    default <S extends B> StreamCodec<S, V> cast() {
        return (StreamCodec<S, V>) this;
    }

    static <B, C, T1> StreamCodec<B, C> composite(
            StreamCodec<? super B, T1> c1, Function<C, T1> g1,
            Function<T1, C> factory) {
        return of((buffer, value) -> c1.encode(buffer, g1.apply(value)),
                buffer -> factory.apply(c1.decode(buffer)));
    }

    static <B, C, T1, T2> StreamCodec<B, C> composite(
            StreamCodec<? super B, T1> c1, Function<C, T1> g1,
            StreamCodec<? super B, T2> c2, Function<C, T2> g2,
            Function2<T1, T2, C> factory) {
        return of((buffer, value) -> {
            c1.encode(buffer, g1.apply(value));
            c2.encode(buffer, g2.apply(value));
        }, buffer -> {
            T1 v1 = c1.decode(buffer);
            T2 v2 = c2.decode(buffer);
            return factory.apply(v1, v2);
        });
    }

    static <B, C, T1, T2, T3> StreamCodec<B, C> composite(
            StreamCodec<? super B, T1> c1, Function<C, T1> g1,
            StreamCodec<? super B, T2> c2, Function<C, T2> g2,
            StreamCodec<? super B, T3> c3, Function<C, T3> g3,
            Function3<T1, T2, T3, C> factory) {
        return of((buffer, value) -> {
            c1.encode(buffer, g1.apply(value));
            c2.encode(buffer, g2.apply(value));
            c3.encode(buffer, g3.apply(value));
        }, buffer -> {
            T1 v1 = c1.decode(buffer);
            T2 v2 = c2.decode(buffer);
            T3 v3 = c3.decode(buffer);
            return factory.apply(v1, v2, v3);
        });
    }

    static <B, C, T1, T2, T3, T4> StreamCodec<B, C> composite(
            StreamCodec<? super B, T1> c1, Function<C, T1> g1,
            StreamCodec<? super B, T2> c2, Function<C, T2> g2,
            StreamCodec<? super B, T3> c3, Function<C, T3> g3,
            StreamCodec<? super B, T4> c4, Function<C, T4> g4,
            Function4<T1, T2, T3, T4, C> factory) {
        return of((buffer, value) -> {
            c1.encode(buffer, g1.apply(value));
            c2.encode(buffer, g2.apply(value));
            c3.encode(buffer, g3.apply(value));
            c4.encode(buffer, g4.apply(value));
        }, buffer -> {
            T1 v1 = c1.decode(buffer);
            T2 v2 = c2.decode(buffer);
            T3 v3 = c3.decode(buffer);
            T4 v4 = c4.decode(buffer);
            return factory.apply(v1, v2, v3, v4);
        });
    }

    static <B, C, T1, T2, T3, T4, T5> StreamCodec<B, C> composite(
            StreamCodec<? super B, T1> c1, Function<C, T1> g1,
            StreamCodec<? super B, T2> c2, Function<C, T2> g2,
            StreamCodec<? super B, T3> c3, Function<C, T3> g3,
            StreamCodec<? super B, T4> c4, Function<C, T4> g4,
            StreamCodec<? super B, T5> c5, Function<C, T5> g5,
            Function5<T1, T2, T3, T4, T5, C> factory) {
        return of((buffer, value) -> {
            c1.encode(buffer, g1.apply(value));
            c2.encode(buffer, g2.apply(value));
            c3.encode(buffer, g3.apply(value));
            c4.encode(buffer, g4.apply(value));
            c5.encode(buffer, g5.apply(value));
        }, buffer -> {
            T1 v1 = c1.decode(buffer);
            T2 v2 = c2.decode(buffer);
            T3 v3 = c3.decode(buffer);
            T4 v4 = c4.decode(buffer);
            T5 v5 = c5.decode(buffer);
            return factory.apply(v1, v2, v3, v4, v5);
        });
    }

    static <B, C, T1, T2, T3, T4, T5, T6> StreamCodec<B, C> composite(
            StreamCodec<? super B, T1> c1, Function<C, T1> g1,
            StreamCodec<? super B, T2> c2, Function<C, T2> g2,
            StreamCodec<? super B, T3> c3, Function<C, T3> g3,
            StreamCodec<? super B, T4> c4, Function<C, T4> g4,
            StreamCodec<? super B, T5> c5, Function<C, T5> g5,
            StreamCodec<? super B, T6> c6, Function<C, T6> g6,
            Function6<T1, T2, T3, T4, T5, T6, C> factory) {
        return of((buffer, value) -> {
            c1.encode(buffer, g1.apply(value));
            c2.encode(buffer, g2.apply(value));
            c3.encode(buffer, g3.apply(value));
            c4.encode(buffer, g4.apply(value));
            c5.encode(buffer, g5.apply(value));
            c6.encode(buffer, g6.apply(value));
        }, buffer -> {
            T1 v1 = c1.decode(buffer);
            T2 v2 = c2.decode(buffer);
            T3 v3 = c3.decode(buffer);
            T4 v4 = c4.decode(buffer);
            T5 v5 = c5.decode(buffer);
            T6 v6 = c6.decode(buffer);
            return factory.apply(v1, v2, v3, v4, v5, v6);
        });
    }

    /** Turns a codec of one type into a codec of another, as {@link ByteBufCodecs#list()} does. */
    @FunctionalInterface
    interface CodecOperation<B, S, T> {
        StreamCodec<B, T> apply(StreamCodec<B, S> codec);
    }

    @FunctionalInterface
    interface Function2<A, B, R> {
        R apply(A a, B b);
    }

    @FunctionalInterface
    interface Function3<A, B, C, R> {
        R apply(A a, B b, C c);
    }

    @FunctionalInterface
    interface Function4<A, B, C, D, R> {
        R apply(A a, B b, C c, D d);
    }

    @FunctionalInterface
    interface Function5<A, B, C, D, E, R> {
        R apply(A a, B b, C c, D d, E e);
    }

    @FunctionalInterface
    interface Function6<A, B, C, D, E, F, R> {
        R apply(A a, B b, C c, D d, E e, F f);
    }
}
