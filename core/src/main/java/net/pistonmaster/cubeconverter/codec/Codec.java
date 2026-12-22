package net.pistonmaster.cubeconverter.codec;

import java.util.function.Function;

/** Input and output may be different types, for example a reader and a writer. */
public interface Codec<I, O, T> extends Decoder<I, T>, Encoder<O, T> {
    static <I, O, T> Codec<I, O, T> of(Encoder<O, T> writer, Decoder<I, T> reader) {
        return new Codec<>() {
            public T decode(I input) { return reader.decode(input); }
            public void encode(O output, T value) { writer.encode(output, value); }
        };
    }

    default <U> Codec<I, O, U> xmap(Function<T, U> read, Function<U, T> write) {
        return of((out, value) -> encode(out, write.apply(value)), in -> read.apply(decode(in)));
    }
}
