package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonInput;

/** Discover definitions without decoding their contents or deciding pack precedence. */
@FunctionalInterface
interface ResourceDocument {
    interface Sink {
        void add(String section, String name, JsonObject value);
    }

    void read(JsonInput root, Sink sink);

    static String identifier(JsonInput input) {
        return input.field("description").get("identifier", JsonCodecs.STRING);
    }

    static ResourceDocument whole(String section, String name) {
        return (root, sink) -> sink.add(section, name, root.object());
    }

    static ResourceDocument single(String section) {
        return (root, sink) -> {
            if (root.raw(section) instanceof JsonObject)
                sink.add(section, identifier(root.field(section)), root.object());
        };
    }

    static ResourceDocument actor(String section) {
        return (root, sink) -> {
            if (root.raw(section) instanceof JsonObject actor)
                sink.add(section, identifier(root.field(section)), actor);
        };
    }

    static ResourceDocument named(String section) {
        return (root, sink) -> {
            if (root.raw(section) instanceof JsonObject values) {
                var entries = root.field(section);
                for (String key : values.keySet()) sink.add(section, key, entries.field(key).object());
            }
        };
    }

    static ResourceDocument blocks(String section) {
        return (root, sink) -> root.object().entrySet().forEach(entry -> {
            if (!entry.getKey().equals("format_version") && entry.getValue() instanceof JsonObject block)
                sink.add(section, entry.getKey(), block);
        });
    }

    static void geometries(JsonInput root, Sink sink) {
        String section = "minecraft:geometry";
        if (root.raw(section) instanceof JsonArray values) {
            var models = root.field(section);
            for (int i = 0; i < values.size(); i++) {
                var model = models.index(i);
                var array = new JsonArray(1);
                array.add(model.value());
                sink.add("geometry", identifier(model), versioned(root, section, array));
            }
        }
        for (String key : root.object().keySet()) {
            if (!key.startsWith("geometry.")) continue;
            int separator = key.indexOf(":geometry.");
            String name = separator < 0 ? key : key.substring(0, separator);
            sink.add("geometry", name, versioned(root, key, root.raw(key)));
        }
    }

    private static JsonObject versioned(JsonInput root, String key, JsonElement value) {
        var document = new JsonObject();
        document.add(key, value);
        if (root.has("format_version")) document.add("format_version", root.raw("format_version"));
        return document;
    }
}
