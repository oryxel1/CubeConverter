package net.pistonmaster.cubeconverter.codec;

import com.google.gson.JsonObject;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

/** Canonical names take precedence. Only the canonical name is written. */
public final class JsonField<T, V> implements MapCodec<T, V> {
    private final String name;
    private final JsonCodec<V> codec;
    private final Function<T, V> getter;
    private final Supplier<V> fallback;
    private final boolean omitDefault;
    private final List<String> aliases;
    private final boolean lenient;

    private JsonField(String name, JsonCodec<V> codec, Function<T, V> getter, Supplier<V> fallback,
                      boolean omitDefault, List<String> aliases, boolean lenient) {
        this.name = name;
        this.codec = codec;
        this.getter = getter;
        this.fallback = fallback;
        this.omitDefault = omitDefault;
        this.aliases = aliases;
        this.lenient = lenient;
    }

    public static <T, V> JsonField<T, V> field(String name, JsonCodec<V> codec, Function<T, V> getter) {
        return new JsonField<>(Objects.requireNonNull(name), codec, getter, null, false, List.of(), false);
    }

    /** Decode a fragment against the enclosing object and merge its fields on output. */
    public static <T, V> MapCodec<T, V> inline(ObjectCodec<V> codec, Function<T, V> getter) {
        var writer = codec.inline(getter);
        return new MapCodec<>() {
            public V read(JsonInput input) { return codec.decode(input); }
            public void collectNames(Set<String> names) { names.addAll(codec.ownedFields()); }
            public void write(JsonObject target, String path, T owner) { writer.write(target, path, owner); }
        };
    }

    public JsonField<T, V> aliases(String... names) {
        return new JsonField<>(name, codec, getter, fallback, omitDefault, List.of(names), lenient);
    }

    public JsonField<T, V> defaulted(V value) {
        return new JsonField<>(name, codec, getter, () -> value, true, aliases, lenient);
    }

    /** Create fresh mutable values when absent, and always write the actual value. */
    public JsonField<T, V> defaultFrom(Supplier<V> supplier) {
        return new JsonField<>(name, codec, getter, supplier, false, aliases, lenient);
    }

    public JsonField<T, V> optional() { return defaulted(null); }

    /** Invalid values use the field default and emit a warning. */
    public JsonField<T, V> lenient() {
        if (fallback == null) throw new IllegalStateException("Lenient fields require a default");
        return new JsonField<>(name, codec, getter, fallback, omitDefault, aliases, true);
    }

    public void collectNames(Set<String> names) {
        names.add(name);
        names.addAll(aliases);
    }

    public V read(JsonInput input) {
        String key = name;
        if (!input.has(key)) {
            for (String alias : aliases) if (input.has(alias)) {
                key = alias;
                break;
            }
        }
        if (!input.has(key)) {
            if (fallback != null) return fallback.get();
            throw input.field(name).expected("required field");
        }
        try {
            return input.get(key, codec);
        } catch (CodecException failure) {
            if (!lenient) throw failure;
            var problem = failure.diagnostic();
            input.context().diagnostics().accept(new Diagnostic(Diagnostic.Severity.WARNING, problem.path(), problem.message()));
            return fallback.get();
        }
    }

    @Override
    public void write(JsonObject target, String path, T owner) {
        V value = getter.apply(owner);
        if (omitDefault && Objects.equals(value, fallback.get())) return;
        codec.encode(new JsonOutput(element -> target.add(name, element), path + "." + name), value);
    }
}
