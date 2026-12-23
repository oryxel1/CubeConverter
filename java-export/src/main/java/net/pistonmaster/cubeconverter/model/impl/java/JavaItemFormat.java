package net.pistonmaster.cubeconverter.model.impl.java;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.pistonmaster.cubeconverter.codec.ContextualCodec;
import net.pistonmaster.cubeconverter.codec.GeometryCodecs;
import net.pistonmaster.cubeconverter.codec.JsonCodec;
import net.pistonmaster.cubeconverter.codec.JsonCodec.Preserved;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;
import net.pistonmaster.cubeconverter.codec.JsonOutput;
import net.pistonmaster.cubeconverter.codec.ObjectCodec;
import net.pistonmaster.cubeconverter.util.element.Direction;
import net.pistonmaster.cubeconverter.util.element.Vec2;
import net.pistonmaster.cubeconverter.util.element.Vec3;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Wire definitions for Java item models. Keep editing and group ownership in JavaItemReader. */
final class JavaItemFormat {
    private JavaItemFormat() {}

    record Header(Vec2 size, Map<Direction, String> textures, Map<String, JsonElement> display) {}

    private static final JsonDecoder<Map<Direction, String>> TEXTURES = JsonCodecs.TEXT
            .enumMap(Direction.class, Direction::name).when(JsonElement::isJsonObject, in -> Map.of());
    // Display contexts and extension fields are user-editable and must retain their authored precision.
    private static final JsonDecoder<Map<String, JsonElement>> DISPLAY = JsonCodecs.JSON
            .map(JsonElement::deepCopy).members().when(JsonElement::isJsonObject, in -> Map.of());

    static final JsonDecoder<Header> HEADER = JsonDecoder.recordOf(
            in -> in.getOrCreate("texture_size", GeometryCodecs.VEC2, () -> new Vec2(16, 16)),
            TEXTURES.defaulted("textures", Map.of()), DISPLAY.defaulted("display", Map.of()), Header::new);

    record Face(JsonElement uv, JsonElement texture, Float rotation) {}

    private static final JsonCodec<Float> ROTATION = JsonCodec.of(JsonCodecs.FLOAT::encode, in -> in.value().getAsFloat());
    static final ObjectCodec<Face> FACE = JsonCodec.object(
            JsonCodecs.JSON.optionalFieldOf("uv", Face::uv),
            JsonCodecs.JSON.optionalFieldOf("texture", Face::texture),
            ROTATION.optionalFieldOf("rotation", Face::rotation), Face::new);

    sealed interface Member permits Group, Reference {}
    record Reference(int index) implements Member {}
    record Group(String name, Vec3 origin, JsonObject fields, List<Member> children) implements Member {}

    static final JsonDecoder<List<Group>> GROUPS = JsonDecoder.recursive(128, JavaItemFormat::group)
            .listWhere(JsonElement::isJsonObject).when(JsonElement::isJsonArray, in -> List.of());

    private static JsonDecoder<Group> group(JsonDecoder<Group> nested) {
        return JsonDecoder.object(in -> {
            // Keep ignored entries in their original slots so edits retain the authored order.
            JsonDecoder<Member> child = value -> {
                if (value.value() instanceof JsonObject) return nested.decode(value);
                return new Reference(value.value() instanceof JsonPrimitive p && p.isNumber() ? p.getAsInt() : -1);
            };
            return new Group(in.get("name", JsonCodecs.TEXT, "group"), pivot(in), in.remainder("children"),
                    in.raw("children") instanceof JsonArray ? in.list("children", child) : List.of());
        });
    }

    static final JsonCodec<Vec3> PIVOT = GeometryCodecs.VEC3.xmap(v -> v.add(-8, 0, -8), Vec3::withJavaOffset);

    /** Java faces use a 16-unit square, while the editable model uses texture pixels. */
    static final ContextualCodec<Vec2, Float[]> UV = size -> JsonCodec.of((out, uv) -> {
        var array = new JsonArray(4);
        for (int i = 0; i < 4; i++) {
            float dimension = i % 2 == 0 ? size.getX() : size.getY();
            float value = (float) (uv[i] * 16D / dimension);
            // Extreme box expansions can overflow. Leave finite out-of-range values intact.
            array.add(finiteEdge(value));
        }
        out.write(array);
    }, in -> {
        if (in.array().size() < 4) throw in.expected("four UV coordinates");
        var uv = new Float[4];
        for (int i = 0; i < 4; i++) uv[i] = in.index(i).value().getAsFloat();
        return pixels(uv, size);
    });

    static float finiteEdge(float value) {
        return Float.isFinite(value) ? value : value > 0 ? 16F : 0F;
    }

    static Float[] pixels(Float[] uv, Vec2 size) {
        for (int i = 0; i < 4; i++) uv[i] *= (i % 2 == 0 ? size.getX() : size.getY()) / 16F;
        return uv;
    }

    private static Vec3 pivot(JsonInput in) {
        return in.getOrCreate("origin", PIVOT, () -> new Vec3(0, 8, 0));
    }

    record Bounds(Vec3 from, Vec3 to) {
        Vec3 size() { return to.subtract(from); }
    }

    static final ObjectCodec<Bounds> BOUNDS = JsonCodec.object(
            GeometryCodecs.VEC3.fieldOf("from", Bounds::from).defaultFrom(Vec3::zero),
            GeometryCodecs.VEC3.fieldOf("to", Bounds::to).defaultFrom(Vec3::zero), Bounds::new);

    record Pose(Vec3 pivot, Vec3 angles, String axis) {
        private static float angle(JsonInput in, String axis) {
            if (axis.equals(in.text("axis"))) return in.get("angle", JsonCodecs.NUMBER);
            return in.get(axis, JsonCodecs.NUMBER, 0F);
        }

        private record Rotation(Vec3 angles, String axis) {}

        private static final ObjectCodec<Rotation> ROTATION = JsonCodec.<Rotation>of((out, rotation) -> {
            var angles = rotation.angles;
            var value = JsonOutput.object();
            if (rotation.axis == null) {
                value.put("x", JsonCodecs.FLOAT, angles.getX()).put("y", JsonCodecs.FLOAT, angles.getY())
                        .put("z", JsonCodecs.FLOAT, angles.getZ());
            } else {
                float angle = angles.getX() != 0 ? angles.getX() : angles.getY() != 0 ? angles.getY() : angles.getZ();
                value.put("angle", JsonCodecs.FLOAT, angle).put("axis", JsonCodecs.STRING, rotation.axis);
            }
            out.write(value.build());
        }, in -> new Rotation(new Vec3(angle(in, "x"), angle(in, "y"), angle(in, "z")), in.text("axis")))
                .owning("angle", "axis", "x", "y", "z");

        private static final ObjectCodec<Vec3> ORIGIN = JsonCodec.object(
                PIVOT.<Vec3>fieldOf("origin", value -> value).defaultFrom(() -> new Vec3(0, 8, 0)), value -> value);

        static final ObjectCodec<Pose> CODEC = ORIGIN.and(ROTATION, Pose::pivot,
                pose -> new Rotation(pose.angles, pose.axis),
                (pivot, rotation) -> new Pose(pivot, rotation.angles, rotation.axis));
    }

    static final JsonCodec<Preserved<Bounds>> ELEMENT = BOUNDS.preservingUnknown();

    record Surface(Float[] uv, boolean implicit, TextureReference texture, Float rotation) {}
    record Element(Preserved<Bounds> bounds, Pose pose, Map<Direction, Surface> faces) {}
    record Document(Header header, List<Element> elements, List<Group> groups, JsonObject properties,
                    boolean omitElements, boolean omitGroups) {}

    private static JsonDecoder<Element> element(Vec2 size) {
        var coordinates = UV.bind(size);
        var texture = TextureReference.REFERENCES.codec().when(
                value -> value instanceof JsonPrimitive p && p.isString(), in -> null);
        JsonDecoder<Surface> surface = in -> new Surface(
                in.raw("uv") instanceof JsonArray ? in.get("uv", coordinates) : null,
                !in.has("uv"), in.get("texture", texture, null), in.get("rotation", ROTATION, null));
        var faces = surface.when(JsonElement::isJsonObject, in -> null)
                .enumMap(Direction.class, side -> side.name().toLowerCase(Locale.ROOT));
        return JsonDecoder.recordOf(ELEMENT, in -> Pose.CODEC.decode(in.objectOrEmpty("rotation")),
                faces.defaulted("faces", Map.of()), Element::new);
    }

    static final JsonDecoder<Document> DOCUMENT = JsonDecoder.object(in -> {
        var header = HEADER.decode(in);
        var properties = in.raw("display") instanceof JsonObject
                ? in.remainder("elements", "groups", "display") : in.remainder("elements", "groups");
        return new Document(header, in.list("elements", element(header.size())), in.get("groups", GROUPS, List.of()),
                properties, !in.has("elements"), !in.has("groups"));
    });
}
