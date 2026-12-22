package net.pistonmaster.cubeconverter.codec;

import java.util.function.Function;
import java.util.function.Predicate;

/** Input and output may be different types, for example a reader and a writer. */
public interface Codec<I, O, T> extends Decoder<I, T>, Encoder<O, T> {
    static <I, O, T> Codec<I, O, T> of(Encoder<O, T> writer, Decoder<I, T> reader) {
        return new Codec<>() {
            public T decode(I input) { return reader.decode(input); }
            public void encode(O output, T value) { writer.encode(output, value); }
        };
    }

    default Codec<I, O, T> validate(Predicate<T> valid, String requirement) {
        Function<T, T> check = value -> {
            if (!valid.test(value)) throw new IllegalArgumentException(requirement);
            return value;
        };
        return xmap(check, check);
    }

    default <U> Codec<I, O, U> flatXmap(Function<T, DecodeResult<U>> read, Function<U, DecodeResult<T>> write) {
        return xmap(value -> read.apply(value).getOrThrow(), value -> write.apply(value).getOrThrow());
    }

    default <U> Codec<I, O, U> comapFlatMap(Function<T, DecodeResult<U>> read, Function<U, T> write) {
        return xmap(value -> read.apply(value).getOrThrow(), write);
    }

    default <U> Codec<I, O, U> flatComapMap(Function<T, U> read, Function<U, DecodeResult<T>> write) {
        return xmap(read, value -> write.apply(value).getOrThrow());
    }

    default <U> Codec<I, O, U> xmap(Function<T, U> read, Function<U, T> write) {
        return of((out, value) -> encode(out, write.apply(value)), in -> read.apply(decode(in)));
    }
}
