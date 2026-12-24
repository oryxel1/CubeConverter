package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.pistonmaster.cubeconverter.codec.FormatVersion;
import net.pistonmaster.cubeconverter.codec.JsonCodec;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;
import net.pistonmaster.cubeconverter.resource.PackManifest.Id;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static net.pistonmaster.cubeconverter.codec.JsonCodecs.*;

public final class PackManifestReader {
    public static final int MAX_PERFORMANCE_TIER = 5;

    private PackManifestReader() {}

    public record Module(String type, Id id, String description, String language, String entry) {}
    public record ScriptDependency(String moduleName, String version) {}
    public record Subpack(String folder, String name, Integer memoryTier, Integer memoryPerformanceTier) {
        private Integer selectionTier() {
            if (memoryTier != null || memoryPerformanceTier == null) return null;
            return Math.min(memoryPerformanceTier, MAX_PERFORMANCE_TIER);
        }

        public Subpack(String folder, String name, Integer memoryTier) { this(folder, name, memoryTier, null); }
    }
    public sealed interface Setting permits Label, Slider, Toggle, Dropdown, MultiSelect {
        String text();
    }
    public record Label(String text) implements Setting {}
    public record Slider(String name, String text, float min, float max, float step, float defaultValue) implements Setting {}
    public record Toggle(String name, String text, boolean defaultValue) implements Setting {}
    public record Option(String name, String text) {}
    public record Dropdown(String name, String text, List<Option> options, String defaultValue) implements Setting {}
    public record MultiSelect(String name, String text, List<Option> options, List<String> defaults,
                              String selectionText) implements Setting {}

    private static final JsonDecoder<Option> OPTION = in -> new Option(in.get("name", STRING), in.get("text", STRING));
    private static final JsonDecoder<Setting> SETTING = in -> {
        String text = in.get("text", STRING);
        String type = in.get("type", STRING);
        if (type.equals("label")) return new Label(text);
        String name = in.get("name", STRING);
        return switch (type) {
            case "toggle" -> new Toggle(name, text, in.get("default", BOOLEAN));
            case "slider" -> new Slider(name, text, in.get("min", FLOAT), in.get("max", FLOAT),
                    in.get("step", FLOAT), in.get("default", FLOAT));
            case "dropdown" -> new Dropdown(name, text, in.get("options", OPTION.list(2, 20)), in.get("default", STRING));
            case "multiselect" -> new MultiSelect(name, text, in.get("options", OPTION.list(2, 20)),
                    in.get("defaults", STRING.list(0, 20)), in.get("selection_text", STRING, ""));
            default -> throw in.field("type").expected("manifest setting type");
        };
    };

    public record Metadata(List<String> authors, String license, String url, String productType,
                           Map<String, List<String>> generatedWith) {}

    public static final JsonCodec<Subpack> SUBPACK = JsonCodec.object(
            STRING.optionalFieldOf("folder_name", Subpack::folder),
            STRING.optionalFieldOf("name", Subpack::name),
            INT.optionalFieldOf("memory_tier", Subpack::memoryTier),
            INT.range(0, Integer.MAX_VALUE).optionalFieldOf("memory_performance_tier", Subpack::memoryPerformanceTier),
            Subpack::new);

    public static final JsonCodec<Metadata> METADATA = JsonCodec.object(
            STRING.list().fieldOf("authors", Metadata::authors).defaulted(List.of()),
            STRING.optionalFieldOf("license", Metadata::license),
            STRING.optionalFieldOf("url", Metadata::url),
            STRING.optionalFieldOf("product_type", Metadata::productType),
            STRING.list().map().fieldOf("generated_with", Metadata::generatedWith).defaulted(Map.of()),
            Metadata::new);

    private static final JsonDecoder<Boolean> FLAG = JsonDecoder.of(in -> in.required().getAsBoolean());
    public static final JsonDecoder<String> VERSION = BedrockCodecs.PACK_VERSION;
    private static final JsonDecoder<Id> ID = input -> new Id(input.get("uuid", UUID_VALUE), input.get("version", VERSION));
    private static final JsonDecoder<Module> MODULE = input -> new Module(input.get("type", STRING, null),
            ID.decode(input), input.get("description", STRING, null), input.get("language", STRING, null),
            input.get("entry", STRING, null));
    public static final JsonDecoder<Document> DOCUMENT = input -> new Document(input.object());

    /** A view of the original document. Optional sections are read only when requested. */
    public record Document(JsonObject source) {
        private JsonInput input() { return JsonInput.root(source); }
        private JsonInput headerInput() { return input().field("header"); }
        public PackManifest graph() { return read(source); }
        public int formatVersion() { return input().get("format_version", in -> in.required().getAsInt()); }
        public JsonObject header() { return headerInput().object(); }
        public String name() { return headerInput().text("name"); }
        public String description() { return headerInput().text("description"); }
        public String packScope() { return headerInput().text("pack_scope"); }
        public Boolean platformLocked() { return headerInput().get("platform_locked", BOOLEAN, null); }
        public Boolean hasEducationMetadata() { return input().get("has_education_metadata", BOOLEAN, null); }
        public String packOptimizationVersion() { return headerInput().get("pack_optimization_version", TEXT, null); }
        public Boolean allowRandomSeed() { return headerInput().get("allow_random_seed", FLAG, null); }
        public Boolean lockTemplateOptions() { return headerInput().get("lock_template_options", FLAG, null); }
        public boolean supportsEngine(FormatVersion target) {
            String minimum = minimumEngineVersion();
            return minimum == null || BedrockCodecs.ENGINE_VERSION.decode(new JsonPrimitive(minimum)).compareTo(target) <= 0;
        }

        public String minimumEngineVersion() { return headerInput().get("min_engine_version", BedrockCodecs.MIN_ENGINE_VERSION, null); }
        public String baseGameVersion() { return headerInput().get("base_game_version", BedrockCodecs.MIN_ENGINE_VERSION, null); }
        public List<String> capabilities() { return input().list("capabilities", STRING); }

        public List<Module> modules() {
            return input().list("modules", MODULE);
        }

        public List<ScriptDependency> scripts() { return dependencies(input(), true, SCRIPT); }
        public List<Setting> settings() { return input().list("settings", SETTING); }

        /** Legacy declarations take precedence even when the pack also supplies performance tiers. */
        public Subpack preferredSubpack(int deviceTier) {
            Subpack best = null;
            var choices = subpacks();
            boolean legacy = true;
            for (var candidate : choices) {
                Integer tier = candidate.selectionTier();
                if (tier == null) continue;
                legacy = false;
                if (tier <= deviceTier && (best == null || tier >= best.selectionTier())) best = candidate;
            }
            return legacy && !choices.isEmpty() ? choices.get(choices.size() - 1) : best;
        }

        public List<Subpack> subpacks() { return input().list("subpacks", SUBPACK); }
        public Metadata metadata() { return METADATA.decode(input().objectOrEmpty("metadata")); }
    }

    private static final JsonDecoder<ScriptDependency> SCRIPT = in ->
            new ScriptDependency(in.text("module_name"), in.get("version", VERSION));

    /** Keep script and pack dependencies lazy and report the original array index on failure. */
    private static <T> List<T> dependencies(JsonInput root, boolean scripts, JsonDecoder<T> decoder) {
        return root.list("dependencies", INPUT).stream()
                .filter(in -> in.has("module_name") == scripts).map(decoder::decode).toList();
    }

    public static final JsonDecoder<PackManifest> GRAPH = in ->
            new PackManifest(in.get("header", ID), dependencies(in, false, ID));

    public static PackManifest read(JsonObject manifest) { return GRAPH.decode(manifest); }

    /** Map folder_name to the display name in manifest order. Selection is up to the host. */
    public static Map<String, String> subpacks(JsonObject manifest) {
        var folders = new LinkedHashMap<String, String>();
        for (var subpack : JsonInput.root(manifest).list("subpacks", INPUT)) {
            String folder = subpack.get("folder_name", TEXT);
            folders.put(folder, subpack.get("name", TEXT, folder));
        }
        return Collections.unmodifiableMap(folders);
    }
}
