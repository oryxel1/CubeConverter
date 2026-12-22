package net.pistonmaster.cubeconverter.particle;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;

/**
 * An authored particle_effect. Keep component and event payloads intact, including
 * extensions the caller may support. The returned objects share the input tree.
 */
public record ParticleDefinition(String formatVersion, JsonObject description, JsonObject components,
                                 JsonObject curves, JsonObject events) {
    public static ParticleDefinition read(JsonObject document) throws IOException {
        var effect = object(document, "particle_effect", true);
        var description = object(effect, "description", true);
        var identifier = description.get("identifier");
        if (!string(identifier) || identifier.getAsString().isBlank())
            throw new IOException("Missing particle identifier");
        var version = document.get("format_version");
        if (version != null && !string(version)) throw new IOException("Invalid particle format version");
        return new ParticleDefinition(version == null ? null : version.getAsString(), description,
                object(effect, "components", true), object(effect, "curves", false), object(effect, "events", false));
    }

    public ParticleComponents parsedComponents() {
        return new ParticleComponents(components);
    }

    public String identifier() {
        return description.get("identifier").getAsString();
    }

    private static boolean string(JsonElement value) {
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString();
    }

    private static JsonObject object(JsonObject parent, String key, boolean required) throws IOException {
        var value = parent.get(key);
        if (value == null && !required) return new JsonObject();
        if (value == null || !value.isJsonObject()) throw new IOException("Expected particle object: " + key);
        return value.getAsJsonObject();
    }
}
