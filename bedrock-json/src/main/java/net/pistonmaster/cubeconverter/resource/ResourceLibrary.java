package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.animation.AnimationClip;
import net.pistonmaster.cubeconverter.animation.AnimationController;
import net.pistonmaster.cubeconverter.codec.DecodeContext;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;
import net.pistonmaster.cubeconverter.model.impl.bedrock.BedrockGeometryModel;
import net.pistonmaster.cubeconverter.parser.bedrock.controller.RenderVisibility;
import net.pistonmaster.cubeconverter.parser.bedrock.geometry.BedrockGeometryParser;
import net.pistonmaster.cubeconverter.parser.bedrock.geometry.LegacyGeometry;
import net.pistonmaster.cubeconverter.particle.ParticleDefinition;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Function;

/** An isolated snapshot of parsed resource documents. Callers own file access and decoding. */
public final class ResourceLibrary {
    public record Pack(PackManifest manifest, Map<String, JsonObject> files) implements ResourceStack.Pack<JsonObject> {}
    public record Definition(PackManifest.Id pack, String path, JsonObject value, JsonElement formatVersion) {
        public Definition(PackManifest.Id pack, String path, JsonObject value) {
            this(pack, path, value, value.get("format_version"));
        }

        private Definition copy(JsonObject selected) {
            return new Definition(pack, path, selected.deepCopy(), formatVersion == null ? null : formatVersion.deepCopy());
        }
    }

    /** Bind discovery to the reader without decoding unselected definitions. */
    public record ResourceSchema<T>(String section, ResourceDocument discovery, Reader<T> reader) {
        @FunctionalInterface
        public interface Reader<T> {
            T read(JsonInput input, ResourceLibrary library, String identifier);
        }

        public static <T> ResourceSchema<T> described(String section, JsonDecoder<T> decoder) {
            return new ResourceSchema<>(section, ResourceDocument.single(section), (input, library, id) -> decoder.decode(input));
        }

        public static <T> ResourceSchema<T> named(String section, JsonDecoder<T> decoder) {
            return new ResourceSchema<>(section, ResourceDocument.named(section), (input, library, id) -> decoder.decode(input));
        }
    }

    public static final ResourceSchema<BedrockGeometryModel> GEOMETRIES = new ResourceSchema<>("geometry",
            ResourceDocument::geometries, (input, library, name) ->
            BedrockGeometryParser.parse(input.object(), library::document).stream()
                    .filter(model -> name.equals(model.identifier())).findFirst().orElse(null));

    public static final ResourceSchema<ClientItem> ITEMS = ResourceSchema.described("minecraft:item", ClientItem.DECODER);
    public static final ResourceSchema<ClientBiome> BIOMES = ResourceSchema.described("minecraft:client_biome", ClientBiome.DECODER);
    public static final ResourceSchema<FogSettings> FOG = ResourceSchema.described("minecraft:fog_settings", FogSettings.DECODER);
    public static final ResourceSchema<ParticleDefinition> PARTICLES = ResourceSchema.described("particle_effect", ParticleDefinition.DECODER);
    public static final ResourceSchema<BlockCulling> CULLING = ResourceSchema.described("minecraft:block_culling_rules", BlockCulling.DECODER);
    public static final ResourceSchema<SoundDefinition> SOUNDS = new ResourceSchema<>("sound_definitions",
            (in, sink) -> soundDefinitions(in.object()).forEach((name, value) -> sink.add("sound_definitions", name, value)),
            (in, library, id) -> SoundDefinition.DECODER.decode(in));
    public static final ResourceSchema<BlockEntry> BLOCKS = new ResourceSchema<>("blocks", ResourceDocument.blocks("blocks"),
            (in, library, id) -> BlockEntry.DECODER.decode(in));

    public static ResourceSchema<AnimationClip> clips(AnimationClip.Limits limits) {
        return ResourceIndex.Type.named("animations/", "animations", AnimationClip.decoder(limits)).schema();
    }

    public static ResourceSchema<AnimationController> controllers(AnimationController.Limits limits) {
        return ResourceIndex.Type.named("animation_controllers/", "animation_controllers", AnimationController.decoder(limits)).schema();
    }

    private static final List<ResourceSchema<?>> SINGLE = List.of(ITEMS, BIOMES, FOG, CULLING, PARTICLES);

    private static final Map<String, ResourceDocument> FILES = Map.of(
            "sounds/sound_definitions.json", SOUNDS.discovery,
            "blocks.json", BLOCKS.discovery,
            "biomes_client.json", ResourceDocument.named("biomes"),
            "textures/item_texture.json", ResourceDocument.whole("atlas", "items"),
            "textures/terrain_texture.json", ResourceDocument.whole("atlas", "terrain"),
            "sounds.json", ResourceDocument.whole("document", "sounds.json"),
            "skins.json", ResourceDocument.whole("document", "skins.json"),
            "manifest.json", ResourceDocument.whole("document", "manifest.json"));

    private static final List<ResourceDocument> ACTORS = List.of(
            ResourceDocument.actor("minecraft:client_entity"), ResourceDocument.actor("minecraft:attachable"));

    private static final List<ResourceDocument> SECTIONS = List.of(
            ResourceDocument.named("animations"), ResourceDocument.named("animation_controllers"),
            ResourceDocument.named("render_controllers"), GEOMETRIES.discovery);

    private record Key(String section, String name) {}

    private final Map<Key, Definition> index = new LinkedHashMap<>();

    public ResourceLibrary(List<Pack> packs) {
        this(packs, List.of());
    }

    public ResourceLibrary(List<Pack> packs, List<ResourceSchema<?>> additional) {
        for (var file : ResourceStack.visible(packs)) {
            index(new Definition(file.pack(), file.path(), file.value()), additional);
        }
    }

    private record Selected(JsonObject value, JsonInput source) {}

    /** Already layered documents must keep their input order, including repeated identifiers. */
    public static LibraryResult resolve(LibraryInput input, int[] targetVersion) {
        var actors = resolveActors(input.actors(), targetVersion);
        var selected = new LinkedHashMap<Key, Selected>();
        for (int i = 0; i < input.files().size(); i++) {
            var root = new JsonInput(input.files().get(i), "$.files[" + i + "]");
            for (var section : SECTIONS) section.read(root, (kind, id, value) ->
                    selected.put(new Key(kind, id), new Selected(value, root)));
        }
        var geometry = new LinkedHashMap<String, JsonObject>();
        var clips = new LinkedHashMap<String, JsonObject>();
        var controllers = new LinkedHashMap<String, JsonObject>();
        var renders = new LinkedHashMap<String, JsonObject>();
        var versions = new LinkedHashMap<String, String>();
        selected.forEach((key, entry) -> {
            if (key.section.equals("geometry")) geometry.put(key.name, entry.value);
            if (input.references().isEmpty() && key.section.equals("animations"))
                clips.put(key.name, entry.value.deepCopy());
        });
        for (String id : input.references().orElse(List.of())) {
            var clip = selected.get(new Key("animations", id));
            if (clip != null) clips.put(id, clip.value.deepCopy());
            var render = selected.get(new Key("render_controllers", id));
            if (render != null) renders.put(id, render.value.deepCopy());
            var controller = selected.get(new Key("animation_controllers", id));
            if (controller != null) {
                controllers.put(id, controller.value.deepCopy());
                versions.put(id, controller.source.get("format_version", JsonCodecs.TEXT, "1.10.0"));
            }
        }
        return new LibraryResult(actors, resolvedGeometry(geometry), clips, controllers, renders, versions);
    }

    private static Map<String, LibraryResult.Geometry> resolvedGeometry(Map<String, JsonObject> documents) {
        var result = new LinkedHashMap<String, LibraryResult.Geometry>();
        documents.forEach((id, doc) -> {
            if (doc.has("minecraft:geometry") || doc.has(id))
                result.put(id, new LibraryResult.Geometry(doc.deepCopy(), false));
            else BedrockGeometryParser.parse(doc, documents::get).stream().filter(model -> id.equals(model.identifier()))
                    .findFirst().ifPresent(model -> result.put(id, new LibraryResult.Geometry(model.toJson(), true)));
        });
        return result;
    }

    private static List<JsonObject> resolveActors(List<List<JsonObject>> groups, int[] targetVersion) {
        var layers = new LinkedHashMap<Key, EntityLayers>();
        for (var group : groups) {
            var candidates = new LinkedHashMap<Key, List<JsonObject>>();
            ResourceDocument.Sink collect = (kind, id, actor) ->
                    candidates.computeIfAbsent(new Key(kind, id), ignored -> new ArrayList<>()).add(actor);
            for (var doc : group) {
                var root = JsonInput.root(doc);
                for (var section : ACTORS) section.read(root, collect);
            }
            candidates.forEach((key, values) -> layers.computeIfAbsent(key, ignored -> new EntityLayers(targetVersion)).add(values));
        }
        var result = new ArrayList<JsonObject>();
        layers.forEach((key, layer) -> {
            var value = layer.result();
            if (value == null) return;
            var document = new JsonObject();
            document.add(key.section, value);
            result.add(document);
        });
        return result;
    }

    /** Read metadata without forcing sample decoding. Invalid samples remain isolated to their event. */
    public record SoundEntry(String name, JsonInput input) {
        public JsonObject source() { return input.object(); }

        public String category() {
            return input.get("category", JsonCodecs.TEXT.primitiveOrDefault(null), null);
        }

        public SoundDefinition definition() { return SoundDefinition.DECODER.decode(input); }
    }

    private static JsonInput soundCatalog(JsonInput root) {
        return root.has(SOUNDS.section) ? root.field(SOUNDS.section) : root;
    }

    private static final JsonDecoder<JsonObject> SOUND_SOURCE = in ->
            in.value() instanceof JsonObject value ? value : new JsonObject();

    public static final JsonDecoder<List<SoundEntry>> SOUND_ENTRIES = root -> {
        var catalog = soundCatalog(root);
        var entries = new ArrayList<SoundEntry>();
        for (String name : catalog.object().keySet()) {
            if (name.equals("format_version")) continue;
            var input = catalog.field(name);
            entries.add(new SoundEntry(name, input.withValue(SOUND_SOURCE.decode(input))));
        }
        return List.copyOf(entries);
    };

    /** A malformed higher definition still masks the lower event with the same name. */
    public static <T> Map<String, T> overlaySounds(Map<String, T> base, Iterable<PackFiles<byte[]>> layers,
                                                   Function<SoundDefinition, T> compile,
                                                   BiConsumer<String, IllegalArgumentException> report) {
        var sounds = new LinkedHashMap<>(base);
        for (var layer : layers) {
            byte[] bytes = layer.get("sounds/sound_definitions.json");
            if (bytes == null) continue;
            for (var entry : SOUND_ENTRIES.decode(PackJson.object(new String(bytes, StandardCharsets.UTF_8)))) {
                try {
                    sounds.put(entry.name(), compile.apply(entry.definition()));
                } catch (IllegalArgumentException invalid) {
                    sounds.remove(entry.name());
                    report.accept(entry.name(), invalid);
                }
            }
        }
        return Map.copyOf(sounds);
    }

    /** Decode one catalog without assigning a pack priority or copying its values. */
    public static Map<String, JsonObject> soundDefinitions(JsonObject document) {
        return SOUND_SOURCE.members(key -> !key.equals("format_version")).decode(soundCatalog(JsonInput.root(document)));
    }

    /** Single-definition documents retain format_version for the typed readers. */
    public static String identifier(JsonObject document, String section) {
        return ResourceDocument.identifier(JsonInput.root(document).field(section));
    }

    /** Names in discovery order, with the highest priority definition at each key. */
    public List<String> names(String section) {
        return index.keySet().stream().filter(key -> key.section.equals(section)).map(Key::name).toList();
    }

    private void index(Definition file, List<ResourceSchema<?>> additional) {
        var input = new JsonInput(file.value, file.path);
        ResourceDocument.Sink sink = (section, name, value) -> put(file, section, name, value);
        for (var schema : additional) schema.discovery.read(input, sink);
        for (var single : SINGLE) single.discovery.read(input, sink);
        var document = input.has(SOUNDS.section) ? SOUNDS.discovery : FILES.get(file.path);
        if (document != null) document.read(input, sink);
        else {
            for (var section : SECTIONS) section.read(input, sink);
            for (var section : ACTORS) section.read(input, sink);
        }
    }

    private void put(Definition file, String section, String name, JsonObject value) {
        index.put(new Key(section, name), file.copy(value));
    }

    public Optional<Definition> find(String section, String name) {
        var entry = index.get(new Key(section, name));
        return entry == null ? Optional.empty() : Optional.of(entry.copy(entry.value));
    }

    public <T> Optional<T> get(ResourceSchema<T> type, String identifier) {
        return get(type, identifier, DecodeContext.DEFAULT);
    }

    public <T> Optional<T> get(ResourceSchema<T> type, String identifier, DecodeContext context) {
        return find(type.section, identifier).map(entry -> {
            var settings = context;
            if (context.formatVersion() == null && entry.formatVersion != null) {
                // Older catalogs also use opaque or numeric version tags. Keep them available as source metadata.
                var version = BedrockCodecs.FORMAT_VERSION.tryDecode(entry.formatVersion);
                if (version.successful()) settings = settings.withVersion(version.value());
            }
            return type.reader.read(new JsonInput(entry.value, entry.path, settings), this, identifier);
        });
    }

    public Optional<ClientItem> item(String identifier) {
        return get(ITEMS, identifier);
    }

    public Optional<TextureAtlas.Tile> itemIcon(String identifier, String variant) {
        return item(identifier).flatMap(item -> tile("items", item.icons().getOrDefault(variant, item.icon())));
    }

    public Optional<TextureAtlas.Tile> blockTexture(String identifier, String face) {
        return get(BLOCKS, identifier).flatMap(entry -> {
            var textures = entry.textures();
            String side = face.equals("up") || face.equals("down") ? null : textures.get("side");
            return tile("terrain", textures.getOrDefault(face, side == null ? textures.get("*") : side));
        });
    }

    private Optional<TextureAtlas.Tile> tile(String atlas, String key) {
        if (key == null) return Optional.empty();
        var entry = index.get(new Key("atlas", atlas));
        if (entry == null) return Optional.empty();
        var data = new JsonInput(entry.value, entry.path).objectOrEmpty("texture_data");
        return Optional.ofNullable(data.get(key, TextureAtlas.OPTIONAL_TILE, null));
    }

    public Optional<FogSettings> biomeFog(String identifier) {
        return get(BIOMES, identifier).map(ClientBiome::fogIdentifier)
                .or(() -> find("biomes", identifier).map(entry -> new ClientBiome.Legacy(entry.value).fogIdentifier()))
                .flatMap(name -> get(FOG, name));
    }

    public Optional<SoundDefinition> sound(String name) {
        return get(SOUNDS, name);
    }

    public Optional<SoundDefinition> namedSound(String name) {
        return find("document", "sounds.json").map(entry -> SoundEvents.read(entry.value).named().get(name))
                .map(SoundEvents.Sound::name).flatMap(this::sound);
    }

    public Optional<SkinPack> skins(Map<String, String> translations) {
        return find("document", "skins.json").map(entry -> SkinPack.read(entry.value, translations));
    }

    public Optional<JsonObject> skinGeometry(SkinPack.Skin skin) {
        var source = document(skin.geometry());
        return source == null ? Optional.empty() : Optional.of(LegacyGeometry.resolveSkin(source, skin.geometry(), this::document));
    }

    public <P, B, E extends Exception> Optional<RenderVisibility<P, B>> actorVisibility(
            String identifier, RenderVisibility.Compiler<P, E> compiler, Function<String, B> pattern) throws E {
        var actor = index.get(new Key("minecraft:client_entity", identifier));
        if (actor == null) return Optional.empty();
        return Optional.of(RenderVisibility.read(actor.value.getAsJsonObject("description"),
                name -> find("render_controllers", name).map(Definition::value).orElse(null), compiler, pattern));
    }

    public Optional<BedrockGeometryModel> actorGeometry(String identifier, String alias) {
        return find("minecraft:client_entity", identifier).map(entry -> entry.value.getAsJsonObject("description"))
                .map(description -> description.getAsJsonObject("geometry")).map(geometry -> JsonInput.root(geometry).text(alias))
                .flatMap(this::geometry);
    }

    private JsonObject document(String name) {
        var entry = index.get(new Key(GEOMETRIES.section, name));
        return entry == null ? null : entry.value.deepCopy();
    }

    public Optional<BedrockGeometryModel> geometry(String name) {
        return get(GEOMETRIES, name);
    }
}
