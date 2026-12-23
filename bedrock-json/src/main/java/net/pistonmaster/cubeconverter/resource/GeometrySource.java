package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.codec.JsonInput;

import java.util.ArrayList;
import java.util.List;

/** A pointer into a modern geometry array or a legacy named definition. Retains no JSON tree. */
public record GeometrySource(String identifier, String key, int element) {
    public boolean modern() { return element >= 0; }

    public static List<GeometrySource> discover(JsonObject document) {
        var result = new ArrayList<GeometrySource>();
        var input = JsonInput.root(document);
        String section = "minecraft:geometry";
        if (document.get(section) instanceof JsonArray array) {
            for (int i = 0; i < array.size(); i++) {
                String id = ResourceDocument.identifier(JsonInput.root(array.get(i)));
                result.add(new GeometrySource(id, section, i));
            }
        }
        for (String key : document.keySet()) {
            if (key.startsWith("geometry.")) {
                result.add(new GeometrySource(input.key(key, BedrockCodecs.GEOMETRY_KEY).name(), key, -1));
            }
        }
        return List.copyOf(result);
    }

    public JsonObject select(JsonObject document) {
        var selected = new JsonObject();
        if (document.has("format_version")) selected.add("format_version", document.get("format_version").deepCopy());
        if (modern()) {
            var array = new JsonArray(1);
            array.add(document.getAsJsonArray(key).get(element).deepCopy());
            selected.add(key, array);
        } else {
            selected.add(key, document.get(key).deepCopy());
        }
        return selected;
    }
}
