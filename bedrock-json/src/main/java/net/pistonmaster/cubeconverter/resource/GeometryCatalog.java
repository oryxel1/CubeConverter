package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.parser.bedrock.geometry.BedrockGeometryParser;

import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/** Index raw geometry without retaining the parsed contents of large merged files. */
public final class GeometryCatalog {
    private final Map<String, List<Model>> models;

    static final class Document {
        private final Supplier<String> source;
        private WeakReference<JsonObject> last = new WeakReference<>(null);

        Document(Supplier<String> source) { this.source = source; }

        synchronized JsonObject read() {
            var document = last.get();
            if (document == null) {
                document = BedrockGeometryParser.document(source.get());
                last = new WeakReference<>(document);
            }
            return document;
        }
    }

    private record Model(Document file, GeometrySource pointer) {
        JsonObject select() { return pointer.select(file.read()); }
        boolean modern() { return pointer.modern(); }
    }

    public GeometryCatalog(GeometryCatalog base, List<PackFiles<byte[]>> layers) {
        var index = new LinkedHashMap<String, List<Model>>();
        if (base != null) index.putAll(base.models);
        for (var layer : layers) {
            var local = new LinkedHashMap<String, List<Model>>();
            for (String path : layer.files("models/", ".json")) {
                byte[] bytes = layer.get(path);
                var file = new Document(() -> new String(bytes, StandardCharsets.UTF_8));
                for (var pointer : GeometrySource.discover(file.read())) {
                    var model = new Model(file, pointer);
                    var group = local.computeIfAbsent(pointer.identifier(), ignored -> new ArrayList<>());
                    if (group.isEmpty() || group.stream().noneMatch(other -> other.select().equals(model.select())))
                        group.add(model);
                }
            }
            local.forEach((name, values) -> {
                // A legacy definition takes precedence even over a modern definition in a higher layer.
                var lower = index.get(name);
                if (lower == null || lower.stream().anyMatch(Model::modern) || !values.stream().allMatch(Model::modern))
                    index.put(name, List.copyOf(values));
            });
        }
        models = Map.copyOf(index);
    }

    public Set<String> names() { return models.keySet(); }

    public boolean shares(String name, GeometryCatalog other) {
        return models.containsKey(name) && models.get(name) == other.models.get(name);
    }

    /** Return a private document. A conflicting identifier does not invalidate unrelated models. */
    public JsonObject model(String name) {
        var values = models.get(name);
        if (values == null) return null;
        if (values.size() != 1) throw new IllegalArgumentException("Ambiguous model " + name);
        return values.get(0).select();
    }
}
