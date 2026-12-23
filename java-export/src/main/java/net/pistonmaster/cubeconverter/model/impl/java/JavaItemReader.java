package net.pistonmaster.cubeconverter.model.impl.java;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.pistonmaster.cubeconverter.codec.JsonCodec.Preserved;
import net.pistonmaster.cubeconverter.codec.JsonInput;
import net.pistonmaster.cubeconverter.codec.JsonOutput;
import net.pistonmaster.cubeconverter.model.element.Bone;
import net.pistonmaster.cubeconverter.model.element.Cube;
import net.pistonmaster.cubeconverter.util.element.Direction;
import net.pistonmaster.cubeconverter.util.element.UVMap;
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

import static net.pistonmaster.cubeconverter.model.impl.java.JavaItemFormat.*;

final class JavaItemReader {
    JsonObject properties = new JsonObject();
    private record ImportedElement(Preserved<Bounds> bounds, Set<Direction> materials) {}
    private final Map<Cube, ImportedElement> elements = new IdentityHashMap<>();

    private final Map<Cube, Map<Direction, Float[]>> implicitUvs = new IdentityHashMap<>();
    private final Map<Cube, Integer> slots = new IdentityHashMap<>();
    boolean omitEmptyElements;
    boolean omitEmptyGroups;

    private record Child(Bone group, int position) {}
    private final Map<Bone, List<Child>> nested = new IdentityHashMap<>();
    private final Map<Bone, JsonObject> metadata = new IdentityHashMap<>();

    static JavaItemModel read(final JsonObject source) {
        var header = HEADER.decode(source);
        var item = JavaItemModel.withTextures(header.textures(), header.size());
        header.display().forEach(item.display()::add);
        item.imported.omitEmptyElements = !source.has("elements");
        item.imported.omitEmptyGroups = !source.has("groups");
        var input = JsonInput.root(source);
        item.imported.properties = input.raw("display") instanceof JsonObject
                ? input.remainder("elements", "groups", "display") : input.remainder("elements", "groups");
        final JsonArray elements = source.has("elements") ? source.getAsJsonArray("elements") : new JsonArray();
        final Set<Integer> grouped = new HashSet<>();
        for (var group : input.get("groups", GROUPS, List.of()))
            item.imported.attach(item, group, elements, grouped, null);
        final Bone root = new Bone("root", Vec3.zero(), Vec3.zero());
        for (int i = 0; i < elements.size(); i++) {
            if (!grouped.contains(i)) add(item, root, i, elements.get(i).getAsJsonObject());
        }
        if (!root.getCubes().isEmpty()) item.bones().add(root);
        if (item.imported.properties.get("textures") instanceof JsonObject bindings) {
            // Only unmanaged aliases belong to the uneditable source metadata.
            header.textures().keySet().forEach(side -> bindings.remove(side.name()));
            item.materialTextures().keySet().forEach(name -> bindings.remove("material_" + name));
        }
        return item;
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
        var definition = DEFINITION.decode(element, "elements[" + index + "]");
        var saved = definition.bounds();
        var bounds = saved.value();
        var from = bounds.from();
        var to = bounds.to();
        var size = bounds.size();
        var pose = definition.pose();
        final UVMap map = UVMap.fromPerfaceUV(new JsonObject());
        final Map<Direction, Float[]> implicit = new EnumMap<>(Direction.class);
        var textures = item.imported.properties.getAsJsonObject("textures");
        definition.faces().forEach((direction, face) -> {
            if (face == null) return;
            bindMaterial(item, map, direction, textures, face);
            var uv = face.uv() instanceof JsonArray explicit ? item.uvCoordinates.decode(explicit)
                    : pixels(defaultUv(direction, from, to), item.textureSize());
            map.getUvMap().put(direction, uv);
            if (face.uv() == null) implicit.put(direction, uv.clone());
            if (face.rotation() != null) map.getUvRotation().put(direction, face.rotation());
        });
        final Cube cube = new Cube(pose.pivot(), from.asBedrockPosition(size), size, pose.angles(), false, map);
        if (!implicit.isEmpty()) item.imported.implicitUvs.put(cube, implicit);
        cube.setParent(parent.getName());
        parent.getCubes().put(index, cube);
        item.imported.elements.put(cube, new ImportedElement(saved, Set.copyOf(map.getMaterialInstances().keySet())));
    }

    private static void bindMaterial(JavaItemModel item, UVMap map, Direction side, JsonObject textures, Face face) {
        if (textures == null || !(face.texture() instanceof JsonPrimitive texture)) return;
        String alias = texture.getAsString();
        if (!alias.startsWith("#material_") || alias.length() == "#material_".length()) return;
        if (!(textures.get(alias.substring(1)) instanceof JsonPrimitive binding)) return;
        String material = alias.substring("#material_".length());
        item.materialTextures().put(material, binding.getAsString());
        map.getMaterialInstances().put(side, material);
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
