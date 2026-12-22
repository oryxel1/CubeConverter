/*
 * This file is part of ViaFabricPlus Bedrock - https://github.com/ViaVersionAddons/viafabricplus-bedrock
 * Copyright (C) 2021-2026 the original authors
 *                         - Florian Reuth <git@florianreuth.de>
 *                         - RK_01/RaphiMC
 * Copyright (C) 2023-2026 ViaVersion and contributors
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

package net.pistonmaster.cubeconverter.parser.bedrock.geometry;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.pistonmaster.cubeconverter.model.element.PolygonMesh;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/** Resolve legacy child:parent keys before cube defaults and bind poses are parsed. */
public final class LegacyGeometry {
    public record Limits(int depth, int bones, int cubesPerBone, int vertices, int faces) {
        public Limits {
            if (depth < 1 || bones < 0 || cubesPerBone < 0 || vertices < 0 || faces < 0)
                throw new IllegalArgumentException("Invalid geometry limits");
        }
    }

    /** Resolve just one chain to a detached legacy definition, keeping unrecognized fields. */
    public static JsonObject resolve(JsonObject document, String name, Function<String, JsonObject> lookup, Limits limits) {
        var resolver = new LegacyGeometry(document, lookup, limits);
        return resolver.resolve(name, resolver.definitions, new HashSet<>());
    }

    private record Definition(JsonObject model, String parent) {}

    private static final class MissingParent extends IllegalArgumentException {
        MissingParent(String name) {
            super("Missing geometry parent " + name);
        }
    }

    private final JsonObject document;
    private final Map<String, Definition> definitions;
    private final Function<String, JsonObject> lookup;

    private final Limits limits;

    LegacyGeometry(JsonObject document, Function<String, JsonObject> lookup) {
        this(document, lookup, new Limits(Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE));
    }

    private LegacyGeometry(JsonObject document, Function<String, JsonObject> lookup, Limits limits) {
        this.limits = limits;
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
                // Standalone models keep authored UV units until the caller chooses an atlas.
                Definition definition = definitions.get(name);
                result.put(name, definition.parent() == null ? definition.model() : resolve(name, definitions, new HashSet<>()));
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
        var path = new ArrayDeque<Definition>();
        while (name != null) {
            if (path.size() >= limits.depth() || !chain.add(name))
                throw new IllegalArgumentException("Invalid geometry chain at " + name);
            Definition definition = scope.get(name);
            if (definition == null) definition = modernDefinition(document, name, null);
            if (definition == null) {
                JsonObject external = lookup.apply(name);
                if (external == null) throw new MissingParent(name);
                if (scope == definitions) scope = new LinkedHashMap<>(scope);
                index(external).forEach(scope::putIfAbsent);
                definition = modernDefinition(external, name, scope.get(name));
                if (definition == null) throw new MissingParent(name);
            }
            path.push(definition);
            name = definition.parent();
        }
        JsonObject parent = new JsonObject();
        while (!path.isEmpty()) parent = merge(parent, path.pop());
        return parent;
    }

    private JsonObject merge(JsonObject parent, Definition definition) {
        JsonObject merged = new JsonObject();
        parent.entrySet().forEach(entry -> {
            if (!entry.getKey().equals("bones")) merged.add(entry.getKey(), entry.getValue().deepCopy());
        });
        JsonObject child = definition.model();
        child.entrySet().forEach(entry -> {
            if (!entry.getKey().equals("bones")) merged.add(entry.getKey(), entry.getValue().deepCopy());
        });
        Map<String, JsonObject> bones = new LinkedHashMap<>();
        if (parent.get("bones") instanceof JsonArray inherited) {
            for (var entry : inherited) {
                var bone = entry.getAsJsonObject();
                bones.put(boneKey(bone.get("name").getAsString()), bone);
            }
        }
        collect(merged, child.getAsJsonArray("bones"), bones);
        JsonArray array = new JsonArray();
        for (var bone : bones.values()) {
            if (bone.has("parent") && bone.get("parent").isJsonPrimitive()) {
                var owner = bones.get(boneKey(bone.get("parent").getAsString()));
                if (owner != null) bone.add("parent", owner.get("name"));
            }
            array.add(bone);
        }
        merged.add("bones", array);
        return merged;
    }

    // Bedrock folds ASCII names only. Unicode case mapping can collapse distinct authored bones.
    private static String boneKey(String name) {
        char[] chars = name.toCharArray();
        for (int i = 0; i < chars.length; i++) {
            if (chars[i] >= 'A' && chars[i] <= 'Z') chars[i] += 'a' - 'A';
        }
        return new String(chars);
    }

    private void collect(JsonObject model, JsonArray source, Map<String, JsonObject> bones) {
        if (source == null) return;
        var local = new HashSet<String>();
        for (var element : source) {
            JsonObject bone = element.getAsJsonObject().deepCopy();
            String key = boneKey(bone.get("name").getAsString());
            if (key.isBlank() || !local.add(key)) throw new IllegalArgumentException("Invalid or duplicate bone " + key);
            JsonObject base = bones.put(key, bone);
            if (bones.size() > limits.bones()) throw new IllegalArgumentException("Too many bones");
            int count = bone.has("cubes") ? bone.getAsJsonArray("cubes").size() : 0;
            if (count > limits.cubesPerBone()) throw new IllegalArgumentException("Too many cubes");
            JsonObject mesh = base == null ? null : base.getAsJsonObject("poly_mesh");
            if (bone.has("poly_mesh")) mesh = append(mesh, bone, model);
            if (mesh != null) bone.add("poly_mesh", mesh);
            if (base == null) continue;
            if (base.has("cubes") && !(bone.has("reset") && bone.get("reset").getAsBoolean())) {
                JsonArray cubes = base.getAsJsonArray("cubes");
                if (cubes.size() > limits.cubesPerBone() - count) throw new IllegalArgumentException("Too many cubes");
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
    private JsonObject append(JsonObject mesh, JsonObject bone, JsonObject model) {
        var child = PolygonMesh.read(bone.getAsJsonObject("poly_mesh"), dimension(model, "texturewidth"),
                dimension(model, "textureheight"), limits.vertices(), limits.faces());
        if (mesh == null) return child.toJson();
        return PolygonMesh.read(mesh, 1, 1, limits.vertices(), limits.faces())
                .join(child, limits.vertices(), limits.faces()).toJson();
    }

    private static float dimension(JsonObject model, String key) {
        return model.has(key) && model.get(key).getAsFloat() > 0 ? model.get(key).getAsFloat() : 64;
    }

    /** Resolve a classic skin to a single model with modern description and explicit cube defaults. */
    public static JsonObject resolveSkin(JsonObject document, String identifier, Function<String, JsonObject> lookup) {
        var resolver = new LegacyGeometry(document, lookup);
        var selected = resolver.resolve(identifier, resolver.definitions, new HashSet<>());
        for (final String dimension : new String[] {"texturewidth", "textureheight"}) {
            if (!selected.has(dimension)) selected.addProperty(dimension, 64);
        }
        final JsonObject description = new JsonObject();
        description.addProperty("identifier", identifier);
        description.add("texture_width", selected.remove("texturewidth"));
        description.add("texture_height", selected.remove("textureheight"));
        for (final String field :
                new String[] {
                    "visible_bounds_width", "visible_bounds_height", "visible_bounds_offset"
                }) {
            if (selected.has(field)) description.add(field, selected.remove(field));
        }
        selected.add("description", description);
        normalizeLegacyBones(selected.getAsJsonArray("bones"));
        return selected;
    }

    private static void normalizeLegacyBones(final JsonArray bones) {
        for (final var element : bones) {
            final JsonObject bone = element.getAsJsonObject();
            bone.addProperty("name", boneKey(bone.get("name").getAsString()));
            if (bone.has("parent") && !bone.get("parent").isJsonNull())
                bone.addProperty("parent", boneKey(bone.get("parent").getAsString()));
            applyCubeDefaults(bone);
            if (bone.get("neverRender") instanceof JsonPrimitive flag && flag.getAsBoolean()) {
                bone.add("cubes", new JsonArray());
                bone.remove("poly_mesh");
            }
        }
    }

    private static void applyCubeDefaults(final JsonObject bone) {
        if (!bone.has("cubes")) return;
        for (final var cubeElement : bone.getAsJsonArray("cubes")) {
            final JsonObject cube = cubeElement.getAsJsonObject();
            for (final String field : new String[] {"mirror", "inflate"}) {
                if (!cube.has(field) && bone.has(field))
                    cube.add(field, bone.get(field).deepCopy());
            }
        }
    }

}
