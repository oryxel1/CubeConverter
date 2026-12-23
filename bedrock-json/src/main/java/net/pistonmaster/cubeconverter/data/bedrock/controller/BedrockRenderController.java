package net.pistonmaster.cubeconverter.data.bedrock.controller;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import lombok.Builder;
import lombok.Singular;
import net.pistonmaster.cubeconverter.animation.MolangCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.render.SurfaceRules;

import java.util.List;
import java.util.Map;
import java.util.Objects;

@Builder(builderMethodName = "")
public record BedrockRenderController(String identifier,
                                      @Singular("materialAssignment") List<MaterialAssignment> materialAssignments,
                                      String geometryExpression,
                                      @Singular("texture") List<String> textureExpressions,
                                      @Singular("materialArray") List<Array> materials,
                                      @Singular("textureArray") List<Array> textures,
                                      @Singular("geometryArray") List<Array> geometries,
                                      boolean ignoreLighting, String lightColorMultiplierExpression, UvAnimation uvAnimation,
                                      @Singular("visibility") List<BoneVisibility> partVisibility,
                                      @Singular("color") Map<String, Color> colors,
                                      Boolean filterLighting, Boolean rebuildAnimationMatrices) {
    public static BedrockRenderControllerBuilder builder(String identifier) {
        return new BedrockRenderControllerBuilder().identifier(Objects.requireNonNull(identifier));
    }

    public static class BedrockRenderControllerBuilder {
        private String geometryExpression = "";
        private String lightColorMultiplierExpression = "1.0";
        private UvAnimation uvAnimation = UvAnimation.IDENTITY;

        public BedrockRenderControllerBuilder material(String pattern, String expression) {
            return materialAssignment(new MaterialAssignment(pattern, expression));
        }
    }

    /** Unset channels stay absent so the renderer can inherit the current tint. */
    public record Color(String red, String green, String blue, String alpha) {
        /** Base surface color before any host damage tint. Long channel names take priority. */
        public static Color surface(JsonObject color) {
            return new Color(channel(color, "red", "r"), channel(color, "green", "g"),
                    channel(color, "blue", "b"), channel(color, "alpha", "a"));
        }

        private static String channel(JsonObject color, String name, String alias) {
            var value = color.get(color.has(name) ? name : alias);
            if (value == null) return "1";
            if (!value.isJsonPrimitive()) throw new IllegalArgumentException("Invalid controller color." + name);
            String expression = value.getAsString();
            return "this".equals(expression) ? "1" : expression;
        }
    }

    public BedrockRenderController {
        textureExpressions = List.copyOf(textureExpressions);
        materials = List.copyOf(materials);
        textures = List.copyOf(textures);
        geometries = List.copyOf(geometries);
        materialAssignments = List.copyOf(materialAssignments);
        partVisibility = List.copyOf(partVisibility);
        colors = Map.copyOf(colors);
    }

    public record MaterialAssignment(String pattern, String expression) {
    }

    public record BoneVisibility(String pattern, String expression) implements SurfaceRules.Rule {
    }

    public record UvAnimation(String offsetU, String offsetV, String scaleU, String scaleV) implements SurfaceRules.Uv {
        public static final UvAnimation IDENTITY = new UvAnimation("0", "0", "1", "1");
    }

    public record Array(String name, List<String> values) {
        public Array {
            values = List.copyOf(values);
        }

        public static final JsonDecoder<List<Array>> DECODER = MolangCodecs.SEQUENCE
                .entries(JsonElement::isJsonArray, Array::new);

        public static List<Array> parse(JsonObject object) {
            return object == null ? List.of() : DECODER.decode(object);
        }
    }
}
