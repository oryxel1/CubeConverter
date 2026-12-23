package net.pistonmaster.cubeconverter.codec;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;

/** An inheritance rule for a child document and its resolved parent. */
@FunctionalInterface
public interface MergeSchema<T> {
    T merge(T parent, JsonObject child);

    static MergeSchema<JsonObject> recursive(BiConsumer<JsonObject, JsonObject> reset) {
        return (parent, child) -> JsonMerge.recursive(parent, child, reset);
    }

    /** Retain authored child order, then fill missing defaults recursively. */
    static JsonObject inherit(JsonObject parent, JsonObject child) {
        var result = child.deepCopy();
        fill(result, parent);
        return result;
    }

    private static void fill(JsonObject target, JsonObject defaults) {
        for (var entry : defaults.entrySet()) {
            var current = target.get(entry.getKey());
            if (current == null) target.add(entry.getKey(), entry.getValue().deepCopy());
            else if (current instanceof JsonObject child && entry.getValue() instanceof JsonObject parent)
                fill(child, parent);
        }
    }

    /** The parent is a detached accumulator. Ordinary fields replace, named entries retain their first position. */
    static MergeSchema<JsonObject> keyed(String field, Function<JsonObject, String> key, int limit,
                                         EntryMerge merge, Consumer<Map<String, JsonObject>> finish) {
        return (parent, child) -> {
            var result = JsonMerge.replace(parent, child, field);
            var entries = JsonMerge.byKey(parent.getAsJsonArray(field), child.getAsJsonArray(field),
                    key, limit, (base, entry) -> merge.apply(result, base, entry));
            finish.accept(entries);
            var array = new JsonArray();
            entries.values().forEach(array::add);
            result.add(field, array);
            return result;
        };
    }

    @FunctionalInterface
    interface EntryMerge {
        void apply(JsonObject result, JsonObject parent, JsonObject child);
    }

    /** Append inherited entries unless a child explicitly resets an existing list. */
    static void append(JsonObject parent, JsonObject child, String field, String reset, int limit,
                       Consumer<JsonElement> prepare) {
        boolean clear = parent != null && parent.has(field) && JsonInput.root(child).flag(reset);
        JsonMerge.append(parent, child, field, clear, limit, prepare);
    }

    /** Keep accepted wire names next to their inheritance policy. */
    record Field<V>(Set<String> names, MergeSchema<V> rule) {
        public Field { names = Set.copyOf(names); }

        public V read(JsonObject child, V inherited) { return rule.merge(inherited, child); }
    }

    static <V> Field<V> replace(String name, JsonDecoder<V> decoder) {
        return new Field<>(Set.of(name), (parent, child) -> JsonInput.root(child).get(name, decoder, parent));
    }

    static <V> Field<Set<V>> flags(String name, JsonDecoder<V> decoder) {
        return new Field<>(Set.of(name, "+" + name, "-" + name),
                (parent, child) -> JsonMerge.flags(JsonInput.root(child), name, decoder, parent));
    }
}
