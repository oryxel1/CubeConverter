package net.pistonmaster.cubeconverter.model.element;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.codec.ContextualCodec;
import net.pistonmaster.cubeconverter.codec.JsonCodec;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonEncoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;
import net.pistonmaster.cubeconverter.model.element.BoneGeometry.Vertex;
import net.pistonmaster.cubeconverter.util.element.Vec3;

import java.util.ArrayList;
import java.util.List;

import static net.pistonmaster.cubeconverter.codec.JsonCodecs.BOOLEAN;
import static net.pistonmaster.cubeconverter.codec.JsonCodecs.DOUBLE;
import static net.pistonmaster.cubeconverter.codec.JsonCodecs.INT;
import static net.pistonmaster.cubeconverter.codec.JsonCodecs.STRING;

/** A validated indexed mesh with normalized UVs and independent attribute buffers. */
public final class PolygonMesh {
    private record Vector(double x, double y, double z) {
        Vec3 vector() { return new Vec3((float) x, (float) y, (float) z); }
    }

    private record UV(double u, double v) {}
    private record Index(int position, int normal, int uv) {
        Index offset(Index base) {
            return new Index(position + base.position, normal + base.normal, uv + base.uv);
        }
    }

    private static final JsonCodec<Double> COMPONENT = DOUBLE.validate(n -> Float.isFinite(n.floatValue()), "finite mesh vector");
    private static final JsonCodec<Vector> VECTOR = JsonCodec.tuple(
            COMPONENT, Vector::x, COMPONENT, Vector::y, COMPONENT, Vector::z, Vector::new);
    private static final JsonCodec<UV> UV_PAIR = JsonCodec.tuple(DOUBLE, UV::u, DOUBLE, UV::v, UV::new);
    private static final JsonCodec<Index> INDEX = indices(INT, INT, INT);

    private static JsonCodec<Index> indices(JsonCodec<Integer> position, JsonCodec<Integer> normal, JsonCodec<Integer> uv) {
        return JsonCodec.tuple(position, Index::position, normal, Index::normal, uv, Index::uv, Index::new);
    }

    private static final JsonEncoder<PolygonMesh> MESH = JsonEncoder.object(
            BOOLEAN.field("normalized_uvs", mesh -> true),
            VECTOR.list().field("positions", mesh -> mesh.positions),
            VECTOR.list().field("normals", mesh -> mesh.normals),
            UV_PAIR.list().field("uvs", mesh -> mesh.uvs),
            INDEX.list(3, 4).list().field("polys", mesh -> mesh.faces));

    private final List<Vector> positions;
    private final List<Vector> normals;
    private final List<UV> uvs;
    private final List<List<Index>> faces;

    private PolygonMesh(List<Vector> positions, List<Vector> normals, List<UV> uvs, List<List<Index>> faces) {
        this.positions = positions;
        this.normals = normals;
        this.uvs = uvs;
        this.faces = faces;
    }

    public record Context(float width, float height, int maxVertices, int maxFaces) {}

    public static final ContextualCodec<Context, PolygonMesh> CODEC = context -> JsonCodec.of(MESH,
            decoder(context.width, context.height, context.maxVertices, context.maxFaces, true))
            .validate(mesh -> mesh.positions.size() <= context.maxVertices && mesh.normals.size() <= context.maxVertices
                    && mesh.uvs.size() <= context.maxVertices && mesh.faces.size() <= context.maxFaces, "Mesh exceeds limits");

    public static PolygonMesh read(JsonObject source, float width, float height, int maxVertices, int maxFaces) {
        return CODEC.bind(new Context(width, height, maxVertices, maxFaces)).decode(source);
    }

    static JsonDecoder<List<List<Vertex>>> projection(float width, float height) {
        return decoder(width, height, Integer.MAX_VALUE, Integer.MAX_VALUE, false).map(PolygonMesh::polygons);
    }

    private static JsonDecoder<PolygonMesh> decoder(float width, float height, int maxVertices, int maxFaces,
                                                    boolean useNormals) {
        return in -> {
            boolean normalized = in.flag("normalized_uvs");
            if (!normalized && (!(width > 0 && height > 0) || !Float.isFinite(width) || !Float.isFinite(height)))
                throw in.expected("valid mesh texture size");
            // The Java exporter derives orientation from positions. Never dereference a source
            // normal there, even when a mesh contains stale normal indices.
            var counts = new Index(count(in.field("positions"), maxVertices), count(in.field("normals"), maxVertices),
                    count(in.field("uvs"), maxVertices));
            var faces = polygons(in.field("polys"), counts, maxFaces, useNormals);
            var uv = UV_PAIR.map(pair -> normalized ? pair : new UV(pair.u / width, pair.v / height))
                    .validate(pair -> Float.isFinite((float) pair.u) && Float.isFinite((float) pair.v), "finite mesh UV");
            return new PolygonMesh(in.list("positions", VECTOR), useNormals ? in.list("normals", VECTOR) : List.of(),
                    in.list("uvs", uv), faces);
        };
    }

    private static int count(JsonInput field, int limit) {
        int size = field.array().size();
        if (size > limit) throw field.expected("at most " + limit + " vertices");
        return size;
    }

    private static JsonCodec<Integer> index(int size, String name) {
        return INT.validate(i -> i >= 0 && i < size, "valid " + name + " index");
    }

    private static List<List<Index>> polygons(JsonInput layout, Index counts, int maxFaces, boolean useNormals) {
        if (layout.value() instanceof JsonArray) {
            var corner = indices(index(counts.position, "positions"), useNormals ? index(counts.normal, "normals") : INT,
                    index(counts.uv, "uvs"));
            return corner.list(3, 4).list(0, maxFaces).decode(layout);
        }
        int stride = switch (STRING.decode(layout)) {
            case "tri_list" -> 3;
            case "quad_list" -> 4;
            default -> throw layout.expected("tri_list or quad_list");
        };
        int size = counts.position;
        if (size != counts.normal || size != counts.uv || size % stride != 0 || size / stride > maxFaces)
            throw layout.expected("matching polygon buffers");
        var faces = new ArrayList<List<Index>>(size / stride);
        for (int i = 0; i < size; i += stride) {
            var face = new ArrayList<Index>(stride);
            for (int v = i; v < i + stride; v++) face.add(new Index(v, v, v));
            faces.add(face);
        }
        return faces;
    }

    private static <T> List<T> concat(List<T> first, List<T> second) {
        var result = new ArrayList<T>(first.size() + second.size());
        result.addAll(first);
        result.addAll(second);
        return result;
    }

    public PolygonMesh join(PolygonMesh other, int maxVertices, int maxFaces) {
        if ((long) positions.size() + other.positions.size() > maxVertices
                || (long) normals.size() + other.normals.size() > maxVertices
                || (long) uvs.size() + other.uvs.size() > maxVertices)
            throw new IllegalArgumentException("Too many vertices");
        if ((long) faces.size() + other.faces.size() > maxFaces) throw new IllegalArgumentException("Too many faces");
        var offsets = new Index(positions.size(), normals.size(), uvs.size());
        var joined = new ArrayList<>(faces);
        for (var face : other.faces) joined.add(face.stream().map(index -> index.offset(offsets)).toList());
        return new PolygonMesh(concat(positions, other.positions), concat(normals, other.normals), concat(uvs, other.uvs), joined);
    }

    public JsonObject toJson() { return MESH.encode(this).getAsJsonObject(); }

    public List<List<Vertex>> polygons() {
        var result = new ArrayList<List<Vertex>>(faces.size());
        for (var face : faces) {
            var vertices = new ArrayList<Vertex>(face.size());
            for (var index : face) {
                UV uv = uvs.get(index.uv);
                vertices.add(new Vertex(positions.get(index.position).vector(),
                        normals.isEmpty() ? Vec3.zero() : normals.get(index.normal).vector(),
                        (float) uv.u, (float) uv.v));
            }
            result.add(vertices);
        }
        return result;
    }
}
