package net.pistonmaster.cubeconverter.parser.bedrock.controller;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.pistonmaster.cubeconverter.codec.JsonCodec;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;
import net.pistonmaster.cubeconverter.data.bedrock.controller.BedrockRenderController;
import net.pistonmaster.cubeconverter.util.GsonUtil;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;


public class BedrockControllerParser {
    private static final JsonCodec<String> CHANNEL = JsonCodec.of(
            (out, text) -> out.write(new JsonPrimitive(text)),
            in -> in.value() instanceof JsonPrimitive channel ? channel.getAsString() : null);

    public static final JsonCodec<BedrockRenderController.Color> COLOR = JsonCodec.object(
            CHANNEL.optionalFieldOf("r", BedrockRenderController.Color::red),
            CHANNEL.optionalFieldOf("g", BedrockRenderController.Color::green),
            CHANNEL.optionalFieldOf("b", BedrockRenderController.Color::blue),
            CHANNEL.optionalFieldOf("a", BedrockRenderController.Color::alpha),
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
        if (input.has("textures")) controller.textureExpressions(input.get("textures", in -> GsonUtil.arrayToList(in.array())));
        if (input.raw("geometry") instanceof JsonPrimitive geometry) controller.geometryExpression(geometry.getAsString());
        if (input.has("ignore_lighting")) controller.ignoreLighting(input.flag("ignore_lighting"));
        if (input.has("light_color_multiplier")) controller.lightColorMultiplierExpression(input.text("light_color_multiplier"));
        controller.materialAssignments(input.get("materials", MATERIALS, List.of()));
        var arrays = input.objectOrEmpty("arrays");
        return controller.materials(arrays.get("materials", BedrockRenderController.Array.DECODER, List.of()))
                .textures(arrays.get("textures", BedrockRenderController.Array.DECODER, List.of()))
                .geometries(arrays.get("geometries", BedrockRenderController.Array.DECODER, List.of()))
                .uvAnimation(uvAnimation(object.get("uv_anim")))
                .partVisibility(partVisibility(object.get("part_visibility")))
                .colors(colors(object))
                .filterLighting(flag(object, "filter_lighting"))
                .rebuildAnimationMatrices(flag(object, "rebuild_animation_matrices"))
                .build();
    }

    private static final JsonDecoder<List<BedrockRenderController.MaterialAssignment>> MATERIALS = JsonDecoder.flatten(
            JsonCodecs.TEXT.entries(BedrockRenderController.MaterialAssignment::new)
                    .when(JsonElement::isJsonObject, in -> List.of()));

    private static final JsonDecoder<List<BedrockRenderController.BoneVisibility>> VISIBILITY = JsonDecoder.flatten(
            JsonCodecs.TEXT.entries(JsonElement::isJsonPrimitive, BedrockRenderController.BoneVisibility::new)
                    .when(JsonElement::isJsonObject, in -> List.of()));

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
        return element != null && element.isJsonArray() ? VISIBILITY.decode(element) : List.of();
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
