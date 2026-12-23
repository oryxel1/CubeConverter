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
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;
import net.pistonmaster.cubeconverter.codec.JsonMerge;
import net.pistonmaster.cubeconverter.codec.JsonMigration;
import net.pistonmaster.cubeconverter.model.element.PolygonMesh;
import net.pistonmaster.cubeconverter.resource.BedrockCodecs;
import net.pistonmaster.cubeconverter.resource.BedrockNames;
import net.pistonmaster.cubeconverter.util.ParentChain;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
        return resolver.chain(name);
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
            var id = BedrockCodecs.GeometryKey.parse(key);
            if (definitions.putIfAbsent(id.name(), new Definition(model, id.parent())) != null)
                throw new IllegalArgumentException("Ambiguous geometry " + id.name());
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
                result.put(name, definition.parent() == null ? definition.model() : chain(name));
            } catch (MissingParent e) {
                if (missing == null) missing = e;
            }
        }
        if (missing != null && result.isEmpty() && !hasModernModels) throw missing;
        return result;
    }

    private static Definition modernDefinition(JsonObject document, String name, Definition match) {
        if (!(document.get("minecraft:geometry") instanceof JsonArray models)) return match;
        for (var entry : models) {
            if (!(entry instanceof JsonObject model) || !(model.get("description") instanceof JsonObject description))
                continue;
            if (!description.has("identifier") || !name.equals(description.get("identifier").getAsString())) continue;
            if (match != null) throw new IllegalArgumentException("Ambiguous geometry " + name);
            match = new Definition(legacyFields(model, description), null);
        }
        return match;
    }

    private static JsonObject legacyFields(JsonObject model, JsonObject description) {
        var legacy = JsonInput.root(model).remainder("description");
        for (String axis : List.of("width", "height")) {
            if (description.has("texture_" + axis)) legacy.add("texture" + axis, description.get("texture_" + axis));
        }
        description.entrySet().forEach(field -> {
            if (field.getKey().startsWith("visible_bounds_")) legacy.add(field.getKey(), field.getValue());
        });
        return legacy;
    }

    private JsonObject chain(String identifier) {
        // External siblings belong to this chain only. The original document takes priority.
        var siblings = new LinkedHashMap<String, Definition>();
        var path = ParentChain.collect(identifier, name -> {
            Definition definition = definitions.getOrDefault(name, siblings.get(name));
            if (definition == null) definition = modernDefinition(document, name, null);
            if (definition != null) return definition;
            var external = lookup.apply(name);
            if (external == null) throw new MissingParent(name);
            index(external).forEach(siblings::putIfAbsent);
            definition = modernDefinition(external, name, siblings.get(name));
            if (definition == null) throw new MissingParent(name);
            return definition;
        }, Definition::parent, limits.depth(), "geometry inheritance");
        var result = new JsonObject();
        var meshes = new LinkedHashMap<String, PolygonMesh>();
        for (int i = path.size() - 1; i >= 0; i--) result = merge(result, path.get(i), meshes);
        if (meshes.isEmpty()) return result;
        for (var entry : result.getAsJsonArray("bones")) {
            var bone = entry.getAsJsonObject();
            var mesh = meshes.get(boneName(bone));
            if (mesh != null) bone.add("poly_mesh", mesh.toJson());
        }
        return result;
    }

    private static String boneName(JsonObject bone) {
        return BedrockNames.lowercase(bone.get("name").getAsString());
    }

    private JsonObject merge(JsonObject parent, Definition definition, Map<String, PolygonMesh> meshes) {
        var child = definition.model();
        var merged = JsonMerge.replace(parent, child, "bones");
        var bones = JsonMerge.byKey(parent.getAsJsonArray("bones"), child.getAsJsonArray("bones"),
                LegacyGeometry::boneName, limits.bones(),
                (base, bone) -> mergeBone(merged, base, bone, meshes));
        JsonArray array = new JsonArray();
        for (var bone : bones.values()) {
            if (bone.has("parent") && bone.get("parent").isJsonPrimitive()) {
                var owner = bones.get(BedrockNames.lowercase(bone.get("parent").getAsString()));
                if (owner != null) bone.add("parent", owner.get("name"));
            }
            array.add(bone);
        }
        merged.add("bones", array);
        return merged;
    }

    private void mergeBone(JsonObject model, JsonObject base, JsonObject bone, Map<String, PolygonMesh> meshes) {
        boolean reset = base != null && base.has("cubes") && JsonInput.root(bone).flag("reset");
        JsonMerge.append(base, bone, "cubes", reset, limits.cubesPerBone(),
                cube -> inheritCube(cube.getAsJsonObject(), base, bone));
        // Normalize each source against its own atlas, then retain typed buffers until the final layer.
        if (bone.has("poly_mesh")) {
            var context = new PolygonMesh.Context(dimension(model, "texturewidth"), dimension(model, "textureheight"),
                    limits.vertices(), limits.faces());
            var child = JsonInput.root(bone).get("poly_mesh", PolygonMesh.CODEC.bind(context));
            bone.remove("poly_mesh");
            meshes.merge(boneName(bone), child, (left, right) -> left.join(right, limits.vertices(), limits.faces()));
        }
    }

    private static void inheritCube(JsonObject cube, JsonObject base, JsonObject bone) {
        var defaults = JsonInput.root(base);
        if (!cube.has("mirror")) cube.addProperty("mirror", defaults.flag("mirror"));
        // A nonzero child inflation overrides even an explicitly inflated inherited cube.
        if (bone.has("inflate") && bone.get("inflate").getAsFloat() != 0) cube.add("inflate", bone.get("inflate"));
        else if (!cube.has("inflate")) cube.addProperty("inflate", defaults.get("inflate", in -> in.value().getAsFloat(), 0F));
    }

    private static float dimension(JsonObject model, String key) {
        return model.has(key) && model.get(key).getAsFloat() > 0 ? model.get(key).getAsFloat() : 64;
    }

    static final List<String> VISIBLE_BOUNDS = List.of("visible_bounds_width", "visible_bounds_height", "visible_bounds_offset");

    private static final JsonDecoder<String> BONE_NAME = JsonCodecs.TEXT.map(BedrockNames::lowercase);
    private static final JsonMigration SKIN_BONE = JsonMigration.start().then(bone -> {
        var input = JsonInput.root(bone);
        bone.addProperty("name", input.get("name", BONE_NAME));
        if (input.has("parent") && !input.raw("parent").isJsonNull())
            bone.addProperty("parent", input.get("parent", BONE_NAME));
        if (bone.get("neverRender") instanceof JsonPrimitive flag && flag.getAsBoolean()) {
            bone.add("cubes", new JsonArray());
            bone.remove("poly_mesh");
        }
    }).inherit("cubes", "mirror", "inflate");

    private static final JsonMigration DESCRIPTION = JsonMigration.start()
            .rename("texturewidth", "texture_width")
            .rename("textureheight", "texture_height")
            .defaultTo("texture_width", new JsonPrimitive(64))
            .defaultTo("texture_height", new JsonPrimitive(64));

    private static final JsonMigration SKIN = JsonMigration.start()
            .moveInto("description", "texturewidth", "textureheight")
            .within("description", DESCRIPTION)
            .moveInto("description", VISIBLE_BOUNDS.toArray(String[]::new))
            .each("bones", SKIN_BONE);

    /** Resolve a classic skin to a single model with modern description and explicit cube defaults. */
    public static JsonObject resolveSkin(JsonObject document, String identifier, Function<String, JsonObject> lookup) {
        var resolver = new LegacyGeometry(document, lookup);
        var selected = SKIN.apply(resolver.chain(identifier));
        selected.getAsJsonObject("description").addProperty("identifier", identifier);
        return selected;
    }
}
