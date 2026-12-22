package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

final class Fields {
    private Fields() {}

    static JsonObject object(JsonObject parent, String key) {
        return parent.has(key) ? parent.getAsJsonObject(key) : new JsonObject();
    }

    static String text(JsonObject parent, String key) {
        return parent.has(key) ? parent.get(key).getAsString() : null;
    }

    static Float number(JsonObject parent, String key) {
        if (!parent.has(key)) return null;
        float value = parent.get(key).getAsFloat();
        if (!Float.isFinite(value)) throw new IllegalArgumentException("Invalid " + key);
        return value;
    }

    static <T> Map<String, T> map(JsonObject source, Function<JsonElement, T> read) {
        var result = new LinkedHashMap<String, T>();
        source.entrySet().forEach(entry -> result.put(entry.getKey(), read.apply(entry.getValue())));
        return Collections.unmodifiableMap(result);
    }
}
