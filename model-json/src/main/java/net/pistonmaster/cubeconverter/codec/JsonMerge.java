package net.pistonmaster.cubeconverter.codec;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;

/** Layering operations for authored objects. Merge callbacks receive detached working copies. */
public final class JsonMerge {
    private JsonMerge() {}

    /** Copy ordinary properties, leaving fields with a dedicated merge rule to the caller. */
    public static JsonObject replace(JsonObject parent, JsonObject child, String... excluded) {
        var skip = Set.of(excluded);
        var result = new JsonObject();
        parent.entrySet().forEach(entry -> {
            if (!skip.contains(entry.getKey()))
                result.add(entry.getKey(), entry.getValue().deepCopy());
        });
        child.entrySet().forEach(entry -> {
            if (!skip.contains(entry.getKey())) result.add(entry.getKey(), entry.getValue().deepCopy());
        });
        return result;
    }

    /** Merge nested objects by name. Lists and scalars replace. The hook runs on the detached target. */
    public static JsonObject recursive(JsonObject parent, JsonObject child, BiConsumer<JsonObject, JsonObject> prepare) {
        var result = parent == null ? new JsonObject() : parent.deepCopy();
        overlay(result, child, prepare);
        return result;
    }

    private static void overlay(JsonObject target, JsonObject child, BiConsumer<JsonObject, JsonObject> prepare) {
        prepare.accept(target, child);
        child.entrySet().forEach(entry -> {
            String name = entry.getKey();
            if (target.get(name) instanceof JsonObject lower && entry.getValue() instanceof JsonObject higher)
                overlay(lower, higher, prepare);
            else target.add(name, entry.getValue().deepCopy());
        });
    }

    /**
     * Reuse the already detached parent from the previous merge. Copy incoming values before
     * merging and keep the first insertion position when a later layer replaces a key.
     */
    public static Map<String, JsonObject> byKey(JsonArray parent, JsonArray child, Function<JsonObject, String> key,
                                                 int limit, BiConsumer<JsonObject, JsonObject> merge) {
        var result = new LinkedHashMap<String, JsonObject>();
        if (parent != null) for (var entry : parent) {
            var value = entry.getAsJsonObject();
            String id = key.apply(value);
            if (!result.containsKey(id) && result.size() >= limit) throw new IllegalArgumentException("Too many entries");
            result.put(id, value);
        }
        if (child == null) return result;
        var seen = new HashSet<String>();
        for (var entry : child) {
            var value = entry.getAsJsonObject();
            String id = key.apply(value);
            if (id.isBlank() || !seen.add(id)) throw new IllegalArgumentException("Invalid or duplicate key " + id);
            if (!result.containsKey(id) && result.size() >= limit) throw new IllegalArgumentException("Too many entries");
            var copy = value.deepCopy();
            var previous = result.put(id, copy);
            merge.accept(previous, copy);
        }
        return result;
    }

    /** Combine detached arrays in place, applying inherited defaults only to entries from the parent. */
    public static void append(JsonObject parent, JsonObject child, String field, boolean reset, int limit,
                              Consumer<JsonElement> prepare) {
        var local = child.getAsJsonArray(field);
        int size = local == null ? 0 : local.size();
        var inherited = reset || parent == null ? null : parent.getAsJsonArray(field);
        if (size > limit || inherited != null && inherited.size() > limit - size)
            throw new IllegalArgumentException("Too many " + field);
        if (inherited == null) return;
        inherited.forEach(prepare);
        if (local != null) inherited.addAll(local);
        child.add(field, inherited);
    }

    public static <T> Set<T> flags(JsonInput fields, String name, JsonDecoder<T> decoder, Set<T> inherited) {
        var values = new LinkedHashSet<>(fields.get(name, decoder.orderedSet(), inherited));
        values.removeAll(fields.list("-" + name, decoder));
        values.addAll(fields.list("+" + name, decoder));
        return Collections.unmodifiableSet(values);
    }
}
