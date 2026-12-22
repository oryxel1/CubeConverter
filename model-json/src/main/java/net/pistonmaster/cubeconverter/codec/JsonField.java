package net.pistonmaster.cubeconverter.codec;

import com.google.gson.JsonObject;

import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;

/** An optional member defaults only when absent. Explicit JSON null is passed to the codec. */
public final class JsonField<T, V> {
    private final String name;
    private final JsonCodec<V> codec;
    private final Function<T, V> getter;
    private final Supplier<V> fallback;
    private final boolean omitDefault;

    private JsonField(String name, JsonCodec<V> codec, Function<T, V> getter, Supplier<V> fallback, boolean omitDefault) {
        this.name = name;
        this.codec = codec;
        this.getter = getter;
        this.omitDefault = omitDefault;
        this.fallback = fallback;
    }

    public static <T, V> JsonField<T, V> field(String name, JsonCodec<V> codec, Function<T, V> getter) {
        return new JsonField<>(name, codec, getter, null, false);
    }

    public JsonField<T, V> defaulted(V value) {
        return new JsonField<>(name, codec, getter, () -> value, true);
    }

    /** Create fresh mutable values when absent, and always write the actual value. */
    public JsonField<T, V> defaultFrom(Supplier<V> supplier) {
        return new JsonField<>(name, codec, getter, supplier, false);
    }

    public JsonField<T, V> optional() {
        return defaulted(null);
    }

    V read(JsonInput input) {
        if (!input.object().has(name)) {
            if (fallback != null) return fallback.get();
            throw input.field(name).expected("required field");
        }
        return input.get(name, codec);
    }

    void write(JsonObject target, String path, T owner) {
        V value = getter.apply(owner);
        if (omitDefault && Objects.equals(value, fallback.get())) return;
        codec.encode(new JsonOutput(element -> target.add(name, element), path + "." + name), value);
    }
}
