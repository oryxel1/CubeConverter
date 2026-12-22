package net.pistonmaster.cubeconverter.demo;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.pistonmaster.cubeconverter.converter.BlockExporter;
import net.pistonmaster.cubeconverter.data.bedrock.BedrockEntityOptions;
import net.pistonmaster.cubeconverter.model.element.BoneGeometry;
import net.pistonmaster.cubeconverter.model.element.GeometryBounds;
import net.pistonmaster.cubeconverter.resource.ActorMaterials;
import net.pistonmaster.cubeconverter.util.element.Vec2;
import net.pistonmaster.cubeconverter.util.element.Vec3;
import net.pistonmaster.cubeconverter.util.minecraft.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Map;

/** The studio's wire format. Keep member names stable even when TeaVM minifies Java fields. */
final class ViewerJson {
    private ViewerJson() {}

    static String write(Object value) {
        return tree(value).toString();
    }

    private static JsonObject object(Object... fields) {
        var result = new JsonObject();
        for (int i = 0; i < fields.length; i += 2) {
            if (fields[i + 1] != null) result.add((String) fields[i], tree(fields[i + 1]));
        }
        return result;
    }

    static JsonElement tree(Object value) {
        if (value == null) return JsonNull.INSTANCE;
        if (value instanceof JsonElement json) return json;
        if (value instanceof String text) return new JsonPrimitive(text);
        if (value instanceof Boolean flag) return new JsonPrimitive(flag);
        if (value instanceof Number number) return new JsonPrimitive(number);
        if (value instanceof Map<?, ?> map) {
            var result = new JsonObject();
            map.forEach((key, item) -> {
                if (item != null) result.add(key.toString(), tree(item));
            });
            return result;
        }
        if (value instanceof Iterable<?> items) {
            var result = new JsonArray();
            for (var item : items) result.add(tree(item));
            return result;
        }
        if (value instanceof Object[] items) {
            var result = new JsonArray(items.length);
            for (var item : items) result.add(tree(item));
            return result;
        }
        if (value instanceof Vec2 v) return object("x", v.getX(), "y", v.getY());
        if (value instanceof Vec3 v) return object("x", v.getX(), "y", v.getY(), "z", v.getZ());
        if (value instanceof Vector3f v) return object("x", v.x(), "y", v.y(), "z", v.z());
        if (value instanceof Quaternionf v) return object("x", v.x(), "y", v.y(), "z", v.z(), "w", v.w());
        if (value instanceof Transformation v) return object("translation", v.translation(), "left", v.left(),
                "scale", v.scale(), "right", v.right());
        if (value instanceof GeometryBounds v) return object("minX", v.minX(), "minY", v.minY(), "minZ", v.minZ(),
                "maxX", v.maxX(), "maxY", v.maxY(), "maxZ", v.maxZ());
        if (value instanceof BoneGeometry.Vertex v) return object("position", v.position(), "normal", v.normal(),
                "u", v.u(), "v", v.v());
        if (value instanceof Viewer.Scene v) return object("name", v.name(), "size", v.size(), "bounds", v.bounds(),
                "display", v.display(), "bones", v.bones());
        if (value instanceof Viewer.SceneBone v) return object("name", v.name(), "parent", v.parent(),
                "pivot", v.pivot(), "bounds", v.bounds(), "boxes", v.boxes(), "polygons", v.polygons());
        if (value instanceof Viewer.Box v) return object("position", v.position(), "size", v.size(),
                "pivot", v.pivot(), "rotation", v.rotation(), "inflate", v.inflate(), "faces", v.faces(),
                "turns", v.turns(), "boxUv", v.boxUv(), "instances", v.instances());
        if (value instanceof ActorMaterials.Effective v) return object("vertexShader", v.vertexShader(),
                "fragmentShader", v.fragmentShader(), "depthFunction", v.depthFunction(), "defines", v.defines(),
                "states", v.states(), "blendSource", v.blendSource(), "blendDestination", v.blendDestination(),
                "verifiedFields", v.verifiedFields());
        if (value instanceof BedrockEntityOptions v) return object("itemBindings", v.itemBindings(),
                "soundEffects", v.soundEffects(), "particleEffects", v.particleEffects(),
                "particleEmitters", v.particleEmitters(), "enableAttachables", v.enableAttachables(),
                "hideArmor", v.hideArmor(), "heldItemIgnoresLighting", v.heldItemIgnoresLighting(),
                "queryableGeometry", v.queryableGeometry(), "minEngineVersion", v.minEngineVersion(),
                "spawnEgg", v.spawnEgg(), "heldItemScale", v.heldItemScale());
        if (value instanceof BedrockEntityOptions.SpawnEgg v) return object("baseColor", v.baseColor(),
                "overlayColor", v.overlayColor(), "texture", v.texture(), "textureIndex", v.textureIndex());
        if (value instanceof BlockExporter.Source v) return object("bone", v.bone(), "cube", v.cube(),
                "materials", v.materials());
        throw new IllegalArgumentException("Unsupported studio value: " + value.getClass().getName());
    }
}
