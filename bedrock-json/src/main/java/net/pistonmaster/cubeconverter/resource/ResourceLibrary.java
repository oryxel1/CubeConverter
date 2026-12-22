package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.model.impl.bedrock.BedrockGeometryModel;
import net.pistonmaster.cubeconverter.parser.bedrock.geometry.BedrockGeometryParser;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** An isolated snapshot of parsed resource documents. Callers own file access and decoding. */
public final class ResourceLibrary {
    public record Pack(PackManifest manifest, Map<String, JsonObject> files) implements ResourceStack.Pack<JsonObject> {}
    public record Definition(PackManifest.Id pack, String path, JsonObject value) {}
    private record Key(String section, String name) {}

    private final Map<Key, Definition> index = new HashMap<>();

    public ResourceLibrary(List<Pack> packs) {
        for (var file : ResourceStack.visible(packs)) {
            index(new Definition(file.pack(), file.path(), file.value()));
        }
    }

    private void index(Definition file) {
        var json = file.value;
        for (String section : List.of("animations", "animation_controllers", "render_controllers")) {
            if (json.get(section) instanceof JsonObject definitions)
                definitions.entrySet().forEach(entry -> put(file, section, entry.getKey(), entry.getValue().getAsJsonObject()));
        }
        for (String section : List.of("minecraft:client_entity", "minecraft:attachable")) {
            if (json.get(section) instanceof JsonObject actor) put(file, section, identifier(actor), actor);
        }
        if (json.get("minecraft:geometry") instanceof JsonArray geometries) {
            for (var geometry : geometries) {
                var document = new JsonObject();
                var array = new JsonArray();
                array.add(geometry);
                document.add("minecraft:geometry", array);
                if (json.has("format_version")) document.add("format_version", json.get("format_version"));
                put(file, "geometry", identifier(geometry.getAsJsonObject()), document);
            }
        }
        for (var entry : json.entrySet()) {
            String key = entry.getKey();
            if (!key.startsWith("geometry.")) continue;
            int separator = key.indexOf(":geometry.");
            var document = new JsonObject();
            document.add(key, entry.getValue());
            if (json.has("format_version")) document.add("format_version", json.get("format_version"));
            put(file, "geometry", separator < 0 ? key : key.substring(0, separator), document);
        }
    }

    private static String identifier(JsonObject object) {
        return object.getAsJsonObject("description").get("identifier").getAsString();
    }

    private void put(Definition file, String section, String name, JsonObject value) {
        index.put(new Key(section, name), new Definition(file.pack, file.path, value.deepCopy()));
    }

    public Optional<Definition> find(String section, String name) {
        var entry = index.get(new Key(section, name));
        return entry == null ? Optional.empty() : Optional.of(new Definition(entry.pack, entry.path, entry.value.deepCopy()));
    }

    private JsonObject document(String name) {
        var entry = index.get(new Key("geometry", name));
        return entry == null ? null : entry.value.deepCopy();
    }

    public Optional<BedrockGeometryModel> geometry(String name) {
        var source = document(name);
        if (source == null) return Optional.empty();
        return BedrockGeometryParser.parse(source, this::document).stream()
                .filter(model -> name.equals(model.identifier())).findFirst();
    }
}
