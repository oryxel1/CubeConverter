package net.pistonmaster.cubeconverter.model.element;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;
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
        JsonDecoder<int[]> sizes = in -> {
            int[] counts = new int[FIELDS.size()];
            for (int i = 0; i < counts.length; i++) {
                var field = in.field(FIELDS.get(i));
                counts[i] = field.array().size();
                if (counts[i] > maxVertices) throw field.expected("at most " + maxVertices + " vertices");
            }
            return counts;
        };
        // Check the layout against all three buffers before allocating normalized copies.
        var faces = sizes.<JsonArray>flatMap(counts -> in -> polygons(in.field("polys"), counts, maxFaces)).decode(source);
        var result = new JsonObject();
        result.addProperty("normalized_uvs", true);
        for (String field : FIELDS) {
            var values = source.getAsJsonArray(field);
            result.add(field, buffer(values, field.equals("uvs"), normalized, width, height));
        }
        result.add("polys", faces);
        return new PolygonMesh(result);
    }

    private static JsonArray buffer(JsonArray values, boolean uv, boolean normalized, float width, float height) {
        var buffer = new JsonArray(values.size());
        for (var entry : values) {
            if (!(entry instanceof JsonArray vector) || vector.size() != (uv ? 2 : 3))
                throw new IllegalArgumentException("Invalid mesh vector");
            var copy = new JsonArray(vector.size());
            for (int i = 0; i < vector.size(); i++) {
                double value = number(vector.get(i));
                if (uv && !normalized) value /= i == 0 ? width : height;
                if (!Float.isFinite((float) value)) throw new IllegalArgumentException("Non-finite mesh vector");
                copy.add(value);
            }
            buffer.add(copy);
        }
        return buffer;
    }

    private static JsonArray polygons(JsonInput layout, int[] counts, int maxFaces) {
        if (layout.value() instanceof JsonArray faces) {
            if (faces.size() > maxFaces) throw layout.expected("at most " + maxFaces + " faces");
            for (int i = 0; i < faces.size(); i++) validateFace(layout.index(i), counts);
            return faces.deepCopy();
        }
        if (!(layout.value() instanceof JsonPrimitive name)) throw layout.expected("polygon layout");
        int stride = switch (name.getAsString()) {
            case "tri_list" -> 3;
            case "quad_list" -> 4;
            default -> throw layout.expected("tri_list or quad_list");
        };
        if (counts[0] != counts[1] || counts[0] != counts[2] || counts[0] % stride != 0 || counts[0] / stride > maxFaces)
            throw layout.expected("matching polygon buffers");
        var polygons = new JsonArray(counts[0] / stride);
        for (int i = 0; i < counts[0]; i += stride) {
            var face = new JsonArray(stride);
            for (int v = i; v < i + stride; v++) {
                var indices = new JsonArray(3);
                for (int axis = 0; axis < 3; axis++) indices.add(v);
                face.add(indices);
            }
            polygons.add(face);
        }
        return polygons;
    }

    private static void validateFace(JsonInput face, int[] counts) {
        int corners = face.array().size();
        if (corners != 3 && corners != 4) throw face.expected("triangle or quad");
        for (int i = 0; i < corners; i++) {
            var corner = face.index(i);
            if (corner.array().size() != counts.length) throw corner.expected("three indices");
            for (int axis = 0; axis < counts.length; axis++) {
                var field = corner.index(axis);
                double index = number(field.value());
                if (index != (int) index || index < 0 || index >= counts[axis])
                    throw field.expected("valid " + FIELDS.get(axis) + " index");
            }
        }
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
