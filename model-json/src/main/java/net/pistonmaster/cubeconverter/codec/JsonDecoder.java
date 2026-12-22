package net.pistonmaster.cubeconverter.codec;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

@FunctionalInterface
public interface JsonDecoder<T> extends Decoder<JsonInput, T> {
    default T decode(JsonElement value) {
        return decode(value, "$");
    }

    default T decode(JsonElement value, String source) {
        return decode(new JsonInput(value, source));
    }

    default T decode(JsonElement value, DecodeContext context) {
        return decode(new JsonInput(value, "$", context));
    }

    default DecodeResult<T> tryDecode(JsonElement value) { return tryDecode(value, "$", DecodeContext.DEFAULT); }

    default DecodeResult<T> tryDecode(JsonElement value, String source) {
        return tryDecode(value, source, DecodeContext.DEFAULT);
    }

    default DecodeResult<T> tryDecode(JsonElement value, String source, DecodeContext context) {
        var problems = new ArrayList<Diagnostic>();
        var input = new JsonInput(value, source, context.reportingTo(issue -> {
            problems.add(issue);
            context.diagnostics().accept(issue);
        }));
        try {
            return new DecodeResult<>(at(input, this::decode), problems);
        } catch (CodecException failure) {
            input.context().diagnostics().accept(failure.diagnostic());
            return new DecodeResult<>(null, problems);
        }
    }

    default <U> JsonDecoder<U> map(Function<T, U> convert) { return of(in -> convert.apply(decode(in))); }

    default JsonDecoder<T> validate(Predicate<T> valid, String requirement) {
        return in -> {
            T value = decode(in);
            if (!valid.test(value)) throw new CodecException(in.path(), requirement + ", found " + value);
            return value;
        };
    }

    default JsonDecoder<T> withDefault(T fallback) {
        return in -> in.value() == null ? fallback : decode(in);
    }

    default JsonDecoder<T> nullable() { return in -> in.required().isJsonNull() ? null : decode(in); }

    static <T> JsonDecoder<T> recursive(Supplier<JsonDecoder<T>> reader) { return in -> reader.get().decode(in); }

    /** Choose the most recent applicable schema. No version is inferred for an unversioned document. */
    static <T> JsonDecoder<T> versioned(Map<FormatVersion, JsonDecoder<T>> schemas) {
        var versions = new TreeMap<>(schemas);
        return in -> {
            var version = in.context().formatVersion();
            if (version == null) throw in.expected("format version");
            var schema = versions.floorEntry(version);
            if (schema == null) throw new CodecException(in.path(), "Unsupported format version " + version);
            return schema.getValue().decode(in);
        };
    }

    default JsonDecoder<List<T>> list() { return list(0, Integer.MAX_VALUE); }
    default JsonDecoder<List<T>> listOfSize(int size) { return list(size, size); }

    default JsonDecoder<List<T>> list(int min, int max) {
        var bounds = new SizeRange(min, max);
        return in -> {
            int size = in.array().size();
            bounds.check(size, in.path());
            var values = new ArrayList<T>(size);
            for (int i = 0; i < size; i++) values.add(decode(in.index(i)));
            return Collections.unmodifiableList(values);
        };
    }

    default JsonDecoder<List<T>> singleOrList() {
        var many = list();
        return in -> in.value() instanceof JsonArray ? many.decode(in) : Collections.singletonList(decode(in));
    }

    /** For overlapping representations only. Prefer when() if the shape determines the decoder. */
    default JsonDecoder<T> orElse(JsonDecoder<T> alternate) {
        return in -> {
            var pending = new ArrayList<Diagnostic>();
            var attempt = new JsonInput(in.value(), in.path(), in.context().reportingTo(pending::add));
            try {
                T value = at(attempt, this::decode);
                pending.forEach(in.context().diagnostics());
                return value;
            } catch (CodecException first) {
                try {
                    return at(in, alternate::decode);
                } catch (CodecException second) {
                    first.addSuppressed(second);
                    throw first;
                }
            }
        };
    }

    default JsonDecoder<T> when(Predicate<JsonElement> matches, JsonDecoder<T> otherwise) {
        return in -> (matches.test(in.value()) ? this : otherwise).decode(in);
    }

    default JsonDecoder<Map<String, T>> members() { return members(key -> true); }

    default JsonDecoder<Map<String, T>> members(Predicate<String> include) {
        return members(include, false);
    }

    /** Only independent entries may be skipped. Report every rejected value through the context. */
    default JsonDecoder<Map<String, T>> recoveringMembers(Predicate<String> include) {
        return members(include, true);
    }

    private JsonDecoder<Map<String, T>> members(Predicate<String> include, boolean recover) {
        return in -> {
            var values = new LinkedHashMap<String, T>();
            for (String key : in.object().keySet()) {
                if (!include.test(key)) continue;
                try {
                    values.put(key, at(in.field(key), this::decode));
                } catch (CodecException failure) {
                    if (!recover) throw failure;
                    in.context().diagnostics().accept(failure.diagnostic());
                }
            }
            return Collections.unmodifiableMap(values);
        };
    }

    default JsonDecoder<Map<String, T>> members(int min, int max) {
        var bounds = new SizeRange(min, max);
        var reader = members();
        return in -> {
            bounds.check(in.object().size(), in.path());
            return reader.decode(in);
        };
    }

    enum Duplicate { REJECT, FIRST, LAST }

    static <K, V> JsonDecoder<Map<K, V>> map(JsonDecoder<K> keys, JsonDecoder<V> values) {
        return values.mapKeys(keys, Duplicate.REJECT);
    }

    default <K> JsonDecoder<Map<K, T>> mapKeys(JsonDecoder<K> keys, Duplicate duplicate) {
        return keyed(keys, duplicate, LinkedHashMap::new);
    }

    default <K extends Comparable<? super K>> JsonDecoder<Map<K, T>> sortedKeys(JsonDecoder<K> keys, Duplicate duplicate) {
        return keyed(keys, duplicate, TreeMap::new);
    }

    private <K> JsonDecoder<Map<K, T>> keyed(JsonDecoder<K> keys, Duplicate duplicate, Supplier<Map<K, T>> factory) {
        return in -> {
            var values = factory.get();
            for (String name : in.object().keySet()) {
                K key = in.key(name, keys);
                if (values.containsKey(key)) {
                    if (duplicate == Duplicate.REJECT) throw in.field(name).expected("unique key");
                    if (duplicate == Duplicate.FIRST) continue;
                }
                values.put(key, in.get(name, this));
            }
            return Collections.unmodifiableMap(values);
        };
    }

    /** Decode entries in source order without collapsing distinct spellings of the same key. */
    default <U> JsonDecoder<List<U>> entries(BiFunction<String, T, U> entry) {
        return entries(value -> true, entry);
    }

    default <U> JsonDecoder<List<U>> entries(Predicate<JsonElement> include, BiFunction<String, T, U> entry) {
        return of(in -> {
            var result = new ArrayList<U>();
            for (String key : in.object().keySet()) {
                var child = in.field(key);
                if (!include.test(child.value())) continue;
                result.add(at(child, input -> entry.apply(key, decode(input))));
            }
            return List.copyOf(result);
        });
    }

    static <T> JsonDecoder<List<T>> flatten(JsonDecoder<List<T>> group) {
        return in -> {
            var values = new ArrayList<T>();
            int size = in.array().size();
            for (int i = 0; i < size; i++) values.addAll(group.decode(in.index(i)));
            return Collections.unmodifiableList(values);
        };
    }

    /** Decode recognized component names in declaration order. Unknown components belong to other readers. */
    static <T> JsonDecoder<List<T>> variants(Map<String, ? extends JsonDecoder<? extends T>> cases) {
        var variants = Map.copyOf(cases);
        return in -> {
            var values = new ArrayList<T>();
            for (String key : in.object().keySet()) {
                var decoder = variants.get(key);
                if (decoder != null) values.add(in.get(key, decoder));
            }
            return Collections.unmodifiableList(values);
        };
    }

    static <T> JsonDecoder<T> dispatch(String tag, Map<String, ? extends JsonDecoder<? extends T>> cases) {
        var variants = Map.copyOf(cases);
        return in -> {
            var key = in.field(tag);
            var decoder = variants.get(JsonCodecs.STRING.decode(key));
            if (decoder == null) throw key.expected("known " + tag);
            return decoder.decode(in);
        };
    }

    /** Validate the object even when the constructor reads only optional fields. */
    static <T> JsonDecoder<T> object(Function<JsonInput, T> constructor) {
        return of(in -> {
            in.object();
            return constructor.apply(in);
        });
    }

    static <T> JsonDecoder<T> of(Function<JsonInput, T> read) {
        return input -> at(input, read);
    }

    private static <T> T at(JsonInput input, Function<JsonInput, T> read) {
        try {
            return read.apply(input);
        } catch (CodecException failure) {
            throw failure;
        } catch (IllegalArgumentException | IllegalStateException | UnsupportedOperationException | ArithmeticException failure) {
            throw new CodecException(input.path(), failure);
        }
    }
}
