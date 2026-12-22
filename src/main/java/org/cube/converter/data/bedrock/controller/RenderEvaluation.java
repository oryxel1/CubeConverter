package org.cube.converter.data.bedrock.controller;

import org.cube.converter.animation.Molang;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Evaluate resource names and numeric rules in the host's current actor scope. */
public final class RenderEvaluation {
    private RenderEvaluation() {}

    @FunctionalInterface
    public interface Names<E extends Exception> {
        String evaluate(String source) throws E;
    }

    public record Selection(String geometry, Map<String, String> materials) {}
    public record Visibility(String pattern, boolean visible) {}
    public record Surface(Selection selection, List<String> textures, List<Visibility> visibility,
                          float offsetU, float offsetV, float scaleU, float scaleV, float light) {}

    public static <E extends Exception> Selection select(BedrockRenderController controller, Names<E> names,
                                                         Consumer<Map<String, String[]>> bind) throws E {
        var arrays = new LinkedHashMap<String, String[]>();
        for (var group : List.of(controller.geometries(), controller.textures(), controller.materials())) {
            for (var array : group) {
                var values = new String[array.values().size()];
                for (int i = 0; i < values.length; i++) values[i] = names.evaluate(array.values().get(i));
                var key = array.name();
                arrays.put(key.regionMatches(true, 0, "array.", 0, 6) ? key.substring(6) : key, values);
            }
        }
        bind.accept(arrays);
        String geometry = names.evaluate(controller.geometryExpression());
        var materials = new LinkedHashMap<String, String>();
        for (var assignment : controller.materialAssignments()) {
            materials.remove(assignment.pattern());
            materials.put(assignment.pattern(), names.evaluate(assignment.expression()));
        }
        return new Selection(geometry, Collections.unmodifiableMap(materials));
    }

    public static <E extends Exception> List<String> textures(BedrockRenderController controller, Names<E> names) throws E {
        var result = new ArrayList<String>();
        for (var expression : controller.textureExpressions()) result.add(names.evaluate(expression));
        return List.copyOf(result);
    }

    public static <E extends Exception> Surface evaluate(BedrockRenderController controller, Names<E> names,
            Consumer<Map<String, String[]>> bind, Molang.Numbers<E> numbers) throws E {
        var selection = select(controller, names, bind);
        var uv = controller.uvAnimation();
        float u = numbers.evaluate(uv.offsetU()), v = numbers.evaluate(uv.offsetV());
        float width = numbers.evaluate(uv.scaleU()), height = numbers.evaluate(uv.scaleV());
        var rules = new ArrayList<Visibility>();
        for (var rule : controller.partVisibility())
            rules.add(new Visibility(rule.pattern(), numbers.evaluate(rule.expression()) != 0));
        float light = numbers.evaluate(controller.lightColorMultiplierExpression());
        return new Surface(selection, textures(controller, names), List.copyOf(rules), u, v, width, height, light);
    }
}
