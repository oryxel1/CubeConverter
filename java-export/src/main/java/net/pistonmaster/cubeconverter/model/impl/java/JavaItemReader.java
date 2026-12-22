package net.pistonmaster.cubeconverter.model.impl.java;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.pistonmaster.cubeconverter.codec.GeometryCodecs;
import net.pistonmaster.cubeconverter.codec.JsonCodec;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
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
    final Map<Cube, JsonObject> elements = new IdentityHashMap<>();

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
        final var textures = new EnumMap<Direction, String>(Direction.class);
        if (source.get("textures") instanceof JsonObject bindings) {
            for (Direction side : Direction.values()) {
                if (bindings.has(side.name())) textures.put(side, bindings.get(side.name()).getAsString());
            }
        }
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
            for (JsonElement value : groups) {
                if (value instanceof JsonObject group) item.imported.readGroup(item, group, elements, grouped, null, 0);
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

    private Bone readGroup(JavaItemModel item, JsonObject group, JsonArray elements, Set<Integer> grouped,
                             Bone owner, int depth) {
        if (depth >= 128) throw new IllegalArgumentException("Java model groups nested too deeply");
        Bone parent = new Bone(group.has("name") ? group.get("name").getAsString() : "group",
                pivot(group), Vec3.zero());
        if (owner != null) parent.setParent(owner.getName());
        item.bones().add(parent);
        JsonObject fields = new JsonObject();
        group.entrySet().forEach(entry -> {
            if (!entry.getKey().equals("children")) fields.add(entry.getKey(), entry.getValue().deepCopy());
        });
        metadata.put(parent, fields);
        if (group.get("children") instanceof JsonArray children) {
            for (int i = 0; i < children.size(); i++) {
                JsonElement child = children.get(i);
                if (child instanceof JsonObject subgroup) {
                    Bone nestedGroup = readGroup(item, subgroup, elements, grouped, parent, depth + 1);
                    nested.computeIfAbsent(parent, key -> new ArrayList<>()).add(new Child(nestedGroup, i));
                } else if (child.isJsonPrimitive() && child.getAsJsonPrimitive().isNumber()) {
                    int index = child.getAsInt();
                    if (index >= 0 && index < elements.size() && grouped.add(index)) {
                        add(item, parent, index, elements.get(index).getAsJsonObject());
                        slots.put(parent.getCubes().get(index), i);
                    }
                }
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

    private static Vec3 pivot(final JsonObject data) {
        return data.has("origin") ? new Vec3(data.getAsJsonArray("origin")).add(-8, 0, -8) : new Vec3(0, 8, 0);
    }

    record Bounds(Vec3 from, Vec3 to) {
        Vec3 size() { return to.subtract(from); }
    }

    static final JsonCodec<Bounds> BOUNDS = JsonCodec.object(
            GeometryCodecs.VEC3.fieldOf("from", Bounds::from).defaultFrom(Vec3::zero),
            GeometryCodecs.VEC3.fieldOf("to", Bounds::to).defaultFrom(Vec3::zero), Bounds::new);

    record Pose(Vec3 pivot, Vec3 angles, String axis) {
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
            out.write(value.put("origin", GeometryCodecs.VEC3, pose.pivot.withJavaOffset()).build());
        }, in -> new Pose(JavaItemReader.pivot(in.object()),
                new Vec3(angle(in, "x"), angle(in, "y"), angle(in, "z")), in.text("axis")));
    }

    // Reversing the X reflection and model offset can round fractional coordinates twice.
    static boolean unchangedBounds(Cube cube, JsonObject original) {
        var bounds = BOUNDS.decode(original);
        var size = bounds.size();
        return size.subtract(cube.getSize()).isZero()
                && bounds.from().asBedrockPosition(size).subtract(cube.getPosition()).isZero();
    }

    private static void add(JavaItemModel item, Bone parent, int index, JsonObject element) {
        var bounds = BOUNDS.decode(element);
        var from = bounds.from();
        var to = bounds.to();
        var size = bounds.size();
        var pose = Pose.CODEC.decode(JsonInput.root(element).objectOrEmpty("rotation"));
        final UVMap map = UVMap.fromPerfaceUV(new JsonObject());
        final Map<Direction, Float[]> implicit = new EnumMap<>(Direction.class);
        final JsonObject saved = element.deepCopy();
        final JsonObject faces = saved.getAsJsonObject("faces");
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
                    face.remove("texture");
                }
            }
            final Float[] uv = defaultUv(direction, from, to);
            for (int i = 0; i < 4; i++) {
                if (face.get("uv") instanceof JsonArray explicit) uv[i] = explicit.get(i).getAsFloat();
                uv[i] *= (i % 2 == 0 ? item.textureSize().getX() : item.textureSize().getY()) / 16F;
            }
            map.getUvMap().put(direction, uv);
            if (!face.has("uv")) implicit.put(direction, uv.clone());
            if (face.has("rotation")) map.getUvRotation().put(direction, face.get("rotation").getAsFloat());
        }
        final Cube cube = new Cube(pose.pivot(), from.asBedrockPosition(size), size, pose.angles(), false, map);
        if (!implicit.isEmpty()) item.imported.implicitUvs.put(cube, implicit);
        cube.setParent(parent.getName());
        parent.getCubes().put(index, cube);
        item.imported.elements.put(cube, saved);
    }

    // A caller can replace or edit the exposed array. Only untouched defaults follow the bounds.
    Float[] automaticUv(Cube cube, Direction side, Float[] current) {
        final var defaults = implicitUvs.get(cube);
        if (defaults == null || !Arrays.equals(defaults.get(side), current)) return null;
        final Vec3 from = cube.getPosition().asJavaPosition(cube.getSize());
        return defaultUv(side, from, from.add(cube.getSize()));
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
