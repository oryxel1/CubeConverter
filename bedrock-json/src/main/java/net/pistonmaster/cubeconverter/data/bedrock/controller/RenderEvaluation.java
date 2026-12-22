package net.pistonmaster.cubeconverter.data.bedrock.controller;

import net.pistonmaster.cubeconverter.animation.Molang;
import net.pistonmaster.cubeconverter.data.bedrock.BedrockActorData;
import net.pistonmaster.cubeconverter.render.RenderArrays;
import net.pistonmaster.cubeconverter.render.SurfaceRules;
import net.pistonmaster.cubeconverter.resource.BoneMaterials;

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
        var definitions = new LinkedHashMap<String, List<String>>();
        for (var group : List.of(controller.geometries(), controller.textures(), controller.materials())) {
            for (var array : group) definitions.put(RenderArrays.key(array.name()), array.values());
        }
        bind.accept(RenderArrays.resolve(definitions, names::evaluate));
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
        return evaluate(controller, names, bind, numbers, controller.uvAnimation(),
                expression -> numbers.evaluate(expression) != 0);
    }

    @FunctionalInterface
    public interface Condition<E extends Exception> {
        boolean test(String expression) throws E;
    }

    public static <E extends Exception> Surface evaluate(BedrockRenderController controller, Names<E> names,
            Consumer<Map<String, String[]>> bind, Molang.Numbers<E> numbers,
            BedrockRenderController.UvAnimation uv, Condition<E> condition) throws E {
        var selection = select(controller, names, bind);
        var surface = SurfaceRules.evaluate(uv, controller.partVisibility(), controller.lightColorMultiplierExpression(),
                numbers, condition::test, Visibility::new);
        return new Surface(selection, textures(controller, names), surface.visibility(),
                surface.offsetU(), surface.offsetV(), surface.scaleU(), surface.scaleV(), surface.light());
    }

    public record Tint(Float red, Float green, Float blue, Float alpha) {}

    public record Layer(BedrockRenderController controller, Surface surface, Map<String, Tint> colors) {
        public boolean visible(String bone, boolean initial) {
            for (var rule : surface.visibility())
                if (BoneMaterials.matches(rule.pattern(), bone)) initial = rule.visible();
            return initial;
        }
    }

    /** Evaluate active references in declaration order, rebinding arrays for each draw. */
    public static <E extends Exception> List<Layer> layers(BedrockActorData entity,
            Map<String, BedrockRenderController> controllers, Names<E> names,
            Consumer<Map<String, String[]>> bind, Molang.Numbers<E> numbers) throws E {
        var result = new ArrayList<Layer>();
        for (var reference : entity.controllers()) {
            if (!reference.condition().isBlank() && numbers.evaluate(reference.condition()) == 0) continue;
            var controller = controllers.get(reference.identifier());
            if (controller == null) continue;
            var surface = evaluate(controller, names, bind, numbers);
            if (surface.selection().geometry().isBlank() || surface.textures().isEmpty()
                    || surface.textures().get(0).isBlank()) continue;
            var colors = new LinkedHashMap<String, Tint>();
            for (var entry : controller.colors().entrySet()) {
                var c = entry.getValue();
                colors.put(entry.getKey(), new Tint(channel(c.red(), numbers), channel(c.green(), numbers),
                        channel(c.blue(), numbers), channel(c.alpha(), numbers)));
            }
            result.add(new Layer(controller, surface, Map.copyOf(colors)));
        }
        return List.copyOf(result);
    }

    private static <E extends Exception> Float channel(String source, Molang.Numbers<E> numbers) throws E {
        return source == null ? null : numbers.evaluate(source);
    }
}
