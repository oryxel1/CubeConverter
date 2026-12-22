package net.pistonmaster.cubeconverter.animation;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record AnimationController(String initial, Map<String, State> states) implements ControllerPlayback.Definition {
    public record Transition(String target, Expression condition) implements ControllerPlayback.Transition {}
    public record Reference(String name, Expression weight) implements ControllerPlayback.Reference {}
    public record Point(float input, float output) {}
    public record Variable(Expression input, List<Point> curve) implements ControllerPlayback.Variable {
        public float remap(float value) {
            if (curve.isEmpty()) return value;
            Point left = curve.get(0);
            if (value <= left.input) return left.output;
            for (int i = 1; i < curve.size(); i++) {
                Point right = curve.get(i);
                if (value <= right.input)
                    return left.output + (right.output - left.output) * (value - left.input) / (right.input - left.input);
                left = right;
            }
            return left.output;
        }
    }

    public record State(List<Reference> animations, List<Transition> transitions, Map<String, Variable> variables,
                        List<String> entry, List<String> exit, float blend, boolean shortestPath) implements ControllerPlayback.State {}

    public static AnimationController read(JsonObject source, int maxStates, int maxReferences) {
        var definitions = source.getAsJsonObject("states");
        if (definitions == null || definitions.size() == 0 || definitions.size() > maxStates)
            throw new IllegalArgumentException("Invalid controller state count");
        var states = new LinkedHashMap<String, State>();
        for (var entry : definitions.entrySet()) {
            var state = entry.getValue().getAsJsonObject();
            var transitions = new ArrayList<Transition>();
            if (state.has("transitions")) for (var item : state.getAsJsonArray("transitions")) {
                var transition = item.getAsJsonObject();
                if (transition.size() != 1) throw new IllegalArgumentException("Expected one transition");
                var target = transition.entrySet().iterator().next();
                if (!definitions.has(target.getKey())) throw new IllegalArgumentException("Unknown transition target");
                transitions.add(new Transition(target.getKey(), ExpressionReader.read(target.getValue(), 0)));
            }
            var references = new ArrayList<Reference>();
            if (state.has("animations")) for (var item : state.getAsJsonArray("animations")) {
                if (item.isJsonPrimitive() && item.getAsJsonPrimitive().isString()) {
                    references.add(new Reference(item.getAsString(), new Expression.Constant(1)));
                } else {
                    var weights = item.getAsJsonObject();
                    if (weights.size() == 0 || weights.size() > maxReferences - references.size())
                        throw new IllegalArgumentException("Invalid animation references");
                    for (var ref : weights.entrySet())
                        references.add(new Reference(ref.getKey(), ExpressionReader.read(ref.getValue(), 1)));
                }
                if (references.size() > maxReferences) throw new IllegalArgumentException("Too many references");
            }
            var variables = new LinkedHashMap<String, Variable>();
            if (state.has("variables")) for (var variable : state.getAsJsonObject("variables").entrySet()) {
                var data = variable.getValue().getAsJsonObject();
                var points = new ArrayList<Point>();
                if (data.has("remap_curve")) for (var pair : data.getAsJsonObject("remap_curve").entrySet()) {
                    float input = Float.parseFloat(pair.getKey()), output = pair.getValue().getAsFloat();
                    if (!Float.isFinite(input) || !Float.isFinite(output))
                        throw new IllegalArgumentException("Non-finite remap point");
                    points.add(new Point(input, output));
                }
                points.sort(Comparator.comparingDouble(Point::input));
                for (int i = 1; i < points.size(); i++)
                    if (points.get(i).input == points.get(i - 1).input)
                        throw new IllegalArgumentException("Duplicate remap point");
                variables.put(variable.getKey(), new Variable(ExpressionReader.read(data.get("input"), 0), List.copyOf(points)));
            }
            var blend = state.get("blend_transition");
            if (blend != null && (!blend.isJsonPrimitive() || !blend.getAsJsonPrimitive().isNumber()))
                throw new IllegalArgumentException("Expected numeric blend duration");
            float duration = blend == null ? 0 : blend.getAsFloat();
            if (!Float.isFinite(duration) || duration < 0) throw new IllegalArgumentException("Invalid blend duration");
            states.put(entry.getKey(), new State(List.copyOf(references), List.copyOf(transitions),
                    Collections.unmodifiableMap(variables), scripts(state.get("on_entry")), scripts(state.get("on_exit")),
                    duration, state.has("blend_via_shortest_path") && state.get("blend_via_shortest_path").getAsBoolean()));
        }
        String initial = source.has("initial_state") ? source.get("initial_state").getAsString() : "default";
        if (!states.containsKey(initial)) initial = Collections.min(states.keySet());
        return new AnimationController(initial, Collections.unmodifiableMap(states));
    }

    private static List<String> scripts(JsonElement value) {
        if (value == null) return List.of();
        if (!value.isJsonArray()) return List.of(script(value));
        var lines = new ArrayList<String>();
        for (var line : value.getAsJsonArray()) lines.add(script(line));
        return List.copyOf(lines);
    }

    private static String script(JsonElement value) {
        if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) return value.getAsString();
        throw new IllegalArgumentException("Invalid controller script");
    }
}
