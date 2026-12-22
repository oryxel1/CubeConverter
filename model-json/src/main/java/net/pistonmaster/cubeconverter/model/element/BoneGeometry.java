package net.pistonmaster.cubeconverter.model.element;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.util.element.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Non-cuboid geometry in the bone's authored model space. */
public final class BoneGeometry {
    public record Locator(Vec3 offset, Vec3 rotation, boolean ignoreInheritedScale) {}
    public record Vertex(Vec3 position, Vec3 normal, float u, float v) {}
    public record TextureMesh(String texture, Vec3 position, Vec3 rotation, Vec3 scale,
                              Vec3 localPivot, boolean usePixelDepth) {}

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
                    result.put(entry.getKey(), new Locator(new Vec3(offset), Vec3.zero(), false));
                } else if (value instanceof JsonObject locator) {
                    result.put(entry.getKey(), new Locator(vector(locator, "offset"), vector(locator, "rotation"),
                            locator.has("ignore_inherited_scale") && locator.get("ignore_inherited_scale").getAsBoolean()));
                }
            }
        }
        return result;
    }

    public List<TextureMesh> textureMeshes() {
        return textureMeshes(false);
    }

    public List<TextureMesh> textureMeshes(boolean defaultPixelDepth) {
        final List<TextureMesh> result = new ArrayList<>();
        if (fields.get("texture_meshes") instanceof JsonArray meshes) {
            for (JsonElement element : meshes) {
                if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
                    result.add(new TextureMesh(element.getAsString(), Vec3.zero(), Vec3.zero(),
                            new Vec3(1, 1, 1), Vec3.zero(), defaultPixelDepth));
                    continue;
                }
                final JsonObject mesh = element.getAsJsonObject();
                final JsonElement scale = mesh.get("scale");
                final float uniform = scale != null && scale.isJsonPrimitive() ? scale.getAsFloat() : 1;
                result.add(new TextureMesh(mesh.get("texture").getAsString(), vector(mesh, "position"), vector(mesh, "rotation"),
                        scale instanceof JsonArray values ? new Vec3(values) : new Vec3(uniform, uniform, uniform),
                        vector(mesh, "local_pivot"), mesh.has("use_pixel_depth") ? mesh.get("use_pixel_depth").getAsBoolean() : defaultPixelDepth));
            }
        }
        return result;
    }

    private static Vec3 vector(JsonObject object, String key) {
        return new Vec3(object.getAsJsonArray(key));
    }

    /** Resolve independent position, normal and UV indices into triangles or quads with normalized UVs. */
    public List<List<Vertex>> polygons(float width, float height) {
        return polygons(width, height, Integer.MAX_VALUE, Integer.MAX_VALUE);
    }

    public List<List<Vertex>> polygons(float width, float height, int maxVertices, int maxFaces) {
        if (!(fields.get("poly_mesh") instanceof JsonObject source)) return List.of();
        return PolygonMesh.read(source, width, height, maxVertices, maxFaces).polygons();
    }
}
