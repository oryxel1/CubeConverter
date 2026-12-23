package net.pistonmaster.cubeconverter.codec;

import java.util.HashSet;
import java.util.function.Function;

/** Resolve chains only when requested. Formats define their own missing and cyclic reference behavior. */
public record ReferenceCodec<T>(JsonCodec<T> codec, Function<T, String> key) {
    public T resolve(T value, Function<String, T> lookup, Function<String, T> missing) {
        var seen = new HashSet<String>();
        while (true) {
            String name = key.apply(value);
            if (name == null || !seen.add(name)) return value;
            value = lookup.apply(name);
            if (value == null) return missing.apply(name);
        }
    }
}
