package net.pistonmaster.cubeconverter.parser.bedrock.controller;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.pistonmaster.cubeconverter.animation.MolangCodecs;
import net.pistonmaster.cubeconverter.codec.JsonCodec;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;
import net.pistonmaster.cubeconverter.data.bedrock.controller.BedrockRenderController;
import net.pistonmaster.cubeconverter.util.GsonUtil;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class BedrockControllerParser {
    public static final JsonCodec<BedrockRenderController.Color> COLOR = MolangCodecs.COLOR;

    public static final JsonDecoder<List<BedrockRenderController>> DEFINITIONS = input -> {
        var result = new ArrayList<BedrockRenderController>();
        for (String identifier : input.object().keySet()) {
            var value = input.field(identifier);
            if (identifier.startsWith("controller.render") && value.value() instanceof JsonObject)
                result.add(controller(identifier, value));
        }
        return List.copyOf(result);
    };

    public static final JsonDecoder<List<BedrockRenderController>> DECODER =
            DEFINITIONS.defaulted("render_controllers", List.of());

    public static List<BedrockRenderController> parse(final String json) {
        return parse(GsonUtil.getGson().fromJson(json.trim(), JsonObject.class));
    }

    public static List<BedrockRenderController> parse(final JsonObject json) {
        return DECODER.decode(json);
    }

    private static BedrockRenderController controller(String identifier, JsonInput input) {
        var object = input.object();
        var controller = BedrockRenderController.builder(identifier);
        controller.textureExpressions(input.get("textures", TEXTURES, List.of()));
        if (input.raw("geometry") instanceof JsonPrimitive geometry) controller.geometryExpression(geometry.getAsString());
        if (input.has("ignore_lighting")) controller.ignoreLighting(input.flag("ignore_lighting"));
        if (input.has("light_color_multiplier")) controller.lightColorMultiplierExpression(input.text("light_color_multiplier"));
        controller.materialAssignments(input.get("materials", MATERIALS, List.of()));
        var arrays = input.objectOrEmpty("arrays");
        return controller.materials(arrays.get("materials", BedrockRenderController.Array.DECODER, List.of()))
                .textures(arrays.get("textures", BedrockRenderController.Array.DECODER, List.of()))
                .geometries(arrays.get("geometries", BedrockRenderController.Array.DECODER, List.of()))
                .uvAnimation(input.raw("uv_anim") instanceof JsonObject ? input.get("uv_anim", UV)
                        : BedrockRenderController.UvAnimation.IDENTITY)
                .partVisibility(partVisibility(object.get("part_visibility")))
                .colors(colors(input))
                .filterLighting(input.get("filter_lighting", FLAG, null))
                .rebuildAnimationMatrices(input.get("rebuild_animation_matrices", FLAG, null))
                .build();
    }

    private static final JsonDecoder<List<String>> TEXTURES = MolangCodecs.EXPRESSION.listWhere(value -> !value.isJsonObject());

    private static final JsonDecoder<List<BedrockRenderController.MaterialAssignment>> MATERIALS = JsonDecoder.flatten(
            MolangCodecs.EXPRESSION.entries(BedrockRenderController.MaterialAssignment::new)
                    .when(JsonElement::isJsonObject, in -> List.of()));

    private static final JsonDecoder<List<BedrockRenderController.BoneVisibility>> VISIBILITY = JsonDecoder.flatten(
            MolangCodecs.EXPRESSION.entries(JsonElement::isJsonPrimitive, BedrockRenderController.BoneVisibility::new)
                    .when(JsonElement::isJsonObject, in -> List.of()));

    private static final JsonDecoder<Boolean> FLAG = in -> in.value().isJsonPrimitive() ? in.value().getAsBoolean() : null;

    private static Map<String, BedrockRenderController.Color> colors(JsonInput controller) {
        final Map<String, BedrockRenderController.Color> colors = new LinkedHashMap<>();
        for (String key : List.of("color", "overlay_color", "is_hurt_color", "on_fire_color", "hurt_color")) {
            if (controller.raw(key) instanceof JsonObject) colors.put(key, controller.get(key, COLOR));
        }
        return colors;
    }

    /** Parses ordered visibility declarations without selecting a renderer or variable scope. */
    public static List<BedrockRenderController.BoneVisibility> partVisibility(final JsonElement element) {
        return element != null && element.isJsonArray() ? VISIBILITY.decode(element) : List.of();
    }

    private static final JsonDecoder<BedrockRenderController.UvAnimation> UV = JsonDecoder.recordOf(
            MolangCodecs.vec2("0").defaulted("offset", new MolangCodecs.Pair("0", "0")),
            MolangCodecs.vec2("1").defaulted("scale", new MolangCodecs.Pair("1", "1")),
            (offset, scale) -> new BedrockRenderController.UvAnimation(offset.u(), offset.v(), scale.u(), scale.v()));

    /** The visibility compiler only needs these fields. Unrelated material errors must not block it. */
    public record Visibility(String geometry, List<BedrockRenderController.Array> arrays,
                             List<BedrockRenderController.BoneVisibility> rules) {}

    private static final JsonDecoder<List<BedrockRenderController.BoneVisibility>> RULES = JsonDecoder.flatten(
            MolangCodecs.CONDITION.entries(BedrockRenderController.BoneVisibility::new));

    public static final JsonDecoder<Visibility> VISIBILITY_FIELDS = JsonDecoder.recordOf(
            MolangCodecs.CONDITION.optional("geometry"),
            in -> in.raw("arrays") instanceof JsonObject
                    ? in.field("arrays").get("geometries", BedrockRenderController.Array.DECODER, List.of()) : List.of(),
            RULES.defaulted("part_visibility", List.of()), Visibility::new);
}
