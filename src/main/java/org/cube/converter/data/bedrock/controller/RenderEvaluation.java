package org.cube.converter.data.bedrock.controller;

import org.cube.converter.animation.Molang;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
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
        var definitions = new LinkedHashMap<String, List<String>>();
        for (var group : List.of(controller.geometries(), controller.textures(), controller.materials())) {
            for (var array : group) definitions.put(key(array.name()), array.values());
        }
        var arrays = new LinkedHashMap<String, String[]>();
        if (!definitions.isEmpty()) {
            var resolver = new ArrayResolver<>(definitions, names);
            for (var key : definitions.keySet()) arrays.put(key, resolver.resolve(key, 0));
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

    private static String key(String name) {
        return name.regionMatches(true, 0, "array.", 0, 6) ? name.substring(6) : name;
    }

    private static final class ArrayResolver<E extends Exception> {
        private final Map<String, List<String>> definitions;
        private final Map<String, String> keys = new HashMap<>();
        private final Map<String, String[]> resolved = new HashMap<>();
        private final Names<E> names;
        // Bound extra slots copied through references, including repeated doubling.
        private int remaining = 65536;

        ArrayResolver(Map<String, List<String>> definitions, Names<E> names) {
            this.definitions = definitions;
            this.names = names;
            for (String key : definitions.keySet()) keys.put(key.toLowerCase(Locale.ROOT), key);
        }

        String[] resolve(String name, int depth) throws E {
            if (resolved.containsKey(name)) {
                var values = resolved.get(name);
                if (values == null) throw new IllegalArgumentException("Cyclic render array " + name);
                return values;
            }
            if (depth >= 64) throw new IllegalArgumentException("Excessive render array nesting");
            resolved.put(name, null);
            var result = new ArrayList<String>();
            for (String source : definitions.get(name)) {
                String token = source.trim();
                String target = token.regionMatches(true, 0, "array.", 0, 6)
                        ? keys.get(token.substring(6).toLowerCase(Locale.ROOT)) : null;
                if (target == null) {
                    result.add(names.evaluate(source));
                } else {
                    var nested = resolve(target, depth + 1);
                    remaining -= nested.length;
                    if (remaining < 0) throw new IllegalArgumentException("Excessive render array expansion");
                    Collections.addAll(result, nested);
                }
            }
            var values = result.toArray(String[]::new);
            resolved.put(name, values);
            return values;
        }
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
