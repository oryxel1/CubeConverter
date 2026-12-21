package org.cube.converter.model.element;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.cube.converter.util.element.Position3V;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Non-cuboid geometry in the bone's authored model space. */
public final class BoneGeometry {
    public record Locator(Position3V offset, Position3V rotation, boolean ignoreInheritedScale) {}
    public record Vertex(Position3V position, Position3V normal, float u, float v) {}
    public record TextureMesh(String texture, Position3V position, Position3V rotation, Position3V scale,
                              Position3V localPivot, boolean usePixelDepth) {}

    private final JsonObject fields = new JsonObject();

    public void read(JsonObject bone) {
        for (String key : List.of("locators", "poly_mesh", "texture_meshes", "binding", "render_group_id", "reset", "neverRender")) {
            if (bone.has(key)) fields.add(key, bone.get(key).deepCopy());
        }
    }

    public boolean neverRender() {
        final JsonElement value = fields.get("neverRender");
        return value != null && value.isJsonPrimitive() && value.getAsBoolean();
    }

    public JsonObject toJson() {
        return fields.deepCopy();
    }

    public Map<String, Locator> locators() {
        final Map<String, Locator> result = new LinkedHashMap<>();
        if (fields.get("locators") instanceof JsonObject locators) {
            for (var entry : locators.entrySet()) {
                final JsonElement value = entry.getValue();
                if (value instanceof JsonArray offset) {
                    result.put(entry.getKey(), new Locator(new Position3V(offset), Position3V.zero(), false));
                } else if (value instanceof JsonObject locator) {
                    result.put(entry.getKey(), new Locator(vector(locator, "offset"), vector(locator, "rotation"),
                            locator.has("ignore_inherited_scale") && locator.get("ignore_inherited_scale").getAsBoolean()));
                }
            }
        }
        return result;
    }

    public List<TextureMesh> textureMeshes() {
        final List<TextureMesh> result = new ArrayList<>();
        if (fields.get("texture_meshes") instanceof JsonArray meshes) {
            for (JsonElement element : meshes) {
                if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
                    result.add(new TextureMesh(element.getAsString(), Position3V.zero(), Position3V.zero(),
                            new Position3V(1, 1, 1), Position3V.zero(), false));
                    continue;
                }
                final JsonObject mesh = element.getAsJsonObject();
                final JsonElement scale = mesh.get("scale");
                final float uniform = scale != null && scale.isJsonPrimitive() ? scale.getAsFloat() : 1;
                result.add(new TextureMesh(mesh.get("texture").getAsString(), vector(mesh, "position"), vector(mesh, "rotation"),
                        scale instanceof JsonArray values ? new Position3V(values) : new Position3V(uniform, uniform, uniform),
                        vector(mesh, "local_pivot"), mesh.has("use_pixel_depth") && mesh.get("use_pixel_depth").getAsBoolean()));
            }
        }
        return result;
    }

    private static Position3V vector(JsonObject object, String key) {
        return new Position3V(object.getAsJsonArray(key));
    }

    /** Resolve independent position, normal and UV indices into triangles or quads with normalized UVs. */
    public List<List<Vertex>> polygons(float width, float height) {
        if (!(fields.get("poly_mesh") instanceof JsonObject mesh)) return List.of();
        final boolean normalized = mesh.has("normalized_uvs") && mesh.get("normalized_uvs").getAsBoolean();
        if (!normalized && (!(width > 0) || !(height > 0))) throw new IllegalArgumentException("Invalid mesh texture size");
        final JsonElement polys = mesh.get("polys");
        final List<List<Vertex>> result = new ArrayList<>();
        if (polys instanceof JsonArray polygons) {
            for (JsonElement polygon : polygons) {
                final JsonArray corners = polygon.getAsJsonArray();
                if (corners.size() != 3 && corners.size() != 4) throw new IllegalArgumentException("Expected a triangle or quad");
                final List<Vertex> vertices = new ArrayList<>(corners.size());
                for (JsonElement corner : corners) {
                    final JsonArray indices = corner.getAsJsonArray();
                    vertices.add(vertex(mesh, indices.get(0).getAsInt(), indices.get(1).getAsInt(), indices.get(2).getAsInt(),
                            normalized ? 1 : width, normalized ? 1 : height));
                }
                result.add(vertices);
            }
        } else {
            final int size = switch (polys.getAsString()) {
                case "tri_list" -> 3;
                case "quad_list" -> 4;
                default -> throw new IllegalArgumentException("Unknown polygon layout " + polys);
            };
            final int count = mesh.getAsJsonArray("positions").size();
            if (count % size != 0) throw new IllegalArgumentException("Incomplete polygon");
            for (int i = 0; i < count; i++) {
                if (i % size == 0) result.add(new ArrayList<>(size));
                result.get(result.size() - 1).add(vertex(mesh, i, i, i, normalized ? 1 : width, normalized ? 1 : height));
            }
        }
        return result;
    }

    private static Vertex vertex(JsonObject mesh, int position, int normal, int uv, float width, float height) {
        final JsonArray coords = mesh.getAsJsonArray("uvs").get(uv).getAsJsonArray();
        return new Vertex(new Position3V(mesh.getAsJsonArray("positions").get(position).getAsJsonArray()),
                new Position3V(mesh.getAsJsonArray("normals").get(normal).getAsJsonArray()),
                coords.get(0).getAsFloat() / width, coords.get(1).getAsFloat() / height);
    }
}
