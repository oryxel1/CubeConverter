package net.pistonmaster.cubeconverter.parser.bedrock.controller;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.pistonmaster.cubeconverter.codec.JsonCodec;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;
import net.pistonmaster.cubeconverter.data.bedrock.controller.BedrockRenderController;
import net.pistonmaster.cubeconverter.util.GsonUtil;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static net.pistonmaster.cubeconverter.codec.JsonField.field;

public class BedrockControllerParser {
    private static final JsonCodec<String> CHANNEL = JsonCodec.of(
            (out, text) -> out.write(new JsonPrimitive(text)),
            in -> in.value() instanceof JsonPrimitive channel ? channel.getAsString() : null);

    public static final JsonCodec<BedrockRenderController.Color> COLOR = JsonCodec.object(
            field("r", CHANNEL, BedrockRenderController.Color::red).optional(),
            field("g", CHANNEL, BedrockRenderController.Color::green).optional(),
            field("b", CHANNEL, BedrockRenderController.Color::blue).optional(),
            field("a", CHANNEL, BedrockRenderController.Color::alpha).optional(),
            BedrockRenderController.Color::new);

    public static final JsonDecoder<List<BedrockRenderController>> DECODER = JsonDecoder.of(input -> {
        if (!input.object().has("render_controllers")) return List.of();
        var controllers = input.field("render_controllers");
        var result = new ArrayList<BedrockRenderController>();
        for (String identifier : controllers.object().keySet()) {
            var value = controllers.field(identifier);
            if (identifier.startsWith("controller.render") && value.value() instanceof JsonObject)
                result.add(controller(identifier, value));
        }
        return List.copyOf(result);
    });

    public static List<BedrockRenderController> parse(final String json) {
        return parse(GsonUtil.getGson().fromJson(json.trim(), JsonObject.class));
    }

    public static List<BedrockRenderController> parse(final JsonObject json) {
        return DECODER.decode(json);
    }

    private static BedrockRenderController controller(String identifier, JsonInput input) {
        var object = input.object();
        var controller = BedrockRenderController.builder(identifier);
        if (object.has("textures")) controller.textureExpressions(GsonUtil.arrayToList(object.getAsJsonArray("textures")));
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
        return controller.materials(arrayBindings(arrays, "materials"))
                .textures(arrayBindings(arrays, "textures"))
                .geometries(arrayBindings(arrays, "geometries"))
                .uvAnimation(uvAnimation(object.get("uv_anim")))
                .partVisibility(partVisibility(object.get("part_visibility")))
                .colors(colors(object))
                .filterLighting(flag(object, "filter_lighting"))
                .rebuildAnimationMatrices(flag(object, "rebuild_animation_matrices"))
                .build();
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
                colors.put(key, COLOR.decode(color, key));
            }
        }
        return colors;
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
}
