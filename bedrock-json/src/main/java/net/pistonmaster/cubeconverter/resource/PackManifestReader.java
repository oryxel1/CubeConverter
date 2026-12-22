package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.codec.JsonCodec;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;
import net.pistonmaster.cubeconverter.resource.PackManifest.Id;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static net.pistonmaster.cubeconverter.codec.JsonCodecs.*;
import static net.pistonmaster.cubeconverter.codec.JsonField.field;
import static net.pistonmaster.cubeconverter.resource.Fields.*;

public final class PackManifestReader {
    private PackManifestReader() {}

    public record Module(String type, Id id, String description, String language, String entry) {}
    public record ScriptDependency(String moduleName, String version) {}
    public record Subpack(String folder, String name, Integer memoryTier) {}
    public record Metadata(List<String> authors, String license, String url, String productType,
                           Map<String, List<String>> generatedWith) {}

    public static final JsonCodec<Subpack> SUBPACK = JsonCodec.object(
            field("folder_name", STRING, Subpack::folder).optional(),
            field("name", STRING, Subpack::name).optional(),
            field("memory_tier", INT, Subpack::memoryTier).optional(),
            Subpack::new);

    public static final JsonCodec<Metadata> METADATA = JsonCodec.object(
            field("authors", STRING.list(), Metadata::authors).defaulted(List.of()),
            field("license", STRING, Metadata::license).optional(),
            field("url", STRING, Metadata::url).optional(),
            field("product_type", STRING, Metadata::productType).optional(),
            field("generated_with", STRING.list().map(), Metadata::generatedWith).defaulted(Map.of()),
            Metadata::new);

    private static final JsonCodec<Integer> PART = INT.validate(value -> value >= 0, "Negative version");
    public static final JsonDecoder<String> VERSION = JsonDecoder.of(input -> {
        if (input.value() instanceof JsonObject version) {
            String result = input.get("major", PART) + "." + input.get("minor", PART) + "." + input.get("patch", PART);
            if (version.has("preRelease")) result += "-" + text(version, "preRelease");
            if (version.has("buildMeta")) result += "+" + text(version, "buildMeta");
            return result;
        }
        if (input.value() instanceof JsonArray) {
            if (input.array().size() != 3) throw input.expected("three version numbers");
            return versionParts(input);
        }
        return STRING.decode(input);
    });
    private static final JsonCodec<UUID> UUID_VALUE = STRING.xmap(UUID::fromString, UUID::toString);
    private static final JsonDecoder<Id> ID = input -> new Id(input.get("uuid", UUID_VALUE), input.get("version", VERSION));
    private static final JsonDecoder<Module> MODULE = input -> new Module(input.get("type", STRING, null),
            ID.decode(input), input.get("description", STRING, null), input.get("language", STRING, null),
            input.get("entry", STRING, null));
    public static final JsonDecoder<Document> DOCUMENT = input -> new Document(input.object());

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
        public List<String> capabilities() { return new JsonInput(source, "$").get("capabilities", STRING.list(), List.of()); }

        public List<Module> modules() {
            return new JsonInput(source, "$").get("modules", MODULE.list(), List.of());
        }

        public List<ScriptDependency> scripts() {
            var scripts = new ArrayList<ScriptDependency>();
            if (source.has("dependencies")) for (var entry : source.getAsJsonArray("dependencies")) {
                var value = entry.getAsJsonObject();
                if (value.has("module_name")) scripts.add(new ScriptDependency(text(value, "module_name"), VERSION.decode(value.get("version"))));
            }
            return List.copyOf(scripts);
        }

        public List<Subpack> subpacks() {
            return new JsonInput(source, "$").get("subpacks", SUBPACK.list(), List.of());
        }

        public Metadata metadata() {
            return METADATA.decode(object(source, "metadata"), "$.metadata");
        }
    }

    private static Boolean flag(JsonObject source, String field) {
        return source.has(field) ? source.get(field).getAsBoolean() : null;
    }

    /** Script module dependencies belong to the script host, not the pack graph. */
    public static PackManifest read(JsonObject manifest) {
        var dependencies = new ArrayList<Id>();
        if (manifest.has("dependencies")) for (var entry : manifest.getAsJsonArray("dependencies")) {
            var dependency = entry.getAsJsonObject();
            if (!dependency.has("module_name")) dependencies.add(ID.decode(dependency));
        }
        return new PackManifest(ID.decode(manifest.get("header"), "$.header"), dependencies);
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

    private static String engineVersion(JsonElement value) {
        if (value == null) return null;
        return value instanceof JsonArray ? versionParts(new JsonInput(value, "$.header")) : VERSION.decode(value);
    }

    private static String versionParts(JsonInput input) {
        var result = new StringBuilder();
        for (int i = 0; i < input.array().size(); i++) {
            if (i != 0) result.append('.');
            result.append(PART.decode(input.index(i)));
        }
        return result.toString();
    }
}
