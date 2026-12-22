package org.cube.converter.data.bedrock.controller;


import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.cube.converter.render.SurfaceRules;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;

import static org.cube.converter.util.GsonUtil.*;

public record BedrockRenderController(String identifier, List<MaterialAssignment> materialAssignments,
                                      String geometryExpression, List<String> textureExpressions,
                                      List<Array> materials, List<Array> textures, List<Array> geometries,
                                      boolean ignoreLighting, String lightColorMultiplierExpression, UvAnimation uvAnimation,
                                      List<BoneVisibility> partVisibility, Map<String, Color> colors,
                                      Boolean filterLighting, Boolean rebuildAnimationMatrices) {
    public BedrockRenderController(String identifier, List<MaterialAssignment> materialAssignments,
                                      String geometryExpression, List<String> textureExpressions,
                                      List<Array> materials, List<Array> textures, List<Array> geometries,
                                      boolean ignoreLighting, String lightColorMultiplierExpression, UvAnimation uvAnimation,
                                      List<BoneVisibility> partVisibility, Map<String, Color> colors) {
        this(identifier, materialAssignments, geometryExpression, textureExpressions, materials, textures, geometries,
                ignoreLighting, lightColorMultiplierExpression, uvAnimation, partVisibility, colors, null, null);
    }

    public BedrockRenderController(String identifier, List<MaterialAssignment> materialAssignments,
                                      String geometryExpression, List<String> textureExpressions,
                                      List<Array> materials, List<Array> textures, List<Array> geometries,
                                      boolean ignoreLighting, String lightColorMultiplierExpression, UvAnimation uvAnimation,
                                      List<BoneVisibility> partVisibility) {
        this(identifier, materialAssignments, geometryExpression, textureExpressions, materials, textures, geometries,
                ignoreLighting, lightColorMultiplierExpression, uvAnimation, partVisibility, Map.of());
    }

    /** Unset channels stay absent so the renderer can inherit the current tint. */
    public record Color(String red, String green, String blue, String alpha) {
    }

    public BedrockRenderController {
        materialAssignments = List.copyOf(materialAssignments);
        partVisibility = List.copyOf(partVisibility);
        colors = Map.copyOf(colors);
    }

    public BedrockRenderController(String identifier, List<MaterialAssignment> materialAssignments,
                                   String geometryExpression, List<String> textureExpressions,
                                   List<Array> materials, List<Array> textures, List<Array> geometries,
                                   boolean ignoreLighting, String lightColorMultiplierExpression, UvAnimation uvAnimation) {
        this(identifier, materialAssignments, geometryExpression, textureExpressions, materials, textures, geometries,
            ignoreLighting, lightColorMultiplierExpression, uvAnimation, List.of());
    }

    public BedrockRenderController(String identifier, List<MaterialAssignment> materialAssignments,
                                   String geometryExpression, List<String> textureExpressions,
                                   List<Array> materials, List<Array> textures, List<Array> geometries) {
        this(identifier, materialAssignments, geometryExpression, textureExpressions, materials, textures, geometries,
            false, "1.0", UvAnimation.IDENTITY, List.of());
    }

    /**
     * @deprecated Use ordered {@link MaterialAssignment} declarations to retain repeated patterns.
     */
    @Deprecated
    public BedrockRenderController(String identifier, Map<String, String> materialsMap,
                                   String geometryExpression, List<String> textureExpressions,
                                   List<Array> materials, List<Array> textures, List<Array> geometries) {
        this(identifier, materialsMap.entrySet().stream()
                .map(entry -> new MaterialAssignment(entry.getKey(), entry.getValue())).toList(),
            geometryExpression, textureExpressions, materials, textures, geometries);
    }

    /**
     * @deprecated Use {@link #materialAssignments()} to retain repeated patterns and their order.
     */
    @Deprecated
    public Map<String, String> materialsMap() {
        final Map<String, String> materials = new LinkedHashMap<>();
        for (final MaterialAssignment assignment : materialAssignments) {
            materials.put(assignment.pattern(), assignment.expression());
        }
        return Collections.unmodifiableMap(materials);
    }

    public record MaterialAssignment(String pattern, String expression) {
    }

    public record BoneVisibility(String pattern, String expression) implements SurfaceRules.Rule {
    }

    public record UvAnimation(String offsetU, String offsetV, String scaleU, String scaleV) implements SurfaceRules.Uv {
        public static final UvAnimation IDENTITY = new UvAnimation("0", "0", "1", "1");
    }

    public record Array(String name, List<String> values) {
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

            return list;
        }
    }
}
