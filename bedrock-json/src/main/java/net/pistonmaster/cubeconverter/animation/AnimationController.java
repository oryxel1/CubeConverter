package net.pistonmaster.cubeconverter.animation;

import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;
import net.pistonmaster.cubeconverter.resource.BedrockCodecs;

import java.util.ArrayList;
import java.util.Collections;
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

    private static final JsonDecoder<List<String>> SCRIPTS = JsonCodecs.STRING.singleOrList();
    private static final JsonDecoder<Float> BLEND = JsonCodecs.FLOAT.nonNegative();
    private static final JsonDecoder<List<Reference>> WEIGHTS = ExpressionReader.CODEC.entries(Reference::new);
    private static final JsonDecoder<Map<Float, Float>> CURVE = JsonCodecs.NUMBER.sortedKeys(
            BedrockCodecs.FLOAT_KEY.normalized(key -> key == 0 ? 0F : key), JsonDecoder.Duplicate.REJECT);
    private static final JsonDecoder<Variable> VARIABLE = in -> {
        var points = in.get("remap_curve", CURVE, Map.of()).entrySet().stream()
                .map(entry -> new Point(entry.getKey(), entry.getValue())).toList();
        return new Variable(in.get("input", ExpressionReader.CODEC, new Expression.Constant(0)), points);
    };

    public static AnimationController read(JsonObject source, int maxStates, int maxReferences) {
        return decoder(maxStates, maxReferences).decode(source);
    }

    public static JsonDecoder<AnimationController> decoder(int maxStates, int maxReferences) {
        return in -> {
            var definitions = in.field("states").object();
            JsonDecoder<Transition> transition = item -> {
                if (item.object().size() != 1) throw item.expected("one transition");
                String target = item.object().keySet().iterator().next();
                if (!definitions.has(target)) throw item.expected("known transition target");
                return new Transition(target, item.get(target, ExpressionReader.CODEC));
            };
            JsonDecoder<State> stateDecoder = state -> new State(references(state, maxReferences),
                    state.list("transitions", transition), state.members("variables", VARIABLE),
                    state.get("on_entry", SCRIPTS, List.of()), state.get("on_exit", SCRIPTS, List.of()),
                    state.get("blend_transition", BLEND, 0F), state.flag("blend_via_shortest_path"));
            var states = in.get("states", stateDecoder.members(1, maxStates));
            String initial = in.get("initial_state", JsonCodecs.TEXT, "default");
            return new AnimationController(states.containsKey(initial) ? initial : Collections.min(states.keySet()), states);
        };
    }

    private static List<Reference> references(JsonInput state, int limit) {
        if (!state.has("animations")) return List.of();
        var animations = state.field("animations");
        var result = new ArrayList<Reference>();
        int count = animations.array().size();
        for (int i = 0; i < count; i++) {
            var item = animations.index(i);
            if (result.size() >= limit) throw item.expected("fewer animation references");
            if (item.value().isJsonPrimitive() && item.value().getAsJsonPrimitive().isString()) {
                result.add(new Reference(JsonCodecs.STRING.decode(item), new Expression.Constant(1)));
            } else {
                if (item.object().size() == 0 || item.object().size() > limit - result.size())
                    throw item.expected("valid animation references");
                result.addAll(WEIGHTS.decode(item));
            }
        }
        return List.copyOf(result);
    }
}
