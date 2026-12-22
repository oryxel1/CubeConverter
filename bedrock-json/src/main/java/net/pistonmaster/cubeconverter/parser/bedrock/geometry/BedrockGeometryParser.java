package net.pistonmaster.cubeconverter.parser.bedrock.geometry;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.codec.GeometryCodecs;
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

            final JsonArray array = element.getAsJsonArray();
            for (JsonElement element1 : array) {
                if (!element1.isJsonObject()) {
                    continue;
                }
                JsonObject object = element1.getAsJsonObject();

                final BedrockGeometryModel geometry = getGeometry(object, "minecraft:geometry", "texture_width", "texture_height");
                if (geometry == null) {
                    continue;
                }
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

    private static BedrockGeometryModel getGeometry(JsonObject geometry, String elementName, String textureWidthName, String textureHeightName) {
        JsonObject description = geometry.has("description") ? geometry.getAsJsonObject("description") : geometry;
        String identifier = description.has("identifier") ? description.get("identifier").getAsString() : elementName;

        final int textureWidth = description.has(textureWidthName) && !description.get(textureWidthName).isJsonNull()
                ? description.get(textureWidthName).getAsInt() : DEFAULT_TEXTURE_SIZE;
        final int textureHeight = description.has(textureHeightName) && !description.get(textureHeightName).isJsonNull()
                ? description.get(textureHeightName).getAsInt() : DEFAULT_TEXTURE_SIZE;
        final JsonArray boneElements = geometry.has("bones") ? geometry.getAsJsonArray("bones") : new JsonArray();

        final List<Bone> bones = new ArrayList<>();
        var boneInputs = new JsonInput(boneElements, identifier + ".bones");
        for (int index = 0; index < boneElements.size(); index++) {
            var input = boneInputs.index(index);
            final JsonObject boneObject = input.object();
            final String name = boneObject.get("name").getAsString();

            final Vec3 parentPivot = input.getOrCreate("pivot", GeometryCodecs.VEC3, Vec3::zero);
            final Vec3 boneRotation = boneObject.get("rotation") instanceof JsonArray ? input.get("rotation", GeometryCodecs.VEC3) : Vec3.zero();
            final JsonArray bindPoseRotation = bindPoseRotation(boneObject);

            // parentPivot.setX(-parentPivot.getX());
            // boneRotation.setX(-boneRotation.getX());
            // boneRotation.setY(-boneRotation.getY());

            Bone bone = new Bone(name, parentPivot, boneRotation);
            bone.getGeometry().read(boneObject);

            if (boneObject.has("parent") && !boneObject.get("parent").isJsonNull()) {
                bone.setParent(boneObject.get("parent").getAsString());
            }

            if (!boneObject.has("cubes")) {
                bones.add(bone);
                continue;
            }

            final boolean boneMirror = boneObject.has("mirror") && boneObject.get("mirror").getAsBoolean();
            final float boneInflate = boneObject.has("inflate") ? boneObject.get("inflate").getAsFloat() : 0F;
            int i = 0;
            final JsonArray cubeElements = boneObject.getAsJsonArray("cubes");
            var cubeInputs = input.field("cubes");
            for (int cubeIndex = 0; cubeIndex < cubeElements.size(); cubeIndex++) {
                var cubeInput = cubeInputs.index(cubeIndex);
                JsonObject cubeObject = cubeInput.object();
                final Vec3 position = cubeInput.getOrCreate("origin", GeometryCodecs.VEC3, Vec3::zero);
                final Vec3 size = cubeInput.getOrCreate("size", GeometryCodecs.VEC3, Vec3::zero);
                final boolean bindPose = bindPoseRotation != null && !(cubeObject.get("rotation") instanceof JsonArray);
                final Vec3 rotation = bindPose ? new Vec3(bindPoseRotation) : cubeInput.getOrCreate("rotation", GeometryCodecs.VEC3, Vec3::zero);
                final Vec3 pivot;
                if (bindPose) {
                    pivot = parentPivot.clone();
                } else if (cubeObject.has("rotation") && !cubeObject.has("pivot")) {
                    // A local rotation without an explicit pivot turns around the uninflated cube center.
                    pivot = new Vec3(position.getX() + size.getX() / 2F, position.getY() + size.getY() / 2F,
                            position.getZ() + size.getZ() / 2F);
                } else {
                    pivot = cubeInput.getOrCreate("pivot", GeometryCodecs.VEC3, Vec3::zero);
                }

                final boolean mirror = cubeObject.has("mirror") ? cubeObject.get("mirror").getAsBoolean() : boneMirror;
                Cube cube;
                if (cubeObject.get("uv") instanceof JsonArray) {
                    var uv = cubeInput.get("uv", GeometryCodecs.VEC2);
                    Float[] offset = {uv.getX(), uv.getY()};
                    cube = new Cube(pivot, position, size, rotation, mirror, UVMap.fromBoxUV(size, offset, mirror));
                } else {
                    cube = new Cube(pivot, position, size, rotation, mirror, UVMap.fromPerfaceUV(cubeObject));
                }

                cube.setParent(bone.getName());
                cube.setInflate(cubeObject.has("inflate") ? cubeObject.get("inflate").getAsFloat() : boneInflate);

                bone.getCubes().put(i, cube);
                i++;
            }

            bones.add(bone);
        }

        final BedrockGeometryModel geometryModel = new BedrockGeometryModel(identifier, new Vec2(
                textureWidth > 0 ? textureWidth : DEFAULT_TEXTURE_SIZE, textureHeight > 0 ? textureHeight : DEFAULT_TEXTURE_SIZE));
        for (String field : List.of("visible_bounds_width", "visible_bounds_height", "visible_bounds_offset")) {
            if (description.has(field)) geometryModel.visibleBounds().add(field, description.get(field).deepCopy());
        }
        if (geometry.has("cape")) geometryModel.cape(geometry.get("cape").getAsString());
        geometryModel.bones().addAll(bones);
        return geometryModel;
    }
}
