package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonObject;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

/** Index authored actor documents before compiling only the clips and controllers in use. */
public enum ActorDefinitions {
    ANIMATIONS("animations"),
    CONTROLLERS("animation_controllers"),
    RENDER_CONTROLLERS("render_controllers");

    public record Definition<T>(T value, String formatVersion) {}

    /** Keep native tree references when the host uses another JSON implementation. */
    public record Section<T>(String version, Iterable<String> names, Function<String, T> value) {}

    private final String field;

    ActorDefinitions(String field) {
        this.field = field;
    }

    @FunctionalInterface
    public interface Reader<T, E extends Exception> {
        Section<T> read(String path, byte[] bytes, String field) throws E;
    }

    public Map<String, Definition<JsonObject>> layer(PackFiles<byte[]> files, boolean rejectConflicts) {
        return layer(files, (path, bytes, section) -> {
            var document = PackJson.object(new String(bytes, StandardCharsets.UTF_8));
            var values = document.getAsJsonObject(section);
            if (values == null) return null;
            String version = document.has("format_version") ? document.get("format_version").getAsString() : null;
            return new Section<>(version, values.keySet(), values::getAsJsonObject);
        }, rejectConflicts);
    }

    /** Later documents replace earlier entries. Strict layers reject conflicting controller definitions. */
    public <T, E extends Exception> Map<String, Definition<T>> layer(PackFiles<byte[]> files, Reader<T, E> reader,
                                                                    boolean rejectConflicts) throws E {
        var local = new LinkedHashMap<String, Definition<T>>();
        for (String path : files.files(field + "/", ".json")) {
            var section = reader.read(path, files.get(path), field);
            if (section == null) continue;
            String version = section.version == null ? "1.10.0" : section.version;
            for (String key : section.names) {
                var value = new Definition<>(section.value.apply(key), version);
                String name = this == ANIMATIONS ? BedrockNames.lowercase(key) : key;
                var previous = local.put(name, value);
                if (rejectConflicts && this != ANIMATIONS && previous != null && !previous.equals(value))
                    throw new IllegalArgumentException("Ambiguous " + field + " identifier " + name + " in " + path);
            }
        }
        return Map.copyOf(local);
    }
}
