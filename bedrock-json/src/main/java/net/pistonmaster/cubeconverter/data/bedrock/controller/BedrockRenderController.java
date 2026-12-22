package net.pistonmaster.cubeconverter.data.bedrock.controller;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import lombok.Builder;
import lombok.Singular;
import net.pistonmaster.cubeconverter.render.SurfaceRules;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static net.pistonmaster.cubeconverter.util.GsonUtil.*;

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

        public static List<Array> parse(final JsonObject object) {
            if (object == null) {
                return List.of();
            }

            final List<Array> list = new ArrayList<>();
            for (final String arrayKey : object.keySet()) {
                final JsonElement element = object.get(arrayKey);
                if (!element.isJsonArray()) {
                    continue;
                }

                list.add(new BedrockRenderController.Array(arrayKey, arrayToList(element.getAsJsonArray())));
            }

            return List.copyOf(list);
        }
    }
}
