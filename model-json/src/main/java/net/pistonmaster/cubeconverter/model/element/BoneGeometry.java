package net.pistonmaster.cubeconverter.model.element;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.codec.ContextualCodec;
import net.pistonmaster.cubeconverter.codec.GeometryCodecs;
import net.pistonmaster.cubeconverter.codec.JsonCodec;
import net.pistonmaster.cubeconverter.codec.JsonEncoder;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;
import net.pistonmaster.cubeconverter.util.element.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** Non-cuboid geometry in the bone's authored model space. */
public final class BoneGeometry {
    public record Locator(Vec3 offset, Vec3 rotation, boolean ignoreInheritedScale) {}
    public record Vertex(Vec3 position, Vec3 normal, float u, float v) {}
    public record TextureMesh(String texture, Vec3 position, Vec3 rotation, Vec3 scale,
                              Vec3 localPivot, boolean usePixelDepth) {}

    private final JsonObject fields = new JsonObject();
    private final JsonInput input = JsonInput.root(fields);

    public void read(JsonObject bone) {
        for (String key : List.of("locators", "poly_mesh", "texture_meshes", "binding", "render_group_id", "reset", "neverRender")) {
            if (bone.has(key)) fields.add(key, bone.get(key).deepCopy());
        }
    }

    private static final JsonDecoder<Boolean> FLAG = in -> in.required().isJsonPrimitive() && in.value().getAsBoolean();
    private final Supplier<Boolean> hidden = FLAG.lazyField("neverRender", false).decode(input);
    private final Supplier<Boolean> reset = FLAG.lazyField("reset", false).decode(input);
    private final Supplier<String> binding = JsonCodecs.TEXT.lazyField("binding", null).decode(input);
    private final Supplier<Integer> renderGroup = JsonCodecs.INT.lazyField("render_group_id", null).decode(input);

    public boolean neverRender() { return hidden.get(); }
    public boolean reset() { return reset.get(); }
    public String binding() { return binding.get(); }
    public Integer renderGroupId() { return renderGroup.get(); }
    public boolean hasPolygonMesh() { return fields.has("poly_mesh"); }

    public JsonObject toJson() {
        return fields.deepCopy();
    }

    private static final JsonDecoder<Locator> LOCATOR = JsonDecoder.<Locator>of(in ->
            new Locator(GeometryCodecs.VEC3.decode(in), Vec3.zero(), false)).when(JsonElement::isJsonArray,
            in -> new Locator(vector(in, "offset"), vector(in, "rotation"), in.flag("ignore_inherited_scale")));

    private static final JsonDecoder<Supplier<Map<String, Locator>>> LOCATORS = LOCATOR
            .membersWhere(value -> value.isJsonArray() || value.isJsonObject())
            .when(JsonElement::isJsonObject, in -> Map.of())
            .lazyField("locators", Map.of());
    private final Supplier<Map<String, Locator>> locators = LOCATORS.decode(input);

    public Map<String, Locator> locators() { return new LinkedHashMap<>(locators.get()); }

    private static final JsonEncoder<TextureMesh> MESH_FIELDS = JsonEncoder.object(
            JsonCodecs.STRING.field("texture", TextureMesh::texture),
            GeometryCodecs.VEC3.field("position", TextureMesh::position),
            GeometryCodecs.VEC3.field("rotation", TextureMesh::rotation),
            GeometryCodecs.VEC3.field("scale", TextureMesh::scale),
            GeometryCodecs.VEC3.field("local_pivot", TextureMesh::localPivot),
            JsonCodecs.BOOLEAN.field("use_pixel_depth", TextureMesh::usePixelDepth));

    /** Expand shorthand with the caller's pixel-depth default and always write explicit values. */
    public static final ContextualCodec<Boolean, TextureMesh> TEXTURE_MESH =
            pixelDepth -> JsonCodec.of(MESH_FIELDS, textureMesh(pixelDepth));

    private static JsonDecoder<TextureMesh> textureMesh(boolean pixelDepth) {
        return JsonCodecs.STRING.map(name -> new TextureMesh(name, Vec3.zero(), Vec3.zero(),
                new Vec3(1, 1, 1), Vec3.zero(), pixelDepth)).when(
                value -> value.isJsonPrimitive() && value.getAsJsonPrimitive().isString(),
                in -> new TextureMesh(in.get("texture", JsonCodecs.TEXT), vector(in, "position"), vector(in, "rotation"),
                        scale(in), vector(in, "local_pivot"), in.has("use_pixel_depth") ? in.flag("use_pixel_depth") : pixelDepth));
    }

    private static Vec3 scale(JsonInput in) {
        var scale = in.raw("scale");
        return scale != null && (scale.isJsonArray() || scale.isJsonPrimitive())
                ? in.get("scale", GeometryCodecs.UNIFORM_VEC3) : new Vec3(1, 1, 1);
    }

    public List<TextureMesh> textureMeshes() { return textureMeshes(false); }

    public List<TextureMesh> textureMeshes(boolean defaultPixelDepth) {
        if (!(fields.get("texture_meshes") instanceof JsonArray)) return new ArrayList<>();
        return new ArrayList<>(input.list("texture_meshes", TEXTURE_MESH.bind(defaultPixelDepth)));
    }

    private static Vec3 vector(JsonInput in, String key) {
        return in.getOrCreate(key, GeometryCodecs.VEC3, Vec3::zero);
    }

    /** Java item faces derive their normals from winding. Only project positions and texture coordinates. */
    public List<List<Vertex>> projectedPolygons(float width, float height) {
        if (!hasPolygonMesh()) return List.of();
        return input.get("poly_mesh", PolygonMesh.projection(width, height));
    }

    /** Resolve independent position, normal and UV indices into triangles or quads with normalized UVs. */
    public List<List<Vertex>> polygons(float width, float height) {
        return polygons(width, height, Integer.MAX_VALUE, Integer.MAX_VALUE);
    }

    public List<List<Vertex>> polygons(float width, float height, int maxVertices, int maxFaces) {
        if (!(fields.get("poly_mesh") instanceof JsonObject)) return List.of();
        return input.get("poly_mesh", PolygonMesh.CODEC.bind(
                new PolygonMesh.Context(width, height, maxVertices, maxFaces))).polygons();
    }
}
