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
import com.google.gson.JsonPrimitive;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;
import net.pistonmaster.cubeconverter.data.bedrock.BedrockAttachableData;
import net.pistonmaster.cubeconverter.data.bedrock.BedrockEntityData;
import net.pistonmaster.cubeconverter.data.bedrock.controller.BedrockRenderController;
import net.pistonmaster.cubeconverter.model.impl.bedrock.BedrockGeometryModel;
import net.pistonmaster.cubeconverter.parser.bedrock.controller.BedrockControllerParser;
import net.pistonmaster.cubeconverter.parser.bedrock.data.impl.BedrockAttachableParser;
import net.pistonmaster.cubeconverter.parser.bedrock.data.impl.BedrockEntityParser;
import net.pistonmaster.cubeconverter.parser.bedrock.geometry.BedrockGeometryParser;
import net.pistonmaster.cubeconverter.util.GsonUtil;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Typed resources from selected pack views in bottom-to-top order. Each family is loaded once on
 * first access. Finish editing the files before constructing the library and treat results as shared.
 */
public final class PackResources {
    public record Layer(String name, PackFiles<byte[]> files) {}
    public record Problem(String pack, String path, RuntimeException cause) {}

    private record File(Layer pack, String path) {
        String text() { return new String(pack.files.get(path), StandardCharsets.UTF_8); }
        JsonObject json() { return GsonUtil.getGson().fromJson(text().trim(), JsonObject.class); }
    }

    private final List<Layer> layers;
    private final int[] target;
    private final Consumer<Problem> report;

    public PackResources(List<Layer> layers, String engineVersion, Consumer<Problem> report) {
        this.layers = List.copyOf(layers);
        this.target = EntityLayers.engineVersion(new JsonPrimitive(engineVersion));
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
    private final Supplier<List<List<File>>> documents = lazy(this::discover);
    private final Supplier<Map<String, ClientItem>> items = lazy(() -> definitions("items/", ClientItem.DECODER, ClientItem::identifier));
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
    private final Supplier<Map<String, JsonObject>> particles = lazy(this::loadParticles);
    private final Supplier<Map<String, BedrockRenderController>> controllers = lazy(this::loadControllers);
    private final Supplier<Map<String, BedrockAttachableData>> attachables = lazy(this::loadAttachables);
    private final Supplier<Entities> entities = lazy(this::loadEntities);
    private final Supplier<Geometry> geometry = lazy(this::loadGeometry);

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

    public Map<String, String> translations(String locale) {
        return translations.computeIfAbsent(locale, name -> LanguageFile.merge(layers, layer -> {
            String path = "texts/" + name + ".lang";
            try {
                byte[] bytes = layer.files.get(path);
                if (bytes != null) return LanguageFile.parse(bytes).translations();
            } catch (RuntimeException error) {
                report.accept(new Problem(layer.name, path, error));
            }
            return Map.of();
        }));
    }

    public record Texture(Layer layer, String path) {
        public byte[] bytes() { return layer.files.get(path); }
    }

    public Texture texture(String name) { return texture(name, Texture::new); }

    /** Search layers before extensions. A reader can reject an unusable image by returning null. */
    public <T> T texture(String name, BiFunction<Layer, String, T> reader) {
        for (int i = layers.size() - 1; i >= 0; i--) {
            var layer = layers.get(i);
            String path = layer.files.resolvePath(name, "png", "jpg", "tga");
            if (path == null) continue;
            T result = reader.apply(layer, path);
            if (result != null) return result;
        }
        return null;
    }

    public Map<String, ClientItem> items() { return items.get(); }
    public Map<String, ClientBiome> biomes() { return biomes.get(); }
    public Map<String, FogSettings> fogs() { return fogs.get(); }
    public Map<String, BlockEntry> blocks() { return blocks.get(); }
    public Map<String, TextureAtlas.Tile> itemTextures() { return itemTextures.get(); }
    public Map<String, JsonObject> particles() { return particles.get(); }
    public Map<String, BedrockRenderController> renderControllers() { return controllers.get(); }
    public Map<String, BedrockAttachableData> attachables() { return attachables.get(); }
    public Map<String, BedrockEntityData> entities() { return entities.get().data; }
    public Map<String, BedrockGeometryModel> entityModels() { return geometry.get().entities; }
    public Map<String, BedrockGeometryModel> models() { return geometry.get().all; }

    public Optional<TextureAtlas.Tile> itemIcon(String identifier, String variant) {
        var item = items().get(key(identifier));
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

    private static String key(String id) { return BedrockCodecs.Identifier.parse(id).toString(); }

    private <T> Map<String, T> definitions(String directory, JsonDecoder<T> decoder, Function<T, String> id) {
        var result = new LinkedHashMap<String, T>();
        scan(directory, file -> {
            T value = decoder.decode(file.json(), file.path);
            result.put(key(id.apply(value)), value);
        });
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
            var atlas = TextureAtlas.read(file.json());
            if (atlas.name() == null || atlas.name().equals("atlas.items")) result.putAll(atlas.tiles());
        });
        return Collections.unmodifiableMap(result);
    }

    private Map<String, JsonObject> loadParticles() {
        var result = new LinkedHashMap<String, JsonObject>();
        for (var files : documents.get()) {
            for (var directory : List.of("particles/", "__brarchive/particles/")) {
                for (var file : files) {
                    if (!file.path.startsWith(directory)) continue;
                    read(file, () -> {
                        var document = file.json();
                        result.put(key(ResourceLibrary.identifier(document, "particle_effect")), document.getAsJsonObject("particle_effect"));
                    });
                }
            }
        }
        return Collections.unmodifiableMap(result);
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

    private record Geometry(Map<String, BedrockGeometryModel> entities, Map<String, BedrockGeometryModel> all) {}
    private record Model(File file, String name, JsonObject document) {}

    private Geometry loadGeometry() {
        var parents = new LinkedHashMap<String, JsonObject>();
        var sources = new ArrayList<Model>();
        scan("models/", file -> {
            var document = BedrockGeometryParser.document(file.text());
            ResourceDocument.geometries(JsonInput.root(document), (section, name, model) -> {
                // A legacy bind pose can be referenced from another file even when a modern copy also exists.
                var previous = parents.get(name);
                if (previous == null || previous.has("minecraft:geometry") || !model.has("minecraft:geometry")) {
                    parents.put(name, model);
                }
                sources.add(new Model(file, name, model));
            });
        });
        var entities = new LinkedHashMap<String, BedrockGeometryModel>();
        var all = new LinkedHashMap<String, BedrockGeometryModel>();
        for (var source : sources) {
            if (source.document.has("minecraft:geometry") && !parents.get(source.name).has("minecraft:geometry")) continue;
            read(source.file, () -> {
                for (var model : BedrockGeometryParser.parse(source.document, parents::get)) {
                    all.put(model.identifier(), model);
                    if (source.file.path.startsWith("models/entity/")) entities.put(model.identifier(), model);
                }
            });
        }
        return new Geometry(Collections.unmodifiableMap(entities), Collections.unmodifiableMap(all));
    }
}
