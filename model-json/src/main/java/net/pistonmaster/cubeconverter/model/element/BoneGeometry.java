package net.pistonmaster.cubeconverter.model.element;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.codec.GeometryCodecs;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;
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

    private static final JsonDecoder<Locator> LOCATOR = JsonDecoder.<Locator>of(in ->
            new Locator(GeometryCodecs.VEC3.decode(in), Vec3.zero(), false)).when(JsonElement::isJsonArray,
            in -> new Locator(vector(in, "offset"), vector(in, "rotation"), in.flag("ignore_inherited_scale")));

    public Map<String, Locator> locators() {
        if (!(fields.get("locators") instanceof JsonObject source)) return new LinkedHashMap<>();
        return new LinkedHashMap<>(LOCATOR.members(key -> source.get(key) instanceof JsonArray
                || source.get(key) instanceof JsonObject).decode(source, "$.locators"));
    }

    public List<TextureMesh> textureMeshes() { return textureMeshes(false); }

    public List<TextureMesh> textureMeshes(boolean defaultPixelDepth) {
        if (!(fields.get("texture_meshes") instanceof JsonArray meshes)) return new ArrayList<>();
        JsonDecoder<TextureMesh> mesh = in -> {
            boolean shorthand = in.value().isJsonPrimitive() && in.value().getAsJsonPrimitive().isString();
            var data = shorthand ? JsonInput.root(new JsonObject()) : in;
            var scale = data.raw("scale");

            return new TextureMesh(shorthand ? JsonCodecs.STRING.decode(in) : data.get("texture", JsonCodecs.TEXT),
                    vector(data, "position"), vector(data, "rotation"),
                    scale != null && (scale.isJsonArray() || scale.isJsonPrimitive())
                            ? data.get("scale", GeometryCodecs.UNIFORM_VEC3) : new Vec3(1, 1, 1),
                    vector(data, "local_pivot"), data.has("use_pixel_depth") ? data.flag("use_pixel_depth") : defaultPixelDepth);
        };
        return new ArrayList<>(mesh.list().decode(meshes, "$.texture_meshes"));
    }

    private static Vec3 vector(JsonInput in, String key) {
        return in.getOrCreate(key, GeometryCodecs.VEC3, Vec3::zero);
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
