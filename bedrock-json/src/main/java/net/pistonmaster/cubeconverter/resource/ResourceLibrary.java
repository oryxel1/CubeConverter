package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.codec.DecodeContext;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;
import net.pistonmaster.cubeconverter.model.impl.bedrock.BedrockGeometryModel;
import net.pistonmaster.cubeconverter.parser.bedrock.controller.RenderVisibility;
import net.pistonmaster.cubeconverter.parser.bedrock.geometry.BedrockGeometryParser;
import net.pistonmaster.cubeconverter.parser.bedrock.geometry.LegacyGeometry;
import net.pistonmaster.cubeconverter.particle.ParticleDefinition;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/** An isolated snapshot of parsed resource documents. Callers own file access and decoding. */
public final class ResourceLibrary {
    public record Pack(PackManifest manifest, Map<String, JsonObject> files) implements ResourceStack.Pack<JsonObject> {}
    public record Definition(PackManifest.Id pack, String path, JsonObject value) {}

    /** Decode a selected definition only when requested. Geometry also needs the parent lookup. */
    public record ResourceType<T>(String section, Reader<T> reader) {
        @FunctionalInterface
        public interface Reader<T> {
            T read(JsonInput input, ResourceLibrary library, String identifier);
        }

        public ResourceType(String section, JsonDecoder<T> decoder) {
            this(section, (input, library, identifier) -> decoder.decode(input));
        }
    }

    public static final ResourceType<BedrockGeometryModel> GEOMETRIES = new ResourceType<>("geometry",
            (input, library, name) -> BedrockGeometryParser.parse(input.object(), library::document).stream()
                    .filter(model -> name.equals(model.identifier())).findFirst().orElse(null));

    public static final ResourceType<ClientItem> ITEMS = new ResourceType<>("minecraft:item", ClientItem.DECODER);
    public static final ResourceType<ClientBiome> BIOMES = new ResourceType<>("minecraft:client_biome", ClientBiome.DECODER);
    public static final ResourceType<FogSettings> FOG = new ResourceType<>("minecraft:fog_settings", FogSettings.DECODER);
    public static final ResourceType<ParticleDefinition> PARTICLES = new ResourceType<>("particle_effect", ParticleDefinition.DECODER);
    public static final ResourceType<BlockCulling> CULLING = new ResourceType<>("minecraft:block_culling_rules",
            BlockCulling.DECODER);
    public static final ResourceType<SoundDefinition> SOUNDS = new ResourceType<>("sound_definitions", SoundDefinition.DECODER);
    public static final ResourceType<BlockEntry> BLOCKS = new ResourceType<>("blocks", BlockEntry.DECODER);

    private static final List<ResourceType<?>> SINGLE = List.of(ITEMS, BIOMES, FOG, CULLING, PARTICLES);
    private record Key(String section, String name) {}

    private final Map<Key, Definition> index = new HashMap<>();

    public ResourceLibrary(List<Pack> packs) {
        for (var file : ResourceStack.visible(packs)) {
            index(new Definition(file.pack(), file.path(), file.value()));
        }
    }

    /** Decode one catalog without assigning a pack priority or copying its values. */
    public static Map<String, JsonObject> soundDefinitions(JsonObject document) {
        var root = JsonInput.root(document);
        JsonDecoder<JsonObject> sound = in -> in.value() instanceof JsonObject value ? value : new JsonObject();
        return sound.members(key -> !key.equals("format_version"))
                .decode(root.has("sound_definitions") ? root.field("sound_definitions") : root);
    }

    /** Single-definition documents retain format_version for the typed readers. */
    public static String identifier(JsonObject document, String section) {
        return identifier(document.getAsJsonObject(section));
    }

    private void index(Definition file) {
        var json = file.value;
        for (var type : SINGLE) {
            if (json.get(type.section) instanceof JsonObject value) {
                var input = new JsonInput(value, file.path + "." + type.section);
                put(file, type.section, input.field("description").get("identifier", JsonCodecs.STRING), json);
            }
        }
        if (json.has("sound_definitions") || file.path.equals("sounds/sound_definitions.json")) {
            soundDefinitions(json).forEach((key, value) -> put(file, SOUNDS.section, key, value));
            return;
        }
        switch (file.path) {
            case "blocks.json" -> {
                json.entrySet().forEach(entry -> {
                    if (!entry.getKey().equals("format_version") && entry.getValue() instanceof JsonObject block)
                        put(file, BLOCKS.section, entry.getKey(), block);
                });
                return;
            }
            case "biomes_client.json" -> {
                if (json.get("biomes") instanceof JsonObject biomes)
                    biomes.entrySet().forEach(entry -> put(file, "biomes", entry.getKey(), entry.getValue().getAsJsonObject()));
                return;
            }
            case "textures/item_texture.json", "textures/terrain_texture.json" -> {
                put(file, "atlas", file.path.equals("textures/item_texture.json") ? "items" : "terrain", json);
                return;
            }
            case "sounds.json", "skins.json", "manifest.json" -> {
                put(file, "document", file.path, json);
                return;
            }
        }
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
                put(file, GEOMETRIES.section, identifier(geometry.getAsJsonObject()), document);
            }
        }
        for (var entry : json.entrySet()) {
            String key = entry.getKey();
            if (!key.startsWith("geometry.")) continue;
            int separator = key.indexOf(":geometry.");
            var document = new JsonObject();
            document.add(key, entry.getValue());
            if (json.has("format_version")) document.add("format_version", json.get("format_version"));
            put(file, GEOMETRIES.section, separator < 0 ? key : key.substring(0, separator), document);
        }
    }

    private static String identifier(JsonObject object) {
        return new JsonInput(object, "$").field("description").get("identifier", JsonCodecs.STRING);
    }

    private void put(Definition file, String section, String name, JsonObject value) {
        index.put(new Key(section, name), new Definition(file.pack, file.path, value.deepCopy()));
    }

    public Optional<Definition> find(String section, String name) {
        var entry = index.get(new Key(section, name));
        return entry == null ? Optional.empty() : Optional.of(new Definition(entry.pack, entry.path, entry.value.deepCopy()));
    }

    public <T> Optional<T> get(ResourceType<T> type, String identifier) {
        return get(type, identifier, DecodeContext.DEFAULT);
    }

    public <T> Optional<T> get(ResourceType<T> type, String identifier, DecodeContext context) {
        return find(type.section, identifier).map(entry ->
                type.reader.read(new JsonInput(entry.value, entry.path, context), this, identifier));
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
        var data = entry.value.getAsJsonObject("texture_data");
        if (data == null || !(data.get(key) instanceof JsonObject tile)) return Optional.empty();
        return Optional.ofNullable(TextureAtlas.readTile(tile));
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
