package net.pistonmaster.cubeconverter.parser.bedrock.geometry;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.codec.GeometryCodecs;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;
import net.pistonmaster.cubeconverter.model.element.Bone;
import net.pistonmaster.cubeconverter.model.element.Cube;
import net.pistonmaster.cubeconverter.model.element.ItemDisplayTransform;
import net.pistonmaster.cubeconverter.model.impl.bedrock.BedrockGeometryModel;
import net.pistonmaster.cubeconverter.util.GsonUtil;
import net.pistonmaster.cubeconverter.util.element.UVMap;
import net.pistonmaster.cubeconverter.util.element.Vec2;
import net.pistonmaster.cubeconverter.util.element.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

public class BedrockGeometryParser {
    private static final int DEFAULT_TEXTURE_SIZE = 64;

    public static List<BedrockGeometryModel> parse(String json) {
        return parse(GsonUtil.getGson().fromJson(json.trim(), JsonObject.class));
    }

    public static List<BedrockGeometryModel> parse(JsonObject json) {
        return parse(json, name -> null);
    }

    /**
     * The lookup supplies parent documents from other files in a pack. Skip unresolved legacy
     * chains when siblings are available. An entirely unresolved document still fails.
     */
    public static List<BedrockGeometryModel> parse(JsonObject json, Function<String, JsonObject> lookup) {
        final List<BedrockGeometryModel> geometries = new ArrayList<>();

        if (json.has("minecraft:geometry")) {
            final JsonElement element = json.get("minecraft:geometry");
            if (!element.isJsonArray()) {
                return null;
            }

            for (JsonElement model : element.getAsJsonArray()) {
                if (!(model instanceof JsonObject object)) continue;
                var geometry = getGeometry(object, "minecraft:geometry", "texture_width", "texture_height");
                if (object.get("item_display_transforms") instanceof JsonObject transforms) {
                    for (var entry : transforms.entrySet()) {
                        if (entry.getValue() instanceof JsonObject fields) {
                            geometry.itemDisplayTransforms().put(entry.getKey(), ItemDisplayTransform.parse(fields));
                        }
                    }
                }
                geometries.add(geometry);
            }
        }

        new LegacyGeometry(json, lookup).resolve(!geometries.isEmpty()).forEach((name, model) ->
                geometries.add(getGeometry(model, name, "texturewidth", "textureheight")));

        return geometries;
    }

    // Older geometry (format 1.8.0) stores some bone orientations only as bind_pose_rotation. Bedrock
    // applies it to the bone's own cubes about the bone pivot, and child bones keep their authored
    // model-space orientation. Native animations place it beneath their channels: the v1.8 llama body
    // sets bind_pose_rotation [90, 0, 0] and its setup animation resets the body with "-this", while
    // the v1.0 body without a bind pose uses "90 - this". The llama legs are children of that body and
    // hang straight down, so the bind pose must not rotate them. Without the bind pose, the villager
    // and zombie villager hat brims stand upright. Format 1.8.0 has no cube rotation, so a bind pose
    // only meets unrotated cubes; a cube's own rotation keeps precedence.
    private static JsonArray bindPoseRotation(final JsonObject bone) {
        if (bone.get("rotation") instanceof JsonArray) {
            return null;
        }
        return bone.get("bind_pose_rotation") instanceof JsonArray rotation ? rotation : null;
    }

    private static final JsonDecoder<Integer> TEXTURE_SIZE = in -> {
        int size = in.value().isJsonNull() ? 0 : in.value().getAsInt();
        return size > 0 ? size : DEFAULT_TEXTURE_SIZE;
    };

    private static BedrockGeometryModel getGeometry(JsonObject geometry, String name, String width, String height) {
        var root = JsonInput.root(geometry);
        var description = root.has("description") ? root.field("description") : root;
        String id = description.get("identifier", JsonCodecs.TEXT, name);
        var model = new BedrockGeometryModel(id, new Vec2(description.get(width, TEXTURE_SIZE, DEFAULT_TEXTURE_SIZE),
                description.get(height, TEXTURE_SIZE, DEFAULT_TEXTURE_SIZE)));
        for (String field : List.of("visible_bounds_width", "visible_bounds_height", "visible_bounds_offset")) {
            if (description.has(field)) model.visibleBounds().add(field, description.raw(field).deepCopy());
        }
        if (root.has("cape")) model.cape(root.text("cape"));
        model.bones().addAll(new JsonInput(geometry, id).list("bones", BONE));
        return model;
    }

    private static final JsonDecoder<Bone> BONE = in -> {
        var pivot = vector(in, "pivot");
        var rotation = in.raw("rotation") instanceof JsonArray ? vector(in, "rotation") : Vec3.zero();
        var bone = new Bone(in.get("name", JsonCodecs.TEXT), pivot, rotation);
        bone.getGeometry().read(in.object());
        if (in.has("parent") && !in.raw("parent").isJsonNull()) bone.setParent(in.text("parent"));
        if (in.has("cubes")) {
            var defaults = new CubeDefaults(bone, bindPoseRotation(in.object()), in.flag("mirror"),
                    in.get("inflate", v -> v.value().getAsFloat(), 0F));
            for (var cube : in.list("cubes", defaults)) bone.getCubes().put(bone.getCubes().size(), cube);
        }
        return bone;
    };

    private static Vec3 vector(JsonInput in, String key) {
        return in.getOrCreate(key, GeometryCodecs.VEC3, Vec3::zero);
    }

    private record CubeDefaults(Bone bone, JsonArray bindPose, boolean mirror, float inflate) implements JsonDecoder<Cube> {
        @Override
        public Cube decode(JsonInput in) {
            var position = vector(in, "origin");
            var size = vector(in, "size");
            boolean bound = bindPose != null && !(in.raw("rotation") instanceof JsonArray);
            var rotation = bound ? new Vec3(bindPose) : vector(in, "rotation");
            // A local rotation without an explicit pivot turns around the uninflated cube center.
            Vec3 pivot;
            if (bound) pivot = bone.getPivot().clone();
            else if (in.has("rotation") && !in.has("pivot")) {
                pivot = new Vec3(position.getX() + size.getX() / 2F, position.getY() + size.getY() / 2F,
                        position.getZ() + size.getZ() / 2F);
            } else pivot = vector(in, "pivot");
            boolean mirrored = in.has("mirror") ? in.flag("mirror") : mirror;
            UVMap map;
            if (in.raw("uv") instanceof JsonArray) {
                var uv = in.get("uv", GeometryCodecs.VEC2);
                map = UVMap.fromBoxUV(size, new Float[]{uv.getX(), uv.getY()}, mirrored);
            } else map = UVMap.fromPerfaceUV(in.object());
            var cube = new Cube(pivot, position, size, rotation, mirrored, map);
            cube.setParent(bone.getName());
            cube.setInflate(in.get("inflate", v -> v.value().getAsFloat(), inflate));
            return cube;
        }
    }
}
