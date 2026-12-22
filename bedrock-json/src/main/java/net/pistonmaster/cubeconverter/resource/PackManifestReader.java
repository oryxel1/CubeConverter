package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.resource.PackManifest.Id;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

import static net.pistonmaster.cubeconverter.resource.Fields.*;

public final class PackManifestReader {
    private PackManifestReader() {}

    public record Module(String type, Id id, String description, String language, String entry) {}
    public record ScriptDependency(String moduleName, String version) {}
    public record Subpack(String folder, String name, Integer memoryTier) {}
    public record Metadata(List<String> authors, String license, String url, String productType,
                           Map<String, List<String>> generatedWith) {}

    /** A view of the original document. Optional sections are read only when requested. */
    public record Document(JsonObject source) {
        public PackManifest graph() { return read(source); }
        public int formatVersion() { return source.get("format_version").getAsInt(); }
        public JsonObject header() { return source.getAsJsonObject("header"); }
        public String name() { return text(header(), "name"); }
        public String description() { return text(header(), "description"); }
        public String packScope() { return text(header(), "pack_scope"); }
        public Boolean allowRandomSeed() { return flag(header(), "allow_random_seed"); }
        public Boolean lockTemplateOptions() { return flag(header(), "lock_template_options"); }
        public String minimumEngineVersion() { return engineVersion(header().get("min_engine_version")); }
        public String baseGameVersion() { return engineVersion(header().get("base_game_version")); }
        public List<String> capabilities() { return strings(source, "capabilities"); }

        public List<Module> modules() {
            return entries(source, "modules", m -> new Module(text(m, "type"), id(m),
                    text(m, "description"), text(m, "language"), text(m, "entry")));
        }

        public List<ScriptDependency> scripts() {
            var scripts = new ArrayList<ScriptDependency>();
            if (source.has("dependencies")) for (var entry : source.getAsJsonArray("dependencies")) {
                var value = entry.getAsJsonObject();
                if (value.has("module_name")) scripts.add(new ScriptDependency(text(value, "module_name"), version(value.get("version"))));
            }
            return List.copyOf(scripts);
        }

        public List<Subpack> subpacks() {
            return entries(source, "subpacks", s -> new Subpack(text(s, "folder_name"), text(s, "name"),
                    s.has("memory_tier") ? s.get("memory_tier").getAsInt() : null));
        }

        public Metadata metadata() {
            var data = object(source, "metadata");
            var tools = map(object(data, "generated_with"), v -> v.getAsJsonArray().asList().stream()
                    .map(JsonElement::getAsString).toList());
            return new Metadata(strings(data, "authors"), text(data, "license"), text(data, "url"),
                    text(data, "product_type"), tools);
        }
    }

    private static Boolean flag(JsonObject source, String field) {
        return source.has(field) ? source.get(field).getAsBoolean() : null;
    }

    private static List<String> strings(JsonObject source, String field) {
        return source.has(field) ? source.getAsJsonArray(field).asList().stream().map(JsonElement::getAsString).toList() : List.of();
    }

    private static <T> List<T> entries(JsonObject source, String field, Function<JsonObject, T> decode) {
        if (!source.has(field)) return List.of();
        return source.getAsJsonArray(field).asList().stream().map(JsonElement::getAsJsonObject).map(decode).toList();
    }

    /** Script module dependencies belong to the script host, not the pack graph. */
    public static PackManifest read(JsonObject manifest) {
        var dependencies = new ArrayList<Id>();
        if (manifest.has("dependencies")) for (var entry : manifest.getAsJsonArray("dependencies")) {
            var dependency = entry.getAsJsonObject();
            if (!dependency.has("module_name")) dependencies.add(id(dependency));
        }
        return new PackManifest(id(manifest.getAsJsonObject("header")), dependencies);
    }

    /** Map folder_name to the display name in manifest order. Selection is up to the host. */
    public static Map<String, String> subpacks(JsonObject manifest) {
        var folders = new LinkedHashMap<String, String>();
        if (manifest.has("subpacks")) for (var entry : manifest.getAsJsonArray("subpacks")) {
            var subpack = entry.getAsJsonObject();
            String folder = subpack.get("folder_name").getAsString();
            String name = subpack.has("name") ? subpack.get("name").getAsString() : folder;
            folders.put(folder, name);
        }
        return Collections.unmodifiableMap(folders);
    }

    private static Id id(JsonObject object) {
        var uuid = UUID.fromString(object.get("uuid").getAsString());
        return new Id(uuid, version(object.get("version")));
    }

    private static String version(JsonElement value) {
        if (value.isJsonObject()) {
            var v = value.getAsJsonObject();
            String version = part(v.get("major")) + "." + part(v.get("minor")) + "." + part(v.get("patch"));
            if (v.has("preRelease")) version += "-" + text(v, "preRelease");
            if (v.has("buildMeta")) version += "+" + text(v, "buildMeta");
            return version;
        }
        if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString())
            return value.getAsString();
        var parts = value.getAsJsonArray();
        if (parts.size() != 3) throw new IllegalArgumentException("Expected three version numbers");
        return engineVersion(value);
    }

    private static String engineVersion(JsonElement value) {
        if (value == null) return null;
        if (!value.isJsonArray()) return version(value);
        var result = new StringBuilder();
        for (var item : value.getAsJsonArray()) {
            if (result.length() != 0) result.append('.');
            result.append(part(item));
        }
        return result.toString();
    }

    private static int part(JsonElement value) {
        if (!value.getAsJsonPrimitive().isNumber()) throw new IllegalArgumentException("Invalid version");
        int number = value.getAsBigDecimal().intValueExact();
        if (number < 0) throw new IllegalArgumentException("Negative version");
        return number;
    }
}
