package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;

/** Discover definitions without decoding their contents or deciding pack precedence. */
@FunctionalInterface
public interface ResourceDocument {
    interface Sink {
        void add(String section, String name, JsonObject value);

        /** Collectors without a diagnostic channel skip malformed siblings. */
        default void invalid(JsonInput entry) {}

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
                for (String key : values.keySet()) {
                    if (values.get(key) instanceof JsonObject definition) sink.add(section, key, definition);
                    else sink.invalid(entries.field(key));
                }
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
        var document = root.object();
        for (var source : GeometrySource.discover(document)) {
            sink.add("geometry", source.identifier(), source.select(document));
        }
    }
}
