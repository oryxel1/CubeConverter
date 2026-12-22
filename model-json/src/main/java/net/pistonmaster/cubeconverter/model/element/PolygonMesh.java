package net.pistonmaster.cubeconverter.model.element;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import net.pistonmaster.cubeconverter.model.element.BoneGeometry.Vertex;
import net.pistonmaster.cubeconverter.util.element.Vec3;

import java.util.ArrayList;
import java.util.List;

/** A validated indexed mesh with normalized UVs and independent attribute buffers. */
public final class PolygonMesh {
    private static final List<String> FIELDS = List.of("positions", "normals", "uvs");
    private final JsonObject data;

    private PolygonMesh(JsonObject data) {
        this.data = data;
    }

    public static PolygonMesh read(JsonObject source, float width, float height, int maxVertices, int maxFaces) {
        boolean normalized = source.has("normalized_uvs") && source.get("normalized_uvs").getAsBoolean();
        if (!normalized && (!(width > 0 && height > 0) || !Float.isFinite(width) || !Float.isFinite(height)))
            throw new IllegalArgumentException("Invalid mesh texture size");
        int[] counts = new int[3];
        for (int i = 0; i < 3; i++) {
            if (!(source.get(FIELDS.get(i)) instanceof JsonArray values) || values.size() > maxVertices)
                throw new IllegalArgumentException("Missing or oversized " + FIELDS.get(i));
            counts[i] = values.size();
        }
        JsonElement layout = source.get("polys");
        int stride = 0;
        if (layout instanceof JsonArray faces) {
            if (faces.size() > maxFaces) throw new IllegalArgumentException("Too many faces");
        } else {
            if (!(layout instanceof JsonPrimitive name)) throw new IllegalArgumentException("Missing polygon layout");
            stride = switch (name.getAsString()) {
                case "tri_list" -> 3;
                case "quad_list" -> 4;
                default -> throw new IllegalArgumentException("Unknown polygon layout");
            };
            if (counts[0] != counts[1] || counts[0] != counts[2] || counts[0] % stride != 0 || counts[0] / stride > maxFaces)
                throw new IllegalArgumentException("Invalid polygon list");
        }
        var result = new JsonObject();
        result.addProperty("normalized_uvs", true);
        for (String field : FIELDS) {
            var buffer = new JsonArray();
            boolean uv = field.equals("uvs");
            for (var entry : source.getAsJsonArray(field)) {
                if (!(entry instanceof JsonArray vector) || vector.size() != (uv ? 2 : 3))
                    throw new IllegalArgumentException("Invalid " + field);
                var copy = new JsonArray();
                for (int i = 0; i < vector.size(); i++) {
                    double value = number(vector.get(i));
                    if (uv && !normalized) value /= i == 0 ? width : height;
                    if (!Float.isFinite((float) value)) throw new IllegalArgumentException("Non-finite " + field);
                    copy.add(value);
                }
                buffer.add(copy);
            }
            result.add(field, buffer);
        }
        var polygons = new JsonArray();
        if (layout instanceof JsonArray faces) {
            for (var entry : faces) {
                if (!(entry instanceof JsonArray face) || (face.size() != 3 && face.size() != 4))
                    throw new IllegalArgumentException("Expected a triangle or quad");
                for (var corner : face) {
                    if (!(corner instanceof JsonArray indices) || indices.size() != 3)
                        throw new IllegalArgumentException("Expected three indices");
                    for (int i = 0; i < 3; i++) {
                        double index = number(indices.get(i));
                        if (index != (int) index || index < 0 || index >= counts[i])
                            throw new IllegalArgumentException("Invalid " + FIELDS.get(i) + " index");
                    }
                }
                polygons.add(face.deepCopy());
            }
        } else {
            for (int i = 0; i < counts[0]; i += stride) {
                var face = new JsonArray();
                for (int v = i; v < i + stride; v++) {
                    var indices = new JsonArray();
                    for (int axis = 0; axis < 3; axis++) indices.add(v);
                    face.add(indices);
                }
                polygons.add(face);
            }
        }
        result.add("polys", polygons);
        return new PolygonMesh(result);
    }

    private static double number(JsonElement value) {
        if (value instanceof JsonPrimitive scalar && scalar.isNumber()) return scalar.getAsDouble();
        throw new IllegalArgumentException("Expected a number");
    }

    public PolygonMesh join(PolygonMesh other, int maxVertices, int maxFaces) {
        var offsets = new int[3];
        for (int i = 0; i < 3; i++) {
            String field = FIELDS.get(i);
            offsets[i] = data.getAsJsonArray(field).size();
            if ((long) offsets[i] + other.data.getAsJsonArray(field).size() > maxVertices)
                throw new IllegalArgumentException("Too many vertices");
        }
        if ((long) data.getAsJsonArray("polys").size() + other.data.getAsJsonArray("polys").size() > maxFaces)
            throw new IllegalArgumentException("Too many faces");
        var result = toJson();
        for (String field : FIELDS) result.getAsJsonArray(field).addAll(other.data.getAsJsonArray(field).deepCopy());
        for (var element : other.data.getAsJsonArray("polys")) {
            var face = element.getAsJsonArray().deepCopy();
            for (var corner : face) {
                var indices = corner.getAsJsonArray();
                for (int i = 0; i < 3; i++) indices.set(i, new JsonPrimitive(indices.get(i).getAsInt() + offsets[i]));
            }
            result.getAsJsonArray("polys").add(face);
        }
        return new PolygonMesh(result);
    }

    public JsonObject toJson() {
        return data.deepCopy();
    }

    public List<List<Vertex>> polygons() {
        final List<List<Vertex>> result = new ArrayList<>();
        for (var polygon : data.getAsJsonArray("polys")) {
            var vertices = new ArrayList<Vertex>();
            for (var corner : polygon.getAsJsonArray()) {
                var indices = corner.getAsJsonArray();
                vertices.add(vertex(data, indices.get(0).getAsInt(), indices.get(1).getAsInt(), indices.get(2).getAsInt()));
            }
            result.add(vertices);
        }
        return result;
    }

    private static Vertex vertex(JsonObject mesh, int position, int normal, int uv) {
        final JsonArray coords = mesh.getAsJsonArray("uvs").get(uv).getAsJsonArray();
        return new Vertex(new Vec3(mesh.getAsJsonArray("positions").get(position).getAsJsonArray()),
                new Vec3(mesh.getAsJsonArray("normals").get(normal).getAsJsonArray()),
                coords.get(0).getAsFloat(), coords.get(1).getAsFloat());
    }
}
