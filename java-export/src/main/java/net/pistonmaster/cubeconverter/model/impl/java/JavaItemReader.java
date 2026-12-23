package net.pistonmaster.cubeconverter.model.impl.java;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.pistonmaster.cubeconverter.codec.GeometryCodecs;
import net.pistonmaster.cubeconverter.codec.JsonCodec.Preserved;
import net.pistonmaster.cubeconverter.codec.JsonCodec;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;
import net.pistonmaster.cubeconverter.codec.JsonOutput;
import net.pistonmaster.cubeconverter.model.element.Bone;
import net.pistonmaster.cubeconverter.model.element.Cube;
import net.pistonmaster.cubeconverter.util.element.Direction;
import net.pistonmaster.cubeconverter.util.element.UVMap;
import net.pistonmaster.cubeconverter.util.element.Vec2;
import net.pistonmaster.cubeconverter.util.element.Vec3;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

final class JavaItemReader {
    final JsonObject properties = new JsonObject();
    private record Element(Preserved<Bounds> bounds, Set<Direction> materials) {}
    private final Map<Cube, Element> elements = new IdentityHashMap<>();

    private final Map<Cube, Map<Direction, Float[]>> implicitUvs = new IdentityHashMap<>();
    private final Map<Cube, Integer> slots = new IdentityHashMap<>();
    boolean omitEmptyElements;
    boolean omitEmptyGroups;

    private record Child(Bone group, int position) {}
    private final Map<Bone, List<Child>> nested = new IdentityHashMap<>();
    private final Map<Bone, JsonObject> metadata = new IdentityHashMap<>();

    static JavaItemModel read(final JsonObject source) {
        final JsonArray dimensions = source.getAsJsonArray("texture_size");
        final Vec2 size = dimensions == null ? new Vec2(16, 16)
                : GeometryCodecs.VEC2.decode(dimensions, "texture_size");
        var textures = source.get("textures") instanceof JsonObject bindings
                ? JsonCodecs.TEXT.enumMap(Direction.class, Direction::name).decode(bindings) : Map.<Direction, String>of();
        final JavaItemModel item = JavaItemModel.withTextures(textures, size);
        item.imported.omitEmptyElements = !source.has("elements");
        item.imported.omitEmptyGroups = !source.has("groups");
        source.entrySet().forEach(entry -> {
            if (entry.getKey().equals("display") && entry.getValue() instanceof JsonObject display) {
                display.entrySet().forEach(field -> item.display().add(field.getKey(), field.getValue().deepCopy()));
            } else if (!entry.getKey().equals("elements") && !entry.getKey().equals("groups")) {
                item.imported.properties.add(entry.getKey(), entry.getValue().deepCopy());
            }
        });
        // Only non-directional aliases belong to the uneditable source metadata.
        if (item.imported.properties.get("textures") instanceof JsonObject bindings) {
            textures.keySet().forEach(side -> bindings.remove(side.name()));
        }
        final JsonArray elements = source.has("elements") ? source.getAsJsonArray("elements") : new JsonArray();
        final Set<Integer> grouped = new HashSet<>();
        if (source.get("groups") instanceof JsonArray groups) {
            var decoder = JsonDecoder.recursive(128, JavaItemReader::group);
            for (var value : groups) {
                if (value instanceof JsonObject) item.imported.attach(item, decoder.decode(value), elements, grouped, null);
            }
        }
        final Bone root = new Bone("root", Vec3.zero(), Vec3.zero());
        for (int i = 0; i < elements.size(); i++) {
            if (!grouped.contains(i)) add(item, root, i, elements.get(i).getAsJsonObject());
        }
        if (!root.getCubes().isEmpty()) item.bones().add(root);
        if (item.imported.properties.get("textures") instanceof JsonObject bindings) {
            item.materialTextures().keySet().forEach(name -> bindings.remove("material_" + name));
        }
        return item;
    }

    private sealed interface Member permits Group, Reference {}
    private record Reference(int index) implements Member {}
    private record Group(String name, Vec3 origin, JsonObject fields, List<Member> children) implements Member {}

    private static JsonDecoder<Group> group(JsonDecoder<Group> nested) {
        return JsonDecoder.object(in -> {
            // Keep ignored entries in their original slots so edits retain the authored order.
            JsonDecoder<Member> child = value -> {
                if (value.value() instanceof JsonObject) return nested.decode(value);
                return new Reference(value.value() instanceof JsonPrimitive p && p.isNumber() ? p.getAsInt() : -1);
            };
            var fields = new JsonObject();
            in.object().entrySet().forEach(entry -> {
                if (!entry.getKey().equals("children")) fields.add(entry.getKey(), entry.getValue().deepCopy());
            });
            return new Group(in.get("name", JsonCodecs.TEXT, "group"), pivot(in), fields,
                    in.raw("children") instanceof JsonArray ? in.list("children", child) : List.of());
        });
    }

    private Bone attach(JavaItemModel item, Group group, JsonArray elements, Set<Integer> grouped, Bone owner) {
        Bone parent = new Bone(group.name(), group.origin(), Vec3.zero());
        if (owner != null) parent.setParent(owner.getName());
        item.bones().add(parent);
        metadata.put(parent, group.fields());
        for (int i = 0; i < group.children().size(); i++) {
            var child = group.children().get(i);
            if (child instanceof Group subgroup) {
                Bone bone = attach(item, subgroup, elements, grouped, parent);
                nested.computeIfAbsent(parent, key -> new ArrayList<>()).add(new Child(bone, i));
            } else if (child instanceof Reference ref && ref.index() >= 0 && ref.index() < elements.size()
                    && grouped.add(ref.index())) {
                add(item, parent, ref.index(), elements.get(ref.index()).getAsJsonObject());
                slots.put(parent.getCubes().get(ref.index()), i);
            }
        }
        return parent;
    }

    JsonObject groupFields(Bone parent) {
        JsonObject fields = metadata.get(parent);
        return fields == null ? new JsonObject() : fields.deepCopy();
    }

    // Use object identity so siblings with the same display name cannot steal each other's cubes.
    JsonArray groups(List<Bone> parents, Map<Bone, JsonObject> compiled, List<Cube> emitted) {
        Set<Bone> embedded = new HashSet<>();
        nested.forEach((owner, children) -> {
            if (!compiled.containsKey(owner)) return;
            var target = compiled.get(owner).getAsJsonArray("children").asList();
            int index = 0;
            for (Child child : children) {
                if (!compiled.containsKey(child.group())) continue;
                while (index < target.size() && slots.getOrDefault(emitted.get(target.get(index).getAsInt()),
                        Integer.MAX_VALUE) < child.position()) index++;
                target.add(index++, compiled.get(child.group()));
                embedded.add(child.group());
            }
        });
        JsonArray groups = new JsonArray();
        for (Bone parent : parents) {
            if (!embedded.contains(parent)) groups.add(compiled.get(parent));
        }
        return groups;
    }

    static final JsonCodec<Vec3> PIVOT = GeometryCodecs.VEC3.xmap(v -> v.add(-8, 0, -8), Vec3::withJavaOffset);

    /** Java faces use a 16-unit square, while the editable model uses texture pixels. */
    static JsonCodec<Float[]> uvCoordinates(Vec2 size) {
        return JsonCodec.of((out, uv) -> {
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
    }

    private static float finiteEdge(float value) {
        return Float.isFinite(value) ? value : value > 0 ? 16F : 0F;
    }

    private static Float[] pixels(Float[] uv, Vec2 size) {
        for (int i = 0; i < 4; i++) uv[i] *= (i % 2 == 0 ? size.getX() : size.getY()) / 16F;
        return uv;
    }

    private static Vec3 pivot(JsonInput in) {
        return in.getOrCreate("origin", PIVOT, () -> new Vec3(0, 8, 0));
    }

    private record Bounds(Vec3 from, Vec3 to) {
        Vec3 size() { return to.subtract(from); }
    }

    private static final JsonCodec<Bounds> BOUNDS = JsonCodec.object(
            GeometryCodecs.VEC3.fieldOf("from", Bounds::from).defaultFrom(Vec3::zero),
            GeometryCodecs.VEC3.fieldOf("to", Bounds::to).defaultFrom(Vec3::zero), Bounds::new);

    private record Pose(Vec3 pivot, Vec3 angles, String axis) {
        private static float angle(JsonInput in, String axis) {
            if (axis.equals(in.text("axis"))) return in.get("angle", JsonCodecs.NUMBER);
            return in.get(axis, JsonCodecs.NUMBER, 0F);
        }

        static final JsonCodec<Pose> CODEC = JsonCodec.of((out, pose) -> {
            var angles = pose.angles;
            var value = JsonOutput.object();
            if (pose.axis == null) {
                value.put("x", JsonCodecs.FLOAT, angles.getX()).put("y", JsonCodecs.FLOAT, angles.getY())
                        .put("z", JsonCodecs.FLOAT, angles.getZ());
            } else {
                float angle = angles.getX() != 0 ? angles.getX() : angles.getY() != 0 ? angles.getY() : angles.getZ();
                value.put("angle", JsonCodecs.FLOAT, angle).put("axis", JsonCodecs.STRING, pose.axis);
            }
            out.write(value.put("origin", PIVOT, pose.pivot).build());
        }, in -> new Pose(JavaItemReader.pivot(in),
                new Vec3(angle(in, "x"), angle(in, "y"), angle(in, "z")), in.text("axis")));
    }

    private static final JsonCodec<Preserved<Bounds>> ELEMENT = BOUNDS.preserving("from", "to");

    JsonObject element(Cube cube, int index) {
        var authored = elements.get(cube);
        var from = cube.getPosition().asJavaPosition(cube.getSize());
        var bounds = new Bounds(from, from.add(cube.getSize()));
        JsonObject result;
        if (authored == null) result = BOUNDS.encode(bounds).getAsJsonObject();
        else {
            // Reversing the reflection and offset can round fractional coordinates twice.
            var saved = authored.bounds();
            var original = saved.value();
            var size = original.size();
            if (!size.subtract(cube.getSize()).isZero()
                    || !original.from().asBedrockPosition(size).subtract(cube.getPosition()).isZero()) {
                saved = saved.withValue(bounds);
            }
            result = ELEMENT.encode(saved).getAsJsonObject();
            // Editable bindings must not reappear after removal from the material map.
            for (var side : authored.materials()) {
                result.getAsJsonObject("faces").getAsJsonObject(side.name().toLowerCase(Locale.ROOT)).remove("texture");
            }
        }
        if (!result.has("name")) result.addProperty("name", index);
        var pose = new Pose(cube.getPivot(), cube.getRotation(), cube.isThereOneAngleOnly() ? cube.getAxis() : null);
        var rotation = result.get("rotation") instanceof JsonObject old ? JsonOutput.edit(old) : JsonOutput.object();
        result.add("rotation", rotation.replace(Pose.CODEC.encode(pose).getAsJsonObject(),
                "origin", "angle", "axis", "x", "y", "z").build());
        return result;
    }

    private static void add(JavaItemModel item, Bone parent, int index, JsonObject element) {
        var saved = ELEMENT.decode(element);
        var bounds = saved.value();
        var from = bounds.from();
        var to = bounds.to();
        var size = bounds.size();
        var pose = Pose.CODEC.decode(JsonInput.root(element).objectOrEmpty("rotation"));
        final UVMap map = UVMap.fromPerfaceUV(new JsonObject());
        final Map<Direction, Float[]> implicit = new EnumMap<>(Direction.class);
        final JsonObject faces = element.getAsJsonObject("faces");
        final JsonObject textures = item.imported.properties.getAsJsonObject("textures");
        for (Direction direction : Direction.values()) {
            final String key = direction.name().toLowerCase(Locale.ROOT);
            if (faces == null || !(faces.get(key) instanceof JsonObject face)) continue;
            if (textures != null && face.get("texture") instanceof JsonPrimitive texture) {
                String alias = texture.getAsString();
                if (alias.startsWith("#material_") && alias.length() > "#material_".length()
                        && textures.get(alias.substring(1)) instanceof JsonPrimitive binding) {
                    String material = alias.substring("#material_".length());
                    item.materialTextures().put(material, binding.getAsString());
                    map.getMaterialInstances().put(direction, material);
                }
            }
            var uv = face.get("uv") instanceof JsonArray explicit ? item.uvCoordinates.decode(explicit)
                    : pixels(defaultUv(direction, from, to), item.textureSize());
            map.getUvMap().put(direction, uv);
            if (!face.has("uv")) implicit.put(direction, uv.clone());
            if (face.has("rotation")) map.getUvRotation().put(direction, face.get("rotation").getAsFloat());
        }
        final Cube cube = new Cube(pose.pivot(), from.asBedrockPosition(size), size, pose.angles(), false, map);
        if (!implicit.isEmpty()) item.imported.implicitUvs.put(cube, implicit);
        cube.setParent(parent.getName());
        parent.getCubes().put(index, cube);
        item.imported.elements.put(cube, new Element(saved, Set.copyOf(map.getMaterialInstances().keySet())));
    }

    // A caller can replace or edit the exposed array. Only untouched defaults follow the bounds.
    JsonArray automaticUv(Cube cube, Direction side, Float[] current) {
        final var defaults = implicitUvs.get(cube);
        if (defaults == null || !Arrays.equals(defaults.get(side), current)) return null;
        final Vec3 from = cube.getPosition().asJavaPosition(cube.getSize());
        var array = new JsonArray(4);
        for (float value : defaultUv(side, from, from.add(cube.getSize()))) {
            array.add(finiteEdge(value));
        }
        return array;
    }

    private static Float[] defaultUv(Direction side, Vec3 a, Vec3 b) {
        return switch (side) {
            case DOWN -> new Float[]{a.getX(), 16 - b.getZ(), b.getX(), 16 - a.getZ()};
            case UP -> new Float[]{a.getX(), a.getZ(), b.getX(), b.getZ()};
            case NORTH -> new Float[]{16 - b.getX(), 16 - b.getY(), 16 - a.getX(), 16 - a.getY()};
            case SOUTH -> new Float[]{a.getX(), 16 - b.getY(), b.getX(), 16 - a.getY()};
            case WEST -> new Float[]{a.getZ(), 16 - b.getY(), b.getZ(), 16 - a.getY()};
            case EAST -> new Float[]{16 - b.getZ(), 16 - b.getY(), 16 - a.getZ(), 16 - a.getY()};
        };
    }
}
