/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.animation.AnimationClip;
import net.pistonmaster.cubeconverter.animation.AnimationController;
import net.pistonmaster.cubeconverter.data.bedrock.BedrockActorData;
import net.pistonmaster.cubeconverter.data.bedrock.controller.ModelBindings;
import net.pistonmaster.cubeconverter.particle.ParticleDefinition;
import com.google.gson.JsonPrimitive;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.data.bedrock.BedrockAttachableData;
import net.pistonmaster.cubeconverter.data.bedrock.BedrockEntityData;
import net.pistonmaster.cubeconverter.data.bedrock.controller.BedrockRenderController;
import net.pistonmaster.cubeconverter.model.impl.bedrock.BedrockGeometryModel;
import net.pistonmaster.cubeconverter.parser.bedrock.controller.BedrockControllerParser;
import net.pistonmaster.cubeconverter.parser.bedrock.data.impl.BedrockAttachableParser;
import net.pistonmaster.cubeconverter.parser.bedrock.data.impl.BedrockEntityParser;
import net.pistonmaster.cubeconverter.parser.bedrock.geometry.BedrockGeometryParser;
import net.pistonmaster.cubeconverter.particle.ParticleDocument;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Typed resources from selected pack views in bottom-to-top order. Each family is loaded once on
 * first access. Finish editing the files before constructing the library and treat results as shared.
 */
public final class PackResources {
    public record Layer(String name, PackFiles<byte[]> files) {
        /** Use the winning resource's layer, even when it comes from a dependency. */
        public String minimumEngineVersion() {
            var document = manifest();
            return document == null ? null : document.minimumEngineVersion();
        }

        private PackManifestReader.Document manifest() {
            String path = PackLayout.manifest(files);
            if (path == null) return null;
            byte[] data = files.get(path);
            var manifest = PackJson.object(new String(data, StandardCharsets.UTF_8));
            return PackManifestReader.DOCUMENT.decode(manifest);
        }
    }
    public record Problem(String pack, String path, RuntimeException cause) {}

    private record File(Layer pack, String path) {
        String text() { return new String(pack.files.get(path), StandardCharsets.UTF_8); }
        JsonObject json() { return PackJson.object(text()); }
    }

    private final List<Layer> layers;
    private final int[] target;
    private final Consumer<Problem> report;

    public PackResources(List<Layer> layers, String engineVersion, Consumer<Problem> report) {
        var version = BedrockCodecs.ENGINE_VERSION.decode(new JsonPrimitive(engineVersion));
        this.target = new int[]{version.major(), version.minor(), version.patch()};
        this.layers = layers.stream().filter(layer -> {
            try {
                var document = layer.manifest();
                if (document == null || document.supportsEngine(version)) return true;
            } catch (RuntimeException error) {
                report.accept(new Problem(layer.name, "manifest.json", error));
                return true;
            }
            report.accept(new Problem(layer.name, PackLayout.manifest(layer.files),
                    new IllegalArgumentException("Pack requires a newer engine than " + version)));
            return false;
        }).toList();
        this.report = report;
    }

    public record MaterialDocument(Layer layer, String path, JsonObject document) {}

    private final Supplier<List<MaterialDocument>> materialDocuments = lazy(this::loadMaterialDocuments);
    private final Supplier<ActorMaterials> materials = lazy(() -> {
        var library = new ActorMaterials();
        for (var file : materialDocuments()) library.add(file.document());
        return library;
    });
    private final Supplier<Map<String, BlockCulling>> culling = lazy(() -> blockCulling(Integer.MAX_VALUE));
    private final Supplier<PackSounds> sounds = lazy(this::loadSounds);
    private final Map<String, Map<String, String>> translations = new ConcurrentHashMap<>();
    private final Map<String, LanguageTable> languages = new ConcurrentHashMap<>();
    private final Supplier<List<List<File>>> documents = lazy(this::discover);
    private final Supplier<Map<String, ClientItem>> items = lazy(this::loadItems);
    private final Supplier<Map<String, ClientBiome>> biomes = lazy(() -> definitions("biomes/", input -> {
        var biome = ClientBiome.DECODER.decode(input);
        biome.skyRgb();
        biome.waterRgb();
        biome.fogIdentifier();
        return biome;
    }, ClientBiome::identifier));
    private final Supplier<Map<String, FogSettings>> fogs = lazy(() -> definitions("fogs/", FogSettings.DECODER, FogSettings::identifier));
    private final Supplier<Map<String, BlockEntry>> blocks = lazy(this::loadBlocks);
    private final Supplier<Map<String, TextureAtlas.Tile>> itemTextures = lazy(this::loadItemTextures);
    private final Supplier<ResourceIndex<ParticleDefinition>> particleDefinitions = lazy(this::loadParticleDefinitions);
    private final Supplier<Map<String, JsonObject>> particles = lazy(this::loadParticles);
    private final Supplier<Map<String, BedrockRenderController>> controllers = lazy(this::loadControllers);
    private final Supplier<Map<String, BedrockAttachableData>> attachables = lazy(this::loadAttachables);
    private final Supplier<Entities> entities = lazy(this::loadEntities);
    private final Supplier<Geometry> geometry = lazy(this::loadGeometry);
    private final Supplier<Map<String, BedrockGeometryModel>> entityModels = lazy(() -> geometry.get().entities.values());
    private final Supplier<Map<String, BedrockGeometryModel>> models = lazy(() -> geometry.get().all.values());
    private final Supplier<ResourceIndex<TextureAtlas.Tile>> terrain = lazy(this::loadTerrain);
    private final Supplier<Map<FlipbookKey, Flipbook>> flipbooks = lazy(this::loadFlipbooks);
    private final Supplier<List<LegacyBiomes>> legacy = lazy(this::loadLegacy);
    private final Supplier<Map<Integer, Texture>> glyphs = lazy(this::loadGlyphs);
    private final Map<ResourceIndex.Type<?>, ResourceIndex<?>> indexes = new ConcurrentHashMap<>();
    private final Supplier<PackAnimations> animations = lazy(() -> animations(
            new AnimationClip.Limits(Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, Float.MAX_VALUE),
            new AnimationController.Limits(Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, Float.MAX_VALUE)));

    public record FlipbookKey(String tile, int atlasIndex, int variant) {}
    public record LegacyBiomes(Layer layer, Map<String, ClientBiome.Legacy> biomes) {}
    public record BoundModel(ModelBindings.Binding binding, BedrockGeometryModel model, String texture) {
        public String key() { return binding.key(); }
    }

    /** Retain missing references for exporters that report incomplete assets. */
    public record ModelReference(ModelBindings.Binding binding, String geometry, String texture, BedrockGeometryModel model) {
        public String key() { return binding.key(); }
    }

    public List<ModelReference> modelReferences(BedrockActorData actor) {
        return modelReferences(actor, ModelBindings.collect(actor, renderControllers()::get));
    }

    private List<ModelReference> modelReferences(BedrockActorData actor, Iterable<ModelBindings.Binding> bindings) {
        var result = new ArrayList<ModelReference>();
        for (var pair : bindings) {
            var geometry = actor.resources().geometries().get(pair.geometry());
            var texture = actor.resources().textures().get(pair.texture());
            result.add(new ModelReference(pair, geometry, texture, geometry == null ? null : entityModel(geometry)));
        }
        return List.copyOf(result);
    }

    public ResourceIndex<TextureAtlas.Tile> terrainTextures() { return terrain.get(); }
    public Map<FlipbookKey, Flipbook> flipbooks() { return flipbooks.get(); }
    /** Select a specific authored atlas slot. Both indices default to zero independently. */
    public Flipbook flipbook(String tile, int atlasIndex, int variant) {
        return flipbooks().get(new FlipbookKey(tile, atlasIndex, variant));
    }

    public List<LegacyBiomes> legacyBiomes() { return legacy.get(); }
    public Map<Integer, Texture> glyphPages() { return glyphs.get(); }
    public PackAnimations animations() { return animations.get(); }

    public PackAnimations animations(AnimationClip.Limits clips, AnimationController.Limits controllers) {
        return new PackAnimations(index(ResourceIndex.Type.named("animations/", "animations", AnimationClip.decoder(clips))),
                index(ResourceIndex.Type.named("animation_controllers/", "animation_controllers", AnimationController.decoder(controllers))));
    }

    /** Index the matching documents once per type. Each winning value is decoded at first lookup. */
    @SuppressWarnings("unchecked")
    public <T> ResourceIndex<T> index(ResourceIndex.Type<T> type) {
        return (ResourceIndex<T>) indexes.computeIfAbsent(type, ignored -> {
            var result = new ResourceIndex<T>(report);
            scan(type.directory(), file -> {
                var document = file.json();
                result.index(type, source(file, document), document);
            });
            return result;
        });
    }

    private static ResourceIndex.Source source(File file, JsonObject document) {
        var version = document.get("format_version");
        return new ResourceIndex.Source(file.pack, file.path,
                version instanceof JsonPrimitive primitive ? primitive.getAsString() : null);
    }

    /** Resolve alias pairs chosen by the caller, preserving their order and original model keys. */
    public List<BoundModel> bind(BedrockActorData actor, Iterable<ModelBindings.Binding> bindings) {
        return modelReferences(actor, bindings).stream()
                .filter(ref -> ref.model() != null && ref.texture() != null)
                .map(ref -> new BoundModel(ref.binding(), ref.model(), ref.texture())).toList();
    }

    /** Pair geometry and texture aliases by name for exports without controller evaluation. */
    public List<BoundModel> matchingModels(BedrockActorData actor) {
        return bind(actor, actor.resources().geometries().keySet().stream()
                .map(name -> new ModelBindings.Binding(name, name)).toList());
    }

    public List<BoundModel> bind(BedrockActorData actor) {
        return bind(actor, ModelBindings.collect(actor, renderControllers()::get));
    }

    private TextureAtlas packAtlas(File file, JsonObject document) {
        var atlas = TextureAtlas.PACK.tryDecode(document, file.path);
        atlas.errors().forEach(error -> report.accept(new Problem(file.pack.name, file.path,
                new IllegalArgumentException(error.toString()))));
        return atlas.value() != null ? atlas.value() : new TextureAtlas(null, Map.of());
    }

    private ResourceIndex<TextureAtlas.Tile> loadTerrain() {
        var result = new ResourceIndex<TextureAtlas.Tile>(report);
        var tiles = new LinkedHashMap<String, TextureAtlas.Tile>();
        catalog("textures/terrain_texture.json", file -> {
            var document = file.json();
            var source = source(file, document);
            packAtlas(file, document).tiles().forEach((name, tile) -> {
                if (tile.path(0) == null) return;
                var merged = tiles.merge(name, tile, TextureAtlas.Tile::overlay);
                result.add(name, source, () -> merged);
            });
        });
        return result;
    }

    private Map<FlipbookKey, Flipbook> loadFlipbooks() {
        var result = new LinkedHashMap<FlipbookKey, Flipbook>();
        catalog("textures/flipbook_textures.json", file -> {
            var entries = PackJson.array(file.text());
            for (var entry : entries) read(file, () -> {
                var tile = Flipbook.read(entry.getAsJsonObject());
                result.put(new FlipbookKey(tile.tile(), tile.atlasIndex(), tile.variant()), tile);
            });
        });
        return Collections.unmodifiableMap(result);
    }

    /** Apply authored fog inheritance in layer order. Hosts decide which legacy layers participate. */
    public Map<String, List<String>> legacyFog(Predicate<Layer> include) {
        var result = new LinkedHashMap<String, List<String>>();
        for (var layer : legacyBiomes()) {
            if (!include.test(layer.layer)) continue;
            read(new File(layer.layer, "biomes_client.json"), () -> {
                var defaults = layer.biomes.get("default");
                if (defaults != null && defaults.removePriorFog()) result.clear();
                layer.biomes.forEach((id, biome) -> {
                    if (biome.fogIdentifier() == null) return;
                    String name = id.equals("default") ? id : key(id);
                    var fog = new ArrayList<String>();
                    if (biome.inheritFog()) fog.addAll(result.getOrDefault(name, List.of()));
                    fog.add(key(biome.fogIdentifier()));
                    result.put(name, List.copyOf(fog));
                });
            });
        }
        return Collections.unmodifiableMap(result);
    }

    private List<LegacyBiomes> loadLegacy() {
        var result = new ArrayList<LegacyBiomes>();
        catalog("biomes_client.json", file -> result.add(new LegacyBiomes(file.pack, ClientBiome.legacy(file.json()))));
        return List.copyOf(result);
    }

    private Map<Integer, Texture> loadGlyphs() {
        var pages = new LinkedHashMap<Integer, Texture>();
        for (var layer : layers) {
            for (var path : layer.files.files("font/", ".png"))
                BitmapFont.glyphPage(path).ifPresent(page -> pages.put(page, new Texture(layer, path)));
        }
        return Collections.unmodifiableMap(pages);
    }

    /** Search each layer in the host's format order. The empty extension denotes an exact path. */
    public SoundFile soundFile(String name, List<String> extensions) {
        return soundFile(name, extensions, layer -> true);
    }

    public SoundFile soundFile(String name, List<String> extensions, Predicate<Layer> include) {
        for (int i = layers.size() - 1; i >= 0; i--) {
            var layer = layers.get(i);
            if (!include.test(layer)) continue;
            for (var extension : extensions) {
                String path = extension.isEmpty() ? name : name + "." + extension;
                if (layer.files.contains(path)) return new SoundFile(layer, path);
            }
        }
        return null;
    }

    public List<MaterialDocument> materialDocuments() { return materialDocuments.get(); }
    public ActorMaterials materials() { return materials.get(); }
    public Map<String, BlockCulling> blockCulling() { return culling.get(); }

    /** Apply a caller's per-file rule limit before selecting the winning layer. */
    public Map<String, BlockCulling> blockCulling(int maxRules) {
        return definitions("block_culling/", BlockCulling.decoder(maxRules), BlockCulling::identifier);
    }

    private List<MaterialDocument> loadMaterialDocuments() {
        var result = new ArrayList<MaterialDocument>();
        for (var layer : layers) {
            for (String path : layer.files.files("materials/", ".material")) {
                var file = new File(layer, path);
                read(file, () -> {
                    var document = file.json();
                    if (document != null && document.get("materials") instanceof JsonObject)
                        result.add(new MaterialDocument(layer, path, document));
                });
            }
        }
        return List.copyOf(result);
    }

    public PackSounds sounds() { return sounds.get(); }

    /** Resolve the requested locale across the entire stack before falling back to English. */
    public LanguageTable language(String locale) {
        return languages.computeIfAbsent(locale, name -> {
            var local = translations(name);
            if (name.equals("en_US")) return new LanguageTable(local);
            var merged = new LinkedHashMap<>(translations("en_US"));
            merged.putAll(local);
            return new LanguageTable(merged);
        });
    }

    /** Raw entries for one locale, without fallback. */
    public Map<String, String> translations(String locale) {
        return translations.computeIfAbsent(locale, this::loadTranslations);
    }

    private Map<String, String> loadTranslations(String locale) {
        String path = "texts/" + locale + ".lang";
        return LanguageFile.merge(layers, layer -> {
            try {
                byte[] bytes = layer.files.get(path);
                if (bytes != null) return LanguageFile.parse(bytes).translations();
            } catch (RuntimeException error) {
                report.accept(new Problem(layer.name, path, error));
            }
            return Map.of();
        });
    }

    public record MusicDefinition(String eventName, Integer minDelay, Integer maxDelay) {}

    private static final JsonDecoder<MusicDefinition> MUSIC = in -> new MusicDefinition(
            in.get("event_name", JsonCodecs.STRING), in.get("min_delay", JsonCodecs.INT, null),
            in.get("max_delay", JsonCodecs.INT, null));

    private final Supplier<ResourceIndex<MusicDefinition>> music = lazy(this::loadMusic);

    private ResourceIndex<MusicDefinition> loadMusic() {
        var index = new ResourceIndex<MusicDefinition>(report);
        catalog("sounds/music_definitions.json", file -> {
            var document = file.json();
            var origin = source(file, document);
            for (var entry : document.entrySet()) {
                if (entry.getKey().equals("format_version")) continue;
                index.add(entry.getKey(), origin, () -> MUSIC.decode(entry.getValue(), file.path + "/" + entry.getKey()));
            }
        });
        return index;
    }

    public ResourceIndex<MusicDefinition> musicDefinitions() { return music.get(); }

    private final Supplier<ResourceIndex<TextureSet>> textureSets = lazy(this::loadTextureSets);

    private ResourceIndex<TextureSet> loadTextureSets() {
        var index = new ResourceIndex<TextureSet>(report);
        String suffix = ".texture_set.json";
        scan("textures/", file -> {
            if (!file.path.endsWith(suffix)) return;
            String name = file.path.substring(0, file.path.length() - suffix.length());
            index.add(name, new ResourceIndex.Source(file.pack, file.path, null),
                    () -> TextureSet.read(file.json()));
        });
        return index;
    }

    /** Look up by extensionless texture path. Never merge channels across layers. */
    public ResourceIndex<TextureSet> textureSets() { return textureSets.get(); }

    /** Resolve the color layer locally. Auxiliary images are validated when requested. */
    public TextureSet.Resolved textureSet(String name) {
        var entry = textureSets().find(name).orElse(null);
        if (entry == null) return null;
        var source = entry.source();
        try {
            return new TextureSet.Resolved(entry.value(), source.layer(), source.path());
        } catch (RuntimeException error) {
            report.accept(new Problem(source.layer().name(), source.path(), error));
            return null;
        }
    }

    public record Environment(EnvironmentSettings.Atmosphere atmosphere, EnvironmentSettings.Lighting lighting,
                              EnvironmentSettings.Water water, EnvironmentSettings.ColorGrading colorGrading) {}

    public Environment environment(ClientBiome biome) {
        return new Environment(environmentValue(EnvironmentSettings.ATMOSPHERE, biome.atmosphereIdentifier()),
                environmentValue(EnvironmentSettings.LIGHTING, biome.lightingIdentifier()),
                environmentValue(EnvironmentSettings.WATER, biome.waterIdentifier()),
                environmentValue(EnvironmentSettings.COLOR_GRADING, biome.colorGradingIdentifier()));
    }

    private <T> T environmentValue(ResourceIndex.Type<T> type, String reference) {
        return reference == null ? null : index(type).get(reference);
    }

    public record SoundFile(Layer layer, String path) {
        public byte[] bytes() { return layer.files.get(path); }
    }

    public record Texture(Layer layer, String path) {
        public byte[] bytes() { return layer.files.get(path); }
    }

    public Texture texture(String name) { return texture(name, Texture::new); }

    /** Resolve the winning file before decoding. A corrupt override still shadows lower layers. */
    public <T> T texture(String name, BiFunction<Layer, String, T> reader) {
        for (int i = layers.size() - 1; i >= 0; i--) {
            var layer = layers.get(i);
            String path = layer.files.resolveTexture(name);
            if (path == null) continue;
            return reader.apply(layer, path);
        }
        return null;
    }

    public Map<String, ClientItem> items() { return items.get(); }

    /**
     * Resolve a separate item registry without mutating the authored pack stack.
     * Remove shadowed identifiers first, then apply replacements in registration order.
     */
    public Map<String, ClientItem> itemsWithOverrides(Iterable<String> removed, Iterable<ClientItem> replacements) {
        var result = new LinkedHashMap<>(items());
        for (String id : removed) result.remove(itemKey(id));
        for (ClientItem item : replacements) result.put(itemKey(item.identifier()), item);
        return Collections.unmodifiableMap(result);
    }

    public Map<String, ClientBiome> biomes() { return biomes.get(); }
    public Map<String, FogSettings> fogs() { return fogs.get(); }
    public Map<String, BlockEntry> blocks() { return blocks.get(); }
    public Map<String, TextureAtlas.Tile> itemTextures() { return itemTextures.get(); }
    public Map<String, JsonObject> particles() { return particles.get(); }
    public Map<String, BedrockRenderController> renderControllers() { return controllers.get(); }
    public Map<String, BedrockAttachableData> attachables() { return attachables.get(); }
    public Map<String, BedrockEntityData> entities() { return entities.get().data; }
    public Map<String, BedrockGeometryModel> entityModels() { return entityModels.get(); }
    public Map<String, BedrockGeometryModel> models() { return models.get(); }

    public BedrockGeometryModel entityModel(String name) { return geometry.get().entities.get(name); }
    public BedrockGeometryModel model(String name) { return geometry.get().all.get(name); }

    public Optional<TextureAtlas.Tile> itemIcon(String identifier, String variant) {
        var item = items().get(itemKey(identifier));
        if (item == null) return Optional.empty();
        String icon = item.icons().getOrDefault(variant, item.icon());
        return icon == null ? Optional.empty() : Optional.ofNullable(itemTextures().get(icon));
    }

    /** Return a private copy of the merged description, including unmodeled extensions. */
    public JsonObject entityDescription(String identifier) {
        var description = entities.get().descriptions.get(identifier);
        return description == null ? null : description.deepCopy();
    }

    private static <T> Supplier<T> lazy(Supplier<T> read) {
        return new Supplier<>() {
            private T value;
            public synchronized T get() {
                if (value == null) value = read.get();
                return value;
            }
        };
    }

    private List<List<File>> discover() {
        var result = new ArrayList<List<File>>();
        for (var layer : layers) {
            var files = new ArrayList<File>();
            result.add(files);
            try {
                for (String path : layer.files.files()) {
                    if (path.endsWith(".json")) files.add(new File(layer, path));
                }
            } catch (RuntimeException error) {
                report.accept(new Problem(layer.name, "", error));
            }
        }
        return result;
    }

    private void read(File file, Runnable action) {
        try {
            action.run();
        } catch (RuntimeException error) {
            report.accept(new Problem(file.pack.name, file.path, error));
        }
    }

    private void scan(String directory, Consumer<File> action) {
        for (var files : documents.get()) {
            for (var file : files) {
                if (file.path.startsWith(directory)) read(file, () -> action.accept(file));
            }
        }
    }

    private void catalog(String path, Consumer<File> action) {
        for (var pack : layers) {
            var file = new File(pack, path);
            read(file, () -> {
                if (pack.files.contains(path)) action.accept(file);
            });
        }
    }

    private static String itemKey(String id) { return key(BedrockNames.lowercase(id)); }

    private static String key(String id) { return BedrockCodecs.Identifier.parse(id).toString(); }

    private <T> Map<String, T> definitions(String directory, JsonDecoder<T> decoder, Function<T, String> id) {
        var result = new LinkedHashMap<String, T>();
        scan(directory, file -> {
            T value = decoder.decode(file.json(), file.path);
            result.put(key(id.apply(value)), value);
        });
        return Collections.unmodifiableMap(result);
    }

    private Map<String, ClientItem> loadItems() {
        var result = new LinkedHashMap<String, ClientItem>();
        for (var files : documents.get()) {
            var items = new LinkedHashMap<String, ClientItem>();
            files.stream().filter(file -> file.path.startsWith("items/"))
                    .sorted(Comparator.comparing(File::path))
                    .forEach(file -> read(file, () -> {
                        var decoder = ClientItem.recovering(error -> report.accept(new Problem(file.pack.name, file.path, error)));
                        var item = decoder.decode(file.json(), file.path);
                        items.putIfAbsent(itemKey(item.identifier()), item);
                    }));
            result.putAll(items);
        }
        return Collections.unmodifiableMap(result);
    }

    private Map<String, BlockEntry> loadBlocks() {
        var result = new LinkedHashMap<String, BlockEntry>();
        catalog("blocks.json", file -> {
            var entries = BlockEntry.RECOVERING_DOCUMENT.tryDecode(file.json(), file.path);
            entries.errors().forEach(error -> report.accept(new Problem(file.pack.name, file.path,
                    new IllegalArgumentException(error.toString()))));
            if (entries.value() != null) entries.value().forEach((id, block) -> read(file, () -> result.put(key(id), block)));
        });
        return Collections.unmodifiableMap(result);
    }

    private PackSounds loadSounds() {
        var builder = new PackSounds.Builder();
        for (var layer : layers) {
            for (String path : List.of("sounds/sound_definitions.json", "__brarchive/sounds/sound_definitions.json")) {
                var file = new File(layer, path);
                read(file, () -> {
                    if (!layer.files.contains(path)) return;
                    for (var entry : ResourceLibrary.SOUND_ENTRIES.decode(file.json(), path)) {
                        read(file, () -> builder.definition(layer, entry));
                    }
                });
            }
            var events = new File(layer, "sounds.json");
            read(events, () -> {
                if (layer.files.contains(events.path)) builder.add(SoundEvents.DECODER.decode(events.json(), events.path));
            });
        }
        return builder.build();
    }

    private Map<String, TextureAtlas.Tile> loadItemTextures() {
        var result = new LinkedHashMap<String, TextureAtlas.Tile>();
        catalog("textures/item_texture.json", file -> {
            var atlas = packAtlas(file, file.json());
            if (atlas.name() == null || atlas.name().equals("atlas.items")) {
                atlas.tiles().forEach((name, tile) -> result.merge(name, tile, TextureAtlas.Tile::overlay));
            }
        });
        return Collections.unmodifiableMap(result);
    }

    public ResourceIndex<ParticleDefinition> particleDefinitions() { return particleDefinitions.get(); }

    private ResourceIndex<ParticleDefinition> loadParticleDefinitions() {
        var result = new ResourceIndex<ParticleDefinition>(report);
        eachParticle((file, document) -> {
            var name = key(ResourceLibrary.identifier(document, "particle_effect"));
            result.add(name, source(file, document), () -> ParticleDefinition.DECODER.decode(document, file.path));
        });
        return result;
    }

    private Map<String, JsonObject> loadParticles() {
        var result = new LinkedHashMap<String, JsonObject>();
        eachParticle((file, document) -> result.put(key(ResourceLibrary.identifier(document, "particle_effect")),
                document.getAsJsonObject("particle_effect")));
        return Collections.unmodifiableMap(result);
    }

    private void eachParticle(BiConsumer<File, JsonObject> action) {
        for (var files : documents.get()) {
            for (var directory : List.of("particles/", "__brarchive/particles/")) {
                for (var file : files) {
                    if (!file.path.startsWith(directory)) continue;
                    read(file, () -> {
                        try {
                            action.accept(file, ParticleDocument.read(file.pack.files.get(file.path)));
                        } catch (IOException error) {
                            throw new UncheckedIOException(error);
                        }
                    });
                }
            }
        }
    }

    private Map<String, BedrockRenderController> loadControllers() {
        var result = new LinkedHashMap<String, BedrockRenderController>();
        scan("render_controllers/", file -> {
            for (var controller : BedrockControllerParser.parse(file.json())) result.put(controller.identifier(), controller);
        });
        return Collections.unmodifiableMap(result);
    }

    private static String actorId(JsonObject actor) {
        var description = actor.getAsJsonObject("description");
        String id = key(description.get("identifier").getAsString());
        description.addProperty("identifier", id);
        return id;
    }

    private Map<String, BedrockAttachableData> loadAttachables() {
        var result = new LinkedHashMap<String, BedrockAttachableData>();
        scan("attachables/", file -> {
            var document = file.json();
            String id = actorId(document.getAsJsonObject("minecraft:attachable"));
            var data = BedrockAttachableParser.parse(document);
            result.remove(id);
            result.put(id, data);
        });
        return Collections.unmodifiableMap(result);
    }

    private record Entities(Map<String, BedrockEntityData> data, Map<String, JsonObject> descriptions) {}

    private Entities loadEntities() {
        var groups = new LinkedHashMap<String, EntityLayers>();
        var sources = new LinkedHashMap<String, File>();
        var selector = new EntityVersions(target);
        for (var files : documents.get()) {
            var candidates = new LinkedHashMap<String, Map<JsonObject, File>>();
            for (var file : files) {
                if (!file.path.startsWith("entity/")) continue;
                read(file, () -> {
                    var actor = file.json().getAsJsonObject("minecraft:client_entity");
                    if (actor == null) return;
                    String id = actorId(actor);
                    EntityLayers.minimumVersion(actor);
                    candidates.computeIfAbsent(id, ignored -> new LinkedHashMap<>()).put(actor, file);
                });
            }
            candidates.forEach((id, versions) -> {
                read(versions.values().iterator().next(), () -> {
                    var best = selector.select(versions.keySet(), EntityLayers::minimumVersion);
                    if (best == null) return;
                    groups.computeIfAbsent(id, ignored -> new EntityLayers(target)).addSelected(best);
                    sources.put(id, versions.get(best));
                });
            });
        }
        var data = new LinkedHashMap<String, BedrockEntityData>();
        var descriptions = new LinkedHashMap<String, JsonObject>();
        sources.forEach((id, file) -> read(file, () -> {
            var actor = groups.get(id).result();
            if (actor == null) return;
            var document = new JsonObject();
            document.add("minecraft:client_entity", actor);
            data.put(id, BedrockEntityParser.parse(document));
            descriptions.put(id, actor.getAsJsonObject("description"));
        }));
        return new Entities(Collections.unmodifiableMap(data), descriptions);
    }

    private record Geometry(ResourceIndex<BedrockGeometryModel> entities, ResourceIndex<BedrockGeometryModel> all) {}

    private record Model(GeometryCatalog.Document file, GeometrySource pointer, ResourceIndex.Source source) {
        JsonObject document() { return pointer.select(file.read()); }
    }

    private Geometry loadGeometry() {
        var parents = new LinkedHashMap<String, Model>();
        var sources = new ArrayList<Model>();
        scan("models/", file -> {
            var geometry = new GeometryCatalog.Document(file::text);
            var document = geometry.read();
            var origin = source(file, document);
            for (var pointer : GeometrySource.discover(document)) {
                var model = new Model(geometry, pointer, origin);
                parents.put(pointer.identifier(), model);
                sources.add(model);
            }
        });
        var entities = new ResourceIndex<BedrockGeometryModel>(report);
        var all = new ResourceIndex<BedrockGeometryModel>(report);
        for (var model : sources) {
            String name = model.pointer.identifier();
            var read = lazy(() -> BedrockGeometryParser.parse(model.document(), id -> {
                var parent = parents.get(id);
                return parent == null ? null : parent.document();
            }).stream().filter(value -> name.equals(value.identifier())).findFirst().orElse(null));
            all.add(name, model.source, read);
            if (model.source.path().startsWith("models/entity/")) entities.add(name, model.source, read);
        }
        return new Geometry(entities, all);
    }
}
