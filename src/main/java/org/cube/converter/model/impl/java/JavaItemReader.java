package org.cube.converter.model.impl.java;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.cube.converter.model.element.Cube;
import org.cube.converter.model.element.Parent;
import org.cube.converter.util.element.Direction;
import org.cube.converter.util.element.Position2V;
import org.cube.converter.util.element.Position3V;
import org.cube.converter.util.element.UVMap;

import java.util.EnumMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Locale;
import java.util.Set;

final class JavaItemReader {
    final JsonObject properties = new JsonObject();
    final Map<Cube, JsonObject> elements = new IdentityHashMap<>();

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
        source.entrySet().forEach(entry -> {
            if (!entry.getKey().equals("elements") && !entry.getKey().equals("groups")) {
                item.imported.properties.add(entry.getKey(), entry.getValue().deepCopy());
            }
        });
        if (!(source.get("elements") instanceof JsonArray elements)) return item;
        final Set<Integer> grouped = new HashSet<>();
        if (source.get("groups") instanceof JsonArray groups) {
            for (JsonElement value : groups) {
                if (!(value instanceof JsonObject group) || !(group.get("children") instanceof JsonArray children)) continue;
                final Parent parent = new Parent(group.has("name") ? group.get("name").getAsString() : "group",
                        pivot(group), Position3V.zero());
                for (JsonElement child : children) {
                    if (!child.isJsonPrimitive() || !child.getAsJsonPrimitive().isNumber()) continue;
                    final int index = child.getAsInt();
                    if (index >= 0 && index < elements.size() && grouped.add(index)) {
                        add(item, parent, index, elements.get(index).getAsJsonObject());
                    }
                }
                item.getParents().add(parent);
            }
        }
        final Parent root = new Parent("root", Position3V.zero(), Position3V.zero());
        for (int i = 0; i < elements.size(); i++) {
            if (!grouped.contains(i)) add(item, root, i, elements.get(i).getAsJsonObject());
        }
        if (!root.getCubes().isEmpty()) item.getParents().add(root);
        return item;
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
        final JsonObject faces = element.getAsJsonObject("faces");
        for (Direction direction : Direction.values()) {
            final String key = direction.name().toLowerCase(Locale.ROOT);
            if (faces == null || !(faces.get(key) instanceof JsonObject face)) continue;
            final Float[] uv = defaultUv(direction, from, to);
            for (int i = 0; i < 4; i++) {
                if (face.get("uv") instanceof JsonArray explicit) uv[i] = explicit.get(i).getAsFloat();
                uv[i] *= (i % 2 == 0 ? item.getTextureSize().getX() : item.getTextureSize().getY()) / 16F;
            }
            map.getUvMap().put(direction, uv);
            if (face.has("rotation")) map.getUvRotation().put(direction, face.get("rotation").getAsFloat());
        }
        final Cube cube = new Cube(pivot(pose), from.asBedrockPosition(size), size, angles, false, map);
        cube.setParent(parent.getName());
        parent.getCubes().put(index, cube);
        item.imported.elements.put(cube, element.deepCopy());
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
