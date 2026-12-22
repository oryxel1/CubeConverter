package org.cube.converter.model.impl.java;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import org.cube.converter.model.element.Cube;
import org.cube.converter.model.element.Parent;
import org.cube.converter.util.element.Direction;
import org.cube.converter.util.element.Position2V;
import org.cube.converter.util.element.Position3V;
import org.cube.converter.util.element.UVMap;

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

    private record Child(Parent group, int position) {}
    private final Map<Parent, List<Child>> nested = new IdentityHashMap<>();
    private final Map<Parent, JsonObject> metadata = new IdentityHashMap<>();

    static JavaItemModel read(final JsonObject source) {
        final JsonArray dimensions = source.getAsJsonArray("texture_size");
        final Position2V size = dimensions == null ? new Position2V(16, 16)
                : new Position2V(dimensions.get(0).getAsFloat(), dimensions.get(1).getAsFloat());
        final var textures = new EnumMap<Direction, String>(Direction.class);
        if (source.get("textures") instanceof JsonObject bindings) {
            for (Direction side : Direction.values()) {
                if (bindings.has(side.name())) textures.put(side, bindings.get(side.name()).getAsString());
            }
        }
        final JavaItemModel item = new JavaItemModel(textures, size);
        item.imported.omitEmptyElements = !source.has("elements");
        item.imported.omitEmptyGroups = !source.has("groups");
        source.entrySet().forEach(entry -> {
            if (entry.getKey().equals("display") && entry.getValue() instanceof JsonObject display) {
                display.entrySet().forEach(field -> item.getDisplay().add(field.getKey(), field.getValue().deepCopy()));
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
        final Parent root = new Parent("root", Position3V.zero(), Position3V.zero());
        for (int i = 0; i < elements.size(); i++) {
            if (!grouped.contains(i)) add(item, root, i, elements.get(i).getAsJsonObject());
        }
        if (!root.getCubes().isEmpty()) item.getParents().add(root);
        if (item.imported.properties.get("textures") instanceof JsonObject bindings) {
            item.getMaterialTextures().keySet().forEach(name -> bindings.remove("material_" + name));
        }
        return item;
    }

    private Parent readGroup(JavaItemModel item, JsonObject group, JsonArray elements, Set<Integer> grouped,
                             Parent owner, int depth) {
        if (depth >= 128) throw new IllegalArgumentException("Java model groups nested too deeply");
        Parent parent = new Parent(group.has("name") ? group.get("name").getAsString() : "group",
                pivot(group), Position3V.zero());
        if (owner != null) parent.setParent(owner.getName());
        item.getParents().add(parent);
        JsonObject fields = new JsonObject();
        group.entrySet().forEach(entry -> {
            if (!entry.getKey().equals("children")) fields.add(entry.getKey(), entry.getValue().deepCopy());
        });
        metadata.put(parent, fields);
        if (group.get("children") instanceof JsonArray children) {
            for (int i = 0; i < children.size(); i++) {
                JsonElement child = children.get(i);
                if (child instanceof JsonObject subgroup) {
                    Parent nestedGroup = readGroup(item, subgroup, elements, grouped, parent, depth + 1);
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

    JsonObject groupFields(Parent parent) {
        JsonObject fields = metadata.get(parent);
        return fields == null ? new JsonObject() : fields.deepCopy();
    }

    // Use object identity so siblings with the same display name cannot steal each other's cubes.
    JsonArray groups(List<Parent> parents, Map<Parent, JsonObject> compiled, List<Cube> emitted) {
        Set<Parent> embedded = new HashSet<>();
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
        for (Parent parent : parents) {
            if (!embedded.contains(parent)) groups.add(compiled.get(parent));
        }
        return groups;
    }

    private static Position3V pivot(final JsonObject data) {
        return data.has("origin") ? new Position3V(data.getAsJsonArray("origin")).add(-8, 0, -8) : new Position3V(0, 8, 0);
    }

    // Reversing the X reflection and model offset can round fractional coordinates twice.
    static boolean unchangedBounds(Cube cube, JsonObject original) {
        final Position3V from = new Position3V(original.getAsJsonArray("from"));
        final Position3V size = new Position3V(original.getAsJsonArray("to")).subtract(from);
        return size.subtract(cube.getSize()).isZero()
                && from.asBedrockPosition(size).subtract(cube.getPosition()).isZero();
    }

    private static void add(JavaItemModel item, Parent parent, int index, JsonObject element) {
        final Position3V from = new Position3V(element.getAsJsonArray("from"));
        final Position3V to = new Position3V(element.getAsJsonArray("to"));
        final Position3V size = to.subtract(from);
        final JsonObject pose = element.has("rotation") ? element.getAsJsonObject("rotation") : new JsonObject();
        final Position3V angles = new Position3V(angle(pose, "x"), angle(pose, "y"), angle(pose, "z"));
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
                    item.getMaterialTextures().put(material, binding.getAsString());
                    map.getMaterialInstances().put(direction, material);
                    face.remove("texture");
                }
            }
            final Float[] uv = defaultUv(direction, from, to);
            for (int i = 0; i < 4; i++) {
                if (face.get("uv") instanceof JsonArray explicit) uv[i] = explicit.get(i).getAsFloat();
                uv[i] *= (i % 2 == 0 ? item.getTextureSize().getX() : item.getTextureSize().getY()) / 16F;
            }
            map.getUvMap().put(direction, uv);
            if (!face.has("uv")) implicit.put(direction, uv.clone());
            if (face.has("rotation")) map.getUvRotation().put(direction, face.get("rotation").getAsFloat());
        }
        final Cube cube = new Cube(pivot(pose), from.asBedrockPosition(size), size, angles, false, map);
        if (!implicit.isEmpty()) item.imported.implicitUvs.put(cube, implicit);
        cube.setParent(parent.getName());
        parent.getCubes().put(index, cube);
        item.imported.elements.put(cube, saved);
    }

    // A caller can replace or edit the exposed array. Only untouched defaults follow the bounds.
    Float[] automaticUv(Cube cube, Direction side, Float[] current) {
        final var defaults = implicitUvs.get(cube);
        if (defaults == null || !Arrays.equals(defaults.get(side), current)) return null;
        final Position3V from = cube.getPosition().asJavaPosition(cube.getSize());
        return defaultUv(side, from, from.add(cube.getSize()));
    }

    private static float angle(JsonObject pose, String axis) {
        if (pose.has("axis") && axis.equals(pose.get("axis").getAsString())) return pose.get("angle").getAsFloat();
        return pose.has(axis) ? pose.get(axis).getAsFloat() : 0;
    }

    private static Float[] defaultUv(Direction side, Position3V a, Position3V b) {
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
