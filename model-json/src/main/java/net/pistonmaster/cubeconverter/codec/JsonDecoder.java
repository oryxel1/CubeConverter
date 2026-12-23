package net.pistonmaster.cubeconverter.codec;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.IntFunction;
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

    default JsonDecoder<T> required(String name) {
        return in -> {
            if (!in.has(name)) throw in.field(name).expected("required field");
            return in.get(name, this);
        };
    }

    /** Re-read on access so edits and mutable decoded values never leak between callers. */
    default JsonDecoder<Supplier<T>> lazyField(String name, T fallback) {
        return owner -> () -> owner.get(name, this, fallback);
    }

    default JsonDecoder<T> optional(String name) { return defaulted(name, null); }

    default JsonDecoder<T> defaulted(String name, T fallback) {
        return in -> in.get(name, this, fallback);
    }

    /** Compose read-only projections, including several fields from the same object. */
    /** Collect both independent field failures. Construction only runs when both reads succeed. */
    static <A, B, R> JsonDecoder<DecodeResult<R>> accumulating(JsonDecoder<A> left, JsonDecoder<B> right,
                                                               BiFunction<A, B, R> make) {
        return in -> left.tryDecode(in.value(), in.path(), in.context())
                .combine(right.tryDecode(in.value(), in.path(), in.context()), make);
    }

    static <A, B, R> JsonDecoder<R> recordOf(JsonDecoder<A> a, JsonDecoder<B> b, JsonCodec.Constructor2<A, B, R> make) {
        return object(in -> make.create(a.decode(in), b.decode(in)));
    }

    static <A, B, C, R> JsonDecoder<R> recordOf(JsonDecoder<A> a, JsonDecoder<B> b, JsonDecoder<C> c,
                                                JsonCodec.Constructor3<A, B, C, R> make) {
        return object(in -> make.create(a.decode(in), b.decode(in), c.decode(in)));
    }

    static <A, B, C, D, R> JsonDecoder<R> recordOf(JsonDecoder<A> a, JsonDecoder<B> b, JsonDecoder<C> c,
                                                   JsonDecoder<D> d, JsonCodec.Constructor4<A, B, C, D, R> make) {
        return object(in -> make.create(a.decode(in), b.decode(in), c.decode(in), d.decode(in)));
    }

    /** Arrays retain source order. Object values follow the caller's ordering. Scalars have no children. */
    default JsonDecoder<List<T>> values(Comparator<String> order) {
        var array = list();
        return in -> {
            if (in.value() instanceof JsonArray) return array.decode(in);
            if (!(in.value() instanceof JsonObject object)) return List.of();
            return object.keySet().stream().sorted(order).map(key -> in.get(key, this)).toList();
        };
    }

    /** Each decode starts a new sequence. Ignored entries leave the state untouched. */
    static <S, T, R> JsonDecoder<List<R>> scan(JsonDecoder<List<T>> values, Supplier<S> initial,
                                               BiFunction<S, T, Optional<R>> step, Function<R, S> next) {
        return of(in -> {
            S state = initial.get();
            var result = new ArrayList<R>();
            for (T value : values.decode(in)) {
                var item = step.apply(state, value);
                if (item.isEmpty()) continue;
                result.add(item.get());
                state = next.apply(item.get());
            }
            return List.copyOf(result);
        });
    }

    /** Select a decoder from a previously decoded part of the same input. */
    default <U> JsonDecoder<U> flatMap(Function<T, JsonDecoder<U>> next) {
        return of(in -> next.apply(decode(in)).decode(in));
    }

    /** Decode a scalar shorthand or the full array form. */
    default <U> JsonDecoder<U> scalarOrVector(Function<T, U> expand, JsonDecoder<U> vector) {
        return vector.when(value -> value instanceof JsonArray, map(expand));
    }

    default <U> JsonDecoder<U> rangeOrConstant(BiFunction<T, T, U> range) {
        return scalarOrVector(value -> range.apply(value, value),
                listOfSize(2).map(pair -> range.apply(pair.get(0), pair.get(1))));
    }

    /** Read known enum fields while leaving aliases and extension properties untouched. */
    default <E extends Enum<E>> JsonDecoder<Map<E, T>> enumMap(Class<E> type, Function<E, String> name) {
        return dependentMap(type, name, key -> this);
    }

    /** Only known keys are decoded. Each key can supply its own schema or defaults. */
    static <E extends Enum<E>, V> JsonDecoder<Map<E, V>> dependentMap(
            Class<E> type, Function<E, String> name, Function<E, JsonDecoder<V>> schema) {
        return object(in -> {
            var result = new EnumMap<E, V>(type);
            for (E key : type.getEnumConstants()) {
                String field = name.apply(key);
                if (in.has(field)) result.put(key, in.get(field, schema.apply(key)));
            }
            return Collections.unmodifiableMap(result);
        });
    }

    default JsonDecoder<Set<T>> orderedSet() {
        return list().map(values -> Collections.unmodifiableSet(new LinkedHashSet<>(values)));
    }

    default <U> JsonDecoder<U> singletonEntry(BiFunction<String, T, U> entry) {
        return singletonEntry(JsonCodecs.STRING, entry);
    }

    default <K, U> JsonDecoder<U> singletonEntry(JsonDecoder<K> key, BiFunction<K, T, U> entry) {
        return of(in -> {
            if (in.object().size() != 1) throw in.expected("exactly one entry");
            String name = in.object().keySet().iterator().next();
            return entry.apply(in.key(name, key), in.get(name, this));
        });
    }

    /** Read a weight on the same object as its payload. The caller defines units and defaults. */
    default <W, U> JsonDecoder<List<U>> weightedList(JsonDecoder<W> weight, BiFunction<W, T, U> pair) {
        return of(in -> pair.apply(weight.decode(in), decode(in))).list();
    }

    default <U> JsonDecoder<List<U>> indexedList(BiFunction<Integer, T, U> entry) {
        return indexedList(new SizeRange(0, Integer.MAX_VALUE), entry);
    }

    private <U> JsonDecoder<List<U>> indexedList(SizeRange bounds, BiFunction<Integer, T, U> entry) {
        return in -> {
            int size = in.array().size();
            bounds.check(size, in.path());
            var result = new ArrayList<U>(size);
            for (int i = 0; i < size; i++) {
                int index = i;
                result.add(at(in.index(i), child -> entry.apply(index, decode(child))));
            }
            return Collections.unmodifiableList(result);
        };
    }

    @FunctionalInterface
    interface KeyedEntry<K, V, R> {
        R create(String spelling, K key, V value);
    }

    /** Keep source order and distinct spellings even when keys compare equal. */
    default <K, U> JsonDecoder<List<U>> keyedEntries(JsonDecoder<K> keys, KeyedEntry<K, T, U> entry) {
        return of(in -> {
            var result = new ArrayList<U>();
            for (String name : in.object().keySet()) {
                K key = in.key(name, keys);
                result.add(at(in.field(name), child -> entry.create(name, key, decode(child))));
            }
            return List.copyOf(result);
        });
    }

    static <T> JsonDecoder<T> exclusive(Map<String, ? extends JsonDecoder<? extends T>> cases) {
        return exclusive(cases, () -> { throw new IllegalArgumentException("Expected one of " + cases.keySet()); });
    }

    /** Unrelated fields are ignored. Detect conflicts before decoding either payload. */
    static <T> JsonDecoder<T> exclusive(Map<String, ? extends JsonDecoder<? extends T>> cases, Supplier<T> fallback) {
        var choices = Map.copyOf(cases);
        return of(in -> {
            String selected = null;
            for (String name : in.object().keySet()) {
                if (!choices.containsKey(name)) continue;
                if (selected != null) throw in.field(name).expected("only one of " + selected + " and " + name);
                selected = name;
            }
            return selected == null ? fallback.get() : in.get(selected, choices.get(selected));
        });
    }

    default JsonDecoder<T> validate(Predicate<T> valid, String requirement) {
        return validateWithContext(null, (context, value) -> valid.test(value), requirement);
    }

    default <C> JsonDecoder<T> validateWithContext(C parameters, BiPredicate<CodecContext<C>, T> valid,
                                                    String requirement) {
        return in -> {
            T value = decode(in);
            if (!valid.test(new CodecContext<>(parameters, in), value))
                throw new CodecException(in.path(), requirement + ", found " + value);
            return value;
        };
    }

    default JsonDecoder<T> withDefault(T fallback) {
        return in -> in.value() == null ? fallback : decode(in);
    }

    /** Unlike withDefault, treat an explicit JSON null as absent. */
    default JsonDecoder<T> nullOrMissing(T fallback) {
        return in -> in.value() == null || in.value().isJsonNull() ? fallback : decode(in);
    }

    default JsonDecoder<T> nullable() { return in -> in.required().isJsonNull() ? null : decode(in); }

    static <T> JsonDecoder<T> recursive(Supplier<JsonDecoder<T>> reader) { return in -> reader.get().decode(in); }

    /** Bound recursion by the number of enclosing definitions, independently for each sibling. */
    static <T> JsonDecoder<T> recursive(int levels, Function<JsonDecoder<T>, JsonDecoder<T>> schema) {
        if (levels < 1) return in -> { throw in.expected("shallower nesting"); };
        return schema.apply(recursive(() -> recursive(levels - 1, schema)));
    }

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
        return indexedList(new SizeRange(min, max), (index, value) -> value);
    }

    /** Filter by wire shape before decoding and retain original indices in diagnostics. */
    default JsonDecoder<List<T>> listWhere(Predicate<JsonElement> include) {
        return filterMap(include, Function.identity());
    }

    default <U> JsonDecoder<List<U>> indexedListWhere(Predicate<JsonElement> include, BiFunction<Integer, T, U> convert) {
        return in -> {
            var result = new ArrayList<U>();
            int size = in.array().size();
            for (int i = 0; i < size; i++) {
                var child = in.index(i);
                int index = i;
                if (include.test(child.value())) result.add(at(child, value -> convert.apply(index, decode(value))));
            }
            return List.copyOf(result);
        };
    }

    default <U> JsonDecoder<List<U>> filterMap(Predicate<JsonElement> include, Function<T, U> convert) {
        return indexedListWhere(include, (index, item) -> convert.apply(item));
    }

    default JsonDecoder<T> wrappedOrDirect(String key) {
        return in -> decode(in.value() instanceof JsonObject ? in.field(key) : in);
    }

    default JsonDecoder<T> primitiveOrDefault(T fallback) {
        return when(value -> value != null && value.isJsonPrimitive(), in -> fallback);
    }

    default JsonDecoder<Map<String, T>> membersWhere(Predicate<JsonElement> include) {
        return in -> members(name -> include.test(in.raw(name))).decode(in);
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
        return mapValues(include, false, (key, value) -> value);
    }

    /** Only independent entries may be skipped. Report every rejected value through the context. */
    default JsonDecoder<Map<String, T>> recoveringMembers(Predicate<String> include) {
        return mapValues(include, true, (key, value) -> value);
    }

    private <U> JsonDecoder<Map<String, U>> mapValues(Predicate<String> include, boolean recover, BiFunction<String, T, U> convert) {
        return in -> {
            var values = new LinkedHashMap<String, U>();
            for (String key : in.object().keySet()) {
                if (!include.test(key)) continue;
                try {
                    values.put(key, at(in.field(key), child -> convert.apply(key, decode(child))));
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

    default <U> JsonDecoder<Map<String, U>> mapValues(BiFunction<String, T, U> convert) {
        return mapValues(key -> true, false, convert);
    }

    default <K> JsonDecoder<Map<K, T>> keyedBy(Function<T, K> key, Duplicate duplicate) {
        return in -> {
            var values = new LinkedHashMap<K, T>();
            int size = in.array().size();
            for (int i = 0; i < size; i++) {
                var child = in.index(i);
                T value = decode(child);
                K name = at(child, ignored -> key.apply(value));
                if (values.containsKey(name)) {
                    if (duplicate == Duplicate.REJECT) throw child.expected("unique key " + name);
                    if (duplicate == Duplicate.FIRST) continue;
                }
                values.put(name, value);
            }
            return Collections.unmodifiableMap(values);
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
        return flattenedList(0, Integer.MAX_VALUE, remaining -> group);
    }

    /** Give each group the remaining budget before allocating or decoding its members. */
    static <T> JsonDecoder<List<T>> flattenedList(int min, int max, IntFunction<JsonDecoder<List<T>>> group) {
        var range = new SizeRange(min, max);
        return in -> {
            var values = new ArrayList<T>();
            int size = in.array().size();
            for (int i = 0; i < size; i++) {
                var item = in.index(i);
                int remaining = max - values.size();
                var next = group.apply(remaining).decode(item);
                if (next.size() > remaining) throw item.expected("at most " + remaining + " more entries");
                values.addAll(next);
            }
            range.check(values.size(), in.path());
            return Collections.unmodifiableList(values);
        };
    }

    default JsonDecoder<Map<String, T>> nonEmptyMap(int max) {
        return members(1, max);
    }

    default JsonDecoder<Map<String, T>> singleOrMap(Function<String, T> shorthand, int max) {
        return in -> {
            if (max < 1) throw in.expected("fewer entries");
            if (in.value() instanceof JsonObject) return nonEmptyMap(max).decode(in);
            String key = JsonCodecs.STRING.decode(in);
            return Map.of(key, shorthand.apply(key));
        };
    }

    default <K> JsonDecoder<List<T>> distinctBy(Function<T, K> key) {
        return keyedBy(key, Duplicate.REJECT).map(values -> List.copyOf(values.values()));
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
        return UnionCodec.dispatchedBy(tag, cases, (name, value) -> value);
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
