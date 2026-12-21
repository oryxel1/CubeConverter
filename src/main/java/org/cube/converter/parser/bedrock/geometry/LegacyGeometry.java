package org.cube.converter.parser.bedrock.geometry;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.cube.converter.model.element.BoneGeometry;
import org.cube.converter.util.element.Position2V;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/** Resolve legacy child:parent keys before cube defaults and bind poses are parsed. */
final class LegacyGeometry {
    private record Definition(JsonObject model, String parent) {}

    private static final class MissingParent extends IllegalArgumentException {
        MissingParent(String name) {
            super("Missing geometry parent " + name);
        }
    }

    private final JsonObject document;
    private final Map<String, Definition> definitions;
    private final Function<String, JsonObject> lookup;

    LegacyGeometry(JsonObject document, Function<String, JsonObject> lookup) {
        this.document = document;
        this.lookup = lookup;
        definitions = index(document);
    }

    private static Map<String, Definition> index(JsonObject document) {
        Map<String, Definition> definitions = new LinkedHashMap<>();
        for (var entry : document.entrySet()) {
            String key = entry.getKey();
            if (!key.startsWith("geometry.") || !(entry.getValue() instanceof JsonObject model)) continue;
            int separator = key.indexOf(":geometry.");
            String name = separator < 0 ? key : key.substring(0, separator);
            String parent = separator < 0 ? null : key.substring(separator + 1);
            if (definitions.putIfAbsent(name, new Definition(model, parent)) != null)
                throw new IllegalArgumentException("Ambiguous geometry " + name);
        }
        return definitions;
    }

    Map<String, JsonObject> resolve(boolean hasModernModels) {
        var result = new LinkedHashMap<String, JsonObject>();
        MissingParent missing = null;
        for (String name : definitions.keySet()) {
            try {
                result.put(name, resolve(name, definitions, new HashSet<>()));
            } catch (MissingParent e) {
                if (missing == null) missing = e;
            }
        }
        if (missing != null && result.isEmpty() && !hasModernModels) throw missing;
        return result;
    }

    private static Definition modernDefinition(JsonObject document, String name, Definition match) {
        if (document.get("minecraft:geometry") instanceof JsonArray models) {
            for (var entry : models) {
                if (!(entry instanceof JsonObject model) || !(model.get("description") instanceof JsonObject description)
                        || !description.has("identifier") || !name.equals(description.get("identifier").getAsString())) continue;
                if (match != null) throw new IllegalArgumentException("Ambiguous geometry " + name);
                var legacy = model.deepCopy();
                legacy.remove("description");
                for (String axis : List.of("width", "height")) {
                    if (description.has("texture_" + axis)) legacy.add("texture" + axis, description.get("texture_" + axis));
                }
                description.entrySet().forEach(field -> {
                    if (field.getKey().startsWith("visible_bounds_")) legacy.add(field.getKey(), field.getValue());
                });
                match = new Definition(legacy, null);
            }
        }
        return match;
    }

    private JsonObject resolve(String name, Map<String, Definition> scope, Set<String> chain) {
        if (chain.size() >= 64 || !chain.add(name)) throw new IllegalArgumentException("Invalid geometry chain at " + name);
        Definition definition = scope.get(name);
        if (definition == null) definition = modernDefinition(document, name, null);
        if (definition == null) {
            JsonObject external = lookup.apply(name);
            if (external == null) throw new MissingParent(name);
            // Library siblings belong to this chain only. They must not shadow another lookup.
            scope = new LinkedHashMap<>(scope);
            index(external).forEach(scope::putIfAbsent);
            definition = modernDefinition(external, name, scope.get(name));
            if (definition == null) throw new MissingParent(name);
        }
        if (definition.parent() == null) return definition.model();
        JsonObject parent = resolve(definition.parent(), scope, chain);
        JsonObject merged = new JsonObject();
        parent.entrySet().forEach(entry -> {
            if (!entry.getKey().equals("bones")) merged.add(entry.getKey(), entry.getValue().deepCopy());
        });
        JsonObject child = definition.model();
        child.entrySet().forEach(entry -> {
            if (!entry.getKey().equals("bones")) merged.add(entry.getKey(), entry.getValue().deepCopy());
        });
        Map<String, JsonObject> bones = new LinkedHashMap<>();
        collect(parent, parent.getAsJsonArray("bones"), bones);
        collect(merged, child.getAsJsonArray("bones"), bones);
        JsonArray array = new JsonArray();
        for (var bone : bones.values()) {
            if (bone.has("parent") && bone.get("parent").isJsonPrimitive()) {
                var owner = bones.get(bone.get("parent").getAsString().toLowerCase(Locale.ROOT));
                if (owner != null) bone.add("parent", owner.get("name"));
            }
            array.add(bone);
        }
        merged.add("bones", array);
        return merged;
    }

    private static void collect(JsonObject model, JsonArray source, Map<String, JsonObject> bones) {
        if (source == null) return;
        for (var element : source) {
            JsonObject bone = element.getAsJsonObject().deepCopy();
            String key = bone.get("name").getAsString().toLowerCase(Locale.ROOT);
            JsonObject base = bones.put(key, bone);
            JsonObject mesh = base == null ? null : base.getAsJsonObject("poly_mesh");
            if (bone.has("poly_mesh")) mesh = append(mesh, bone, model);
            if (mesh != null) bone.add("poly_mesh", mesh);
            if (base == null) continue;
            if (base.has("cubes") && !(bone.has("reset") && bone.get("reset").getAsBoolean())) {
                JsonArray cubes = base.getAsJsonArray("cubes");
                for (var value : cubes) {
                    JsonObject cube = value.getAsJsonObject();
                    if (!cube.has("mirror")) cube.addProperty("mirror", base.has("mirror") && base.get("mirror").getAsBoolean());
                    if (bone.has("inflate") && bone.get("inflate").getAsFloat() != 0) cube.add("inflate", bone.get("inflate"));
                    else if (!cube.has("inflate")) cube.addProperty("inflate", base.has("inflate") ? base.get("inflate").getAsFloat() : 0F);
                }
                if (bone.has("cubes")) cubes.addAll(bone.getAsJsonArray("cubes"));
                bone.add("cubes", cubes);
            }
        }
    }

    // Resolve each source against its own atlas before joining independent index spaces.
    private static JsonObject append(JsonObject mesh, JsonObject bone, JsonObject model) {
        var assets = new BoneGeometry();
        assets.read(bone);
        if (mesh == null) {
            mesh = new JsonObject();
            mesh.addProperty("normalized_uvs", true);
            for (String field : new String[]{"positions", "normals", "uvs", "polys"}) mesh.add(field, new JsonArray());
        }
        for (var face : assets.polygons(dimension(model, "texturewidth"), dimension(model, "textureheight"))) {
            var polygon = new JsonArray();
            for (var vertex : face) {
                int index = mesh.getAsJsonArray("positions").size();
                mesh.getAsJsonArray("positions").add(vertex.position().toJson());
                mesh.getAsJsonArray("normals").add(vertex.normal().toJson());
                mesh.getAsJsonArray("uvs").add(new Position2V(vertex.u(), vertex.v()).toJson());
                var corner = new JsonArray();
                for (int i = 0; i < 3; i++) corner.add(index);
                polygon.add(corner);
            }
            mesh.getAsJsonArray("polys").add(polygon);
        }
        return mesh;
    }

    private static float dimension(JsonObject model, String key) {
        return model.has(key) && model.get(key).getAsFloat() > 0 ? model.get(key).getAsFloat() : 64;
    }
}
