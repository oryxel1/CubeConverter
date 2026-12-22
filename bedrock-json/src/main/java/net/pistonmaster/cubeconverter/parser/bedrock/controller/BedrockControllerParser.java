package net.pistonmaster.cubeconverter.parser.bedrock.controller;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.data.bedrock.controller.BedrockRenderController;
import net.pistonmaster.cubeconverter.util.GsonUtil;

import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;


public class BedrockControllerParser {
    public static List<BedrockRenderController> parse(final String json) {
        return parse(GsonUtil.getGson().fromJson(json.trim(), JsonObject.class));
    }

    public static List<BedrockRenderController> parse(final JsonObject json) {
        if (!json.has("render_controllers")) {
            return List.of();
        }

        final List<BedrockRenderController> list = new ArrayList<>();
        final JsonObject controllers = json.getAsJsonObject("render_controllers");
        for (final String identifier : controllers.keySet()) {
            if (!controllers.get(identifier).isJsonObject() || !identifier.startsWith("controller.render")) {
                continue;
            }

            final JsonObject object = controllers.getAsJsonObject(identifier);

            var controller = BedrockRenderController.builder(identifier);
            if (object.has("textures")) controller.textureExpressions(arrayToList(object.getAsJsonArray("textures")));
            if (object.has("geometry") && object.get("geometry").isJsonPrimitive())
                controller.geometryExpression(object.get("geometry").getAsString());

            if (object.has("materials")) {
                for (final JsonElement element : object.getAsJsonArray("materials")) {
                    if (!element.isJsonObject()) continue;
                    for (final var entry : element.getAsJsonObject().entrySet())
                        controller.material(entry.getKey(), entry.getValue().getAsString());
                }
            }

            if (object.has("ignore_lighting")) controller.ignoreLighting(object.get("ignore_lighting").getAsBoolean());
            if (object.has("light_color_multiplier"))
                controller.lightColorMultiplierExpression(object.get("light_color_multiplier").getAsString());
            final JsonObject arrays = object.getAsJsonObject("arrays");
            list.add(controller.materials(arrayBindings(arrays, "materials"))
                    .textures(arrayBindings(arrays, "textures"))
                    .geometries(arrayBindings(arrays, "geometries"))
                    .uvAnimation(uvAnimation(object.get("uv_anim")))
                    .partVisibility(partVisibility(object.get("part_visibility")))
                    .colors(colors(object))
                    .filterLighting(flag(object, "filter_lighting"))
                    .rebuildAnimationMatrices(flag(object, "rebuild_animation_matrices"))
                    .build());
        }

        return List.copyOf(list);
    }

    private static List<BedrockRenderController.Array> arrayBindings(JsonObject arrays, String key) {
        return arrays == null ? List.of() : BedrockRenderController.Array.parse(arrays.getAsJsonObject(key));
    }

    private static Boolean flag(JsonObject object, String key) {
        return object.has(key) && object.get(key).isJsonPrimitive() ? object.get(key).getAsBoolean() : null;
    }

    private static Map<String, BedrockRenderController.Color> colors(final JsonObject controller) {
        final Map<String, BedrockRenderController.Color> colors = new LinkedHashMap<>();
        for (String key : List.of("color", "overlay_color", "is_hurt_color", "on_fire_color", "hurt_color")) {
            if (controller.get(key) instanceof JsonObject color) {
                colors.put(key, new BedrockRenderController.Color(channel(color, "r"), channel(color, "g"),
                        channel(color, "b"), channel(color, "a")));
            }
        }
        return colors;
    }

    private static String channel(final JsonObject color, final String key) {
        final JsonElement channel = color.get(key);
        return channel != null && channel.isJsonPrimitive() ? channel.getAsString() : null;
    }

    /** Parses ordered visibility declarations without selecting a renderer or variable scope. */
    public static List<BedrockRenderController.BoneVisibility> partVisibility(final JsonElement element) {
        if (element == null || !element.isJsonArray()) {
            return List.of();
        }
        final List<BedrockRenderController.BoneVisibility> rules = new ArrayList<>();
        for (final JsonElement rule : element.getAsJsonArray()) {
            if (!rule.isJsonObject()) {
                continue;
            }
            for (final var entry : rule.getAsJsonObject().entrySet()) {
                if (entry.getValue().isJsonPrimitive()) {
                    rules.add(new BedrockRenderController.BoneVisibility(entry.getKey(), entry.getValue().getAsString()));
                }
            }
        }
        return List.copyOf(rules);
    }

    private static BedrockRenderController.UvAnimation uvAnimation(final JsonElement element) {
        if (element == null || !element.isJsonObject()) {
            return BedrockRenderController.UvAnimation.IDENTITY;
        }
        final JsonObject fields = element.getAsJsonObject();
        return new BedrockRenderController.UvAnimation(
            uvComponent(fields.get("offset"), 0, "0"), uvComponent(fields.get("offset"), 1, "0"),
            uvComponent(fields.get("scale"), 0, "1"), uvComponent(fields.get("scale"), 1, "1"));
    }

    private static String uvComponent(final JsonElement element, final int axis, final String fallback) {
        if (element == null || !element.isJsonArray() || element.getAsJsonArray().size() != 2) {
            return fallback;
        }
        final JsonElement component = element.getAsJsonArray().get(axis);
        if (!component.isJsonPrimitive()) {
            return fallback;
        }
        final var value = component.getAsJsonPrimitive();
        return value.isString() || value.isNumber() ? value.getAsString() : fallback;
    }

    private static List<String> arrayToList(JsonArray array) {
        List<String> list = new ArrayList<>();

        for (JsonElement element : array) {
            list.add(element.getAsString());
        }

        return List.copyOf(list);
    }
}
