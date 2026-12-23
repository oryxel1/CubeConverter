/*
 * This file is part of ViaFabricPlus Bedrock - https://github.com/ViaVersionAddons/viafabricplus-bedrock
 * Copyright (C) 2021-2026 the original authors
 *                         - Florian Reuth <git@florianreuth.de>
 *                         - RK_01/RaphiMC
 * Copyright (C) 2023-2026 ViaVersion and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package net.pistonmaster.cubeconverter.particle;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.UnionCodec;
import net.pistonmaster.cubeconverter.codec.Timeline;
import net.pistonmaster.cubeconverter.resource.BedrockCodecs;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.function.Function;

/** Bind the four Bedrock particle curve types to the host's MoLang environment. */
public final class ParticleCurves<C> {
    @FunctionalInterface
    public interface Input<C> {
        float evaluate(C context);
    }

    @FunctionalInterface
    public interface Compiler<C> {
        Input<C> compile(String expression, float fallback) throws IOException;
    }

    @FunctionalInterface
    public interface Output<C> {
        void set(C context, float value);
    }

    private record Assignment<C>(Curve<C> curve, Output<C> output) {}
    private final List<Assignment<C>> assignments;

    private ParticleCurves(List<Assignment<C>> assignments) {
        this.assignments = List.copyOf(assignments);
    }

    /** Bind scripts and output slots once. Each render uses the caller's current emitter state. */
    public static <C> ParticleCurves<C> read(JsonElement value, Compiler<C> compiler,
                                             Function<String, Output<C>> output) throws IOException {
        try {
            return DECODER.decode(value).compile(compiler, output);
        } catch (RuntimeException invalid) {
            throw new IOException("Invalid particle curves", invalid);
        }
    }

    /** Validate the entire document before asking the host to compile or allocate variables. */
    public static final class Definitions {
        private final Map<String, Definition> curves;

        private Definitions(Map<String, Definition> curves) {
            this.curves = curves;
        }

        public <C> ParticleCurves<C> compile(Compiler<C> compiler, Function<String, Output<C>> output) throws IOException {
            // Preserve authored script compilation order and assign outputs in variable-name order.
            var compiled = new TreeMap<String, Curve<C>>();
            for (var entry : curves.entrySet()) compiled.put(entry.getKey(), compileCurve(entry.getValue(), compiler));
            var assignments = new ArrayList<Assignment<C>>();
            compiled.forEach((name, curve) -> assignments.add(new Assignment<>(curve, output.apply(name))));
            return new ParticleCurves<>(assignments);
        }
    }

    public void apply(C context) {
        for (var assignment : assignments) {
            Float value = assignment.curve.sample(context);
            if (value != null) assignment.output.set(context, value);
        }
    }

    private record Parameter(String expression, float constant) {
        <C> Input<C> bind(Compiler<C> compiler) throws IOException {
            return expression == null ? context -> constant : compiler.compile(expression, constant);
        }
    }

    private static JsonDecoder<Parameter> parameter(float fallback) {
        return JsonCodecs.STRING.map(text -> new Parameter(text, fallback))
                .when(value -> value instanceof JsonPrimitive p && p.isString(),
                        JsonCodecs.FLOAT.map(number -> new Parameter(null, number)));
    }

    private record Definition(String type, Parameter input, Nodes nodes) {}
    private sealed interface Nodes permits ChainNodes, SimpleNodes {}
    private record ChainNodes(List<Node> points) implements Nodes {}
    private record SimpleNodes(List<Parameter> values, Parameter range) implements Nodes {}

    private static final JsonDecoder<Float> COORDINATE = in -> {
        if (!in.value().isJsonPrimitive() || in.value().getAsJsonPrimitive().isBoolean()) throw in.expected("number");
        return JsonCodecs.NUMBER.decode(in);
    };
    private static final JsonDecoder<List<Node>> POINTS = Timeline.ordered(
            BedrockCodecs.FLOAT_KEY, JsonCodecs.INPUT, (key, time, in) -> {
                float center = in.get("value", COORDINATE, 0F), slope = in.get("slope", COORDINATE, 0F);
                return new Node(time, in.get("left_value", COORDINATE, center), in.get("right_value", COORDINATE, center),
                        in.get("left_slope", COORDINATE, slope), in.get("right_slope", COORDINATE, slope));
            });
    private static final JsonDecoder<Parameter> INPUT = parameter(0);
    private static final JsonDecoder<Parameter> RANGE = parameter(1).defaulted("horizontal_range", new Parameter(null, 1));
    private static final JsonDecoder<SimpleNodes> SIMPLE = JsonDecoder.recordOf(
            INPUT.list().required("nodes"), RANGE, SimpleNodes::new);
    private static final Map<String, JsonDecoder<? extends Nodes>> NODES = Map.of(
            "linear", SIMPLE, "catmull_rom", SIMPLE,
            "bezier", JsonDecoder.recordOf(INPUT.listOfSize(4).required("nodes"), RANGE, SimpleNodes::new),
            "bezier_chain", POINTS.required("nodes").map(ChainNodes::new));

    private static final JsonDecoder<String> VARIABLE = JsonCodecs.STRING.normalized(name -> name.toLowerCase(Locale.ROOT))
            .validate(Pattern.compile("(?:variable|v)\\.[a-z_][a-z0-9_]*").asMatchPredicate(), "Invalid particle curve variable")
            .map(name -> name.substring(name.indexOf('.') + 1));
    private record TaggedNodes(String type, Nodes nodes) {}
    private static final JsonDecoder<Definition> DEFINITION = JsonDecoder.recordOf(
            INPUT.defaulted("input", new Parameter(null, 0)), UnionCodec.dispatchedBy("type", NODES, TaggedNodes::new),
            (input, tagged) -> new Definition(tagged.type, input, tagged.nodes));

    public static final JsonDecoder<Definitions> DECODER = DEFINITION.mapKeys(VARIABLE, JsonDecoder.Duplicate.REJECT)
            .map(Definitions::new).when(value -> value != null, in -> new Definitions(Map.of()));

    private static <C> Curve<C> compileCurve(Definition definition, Compiler<C> compiler) throws IOException {
        var input = definition.input.bind(compiler);
        var nodes = definition.nodes;
        if (nodes instanceof ChainNodes chain) {
            var points = chain.points;
            final List<Segment> segments = new ArrayList<>();
            for (int index = 1; index < points.size(); index++) {
                final Node left = points.get(index - 1), right = points.get(index);
                segments.add(new Segment(left.time, right.time, left.right, right.left,
                        left.right + left.rightSlope / 3F, right.left - right.leftSlope / 3F));
            }
            return new Chain<>(input, List.copyOf(segments));
        }
        final List<Input<C>> programs = new ArrayList<>();
        var simple = (SimpleNodes) nodes;
        for (var node : simple.values) programs.add(node.bind(compiler));
        return new Simple<>(definition.type, input, simple.range.bind(compiler), List.copyOf(programs));
    }

    private interface Curve<C> {
        Float sample(C environment);
    }

    private record Simple<C>(String type, Input<C> input, Input<C> range,
                          List<Input<C>> nodes) implements Curve<C> {
        @Override
        public Float sample(final C environment) {
            final float input = this.input.evaluate(environment);
            final float time = input / Math.max(Math.ulp(1F), this.range.evaluate(environment));
            final int size = this.nodes.size();
            if (this.type.equals("bezier")) {
                // Evaluate all four expressions before clamping so their side effects are preserved.
                final float last = this.node(3, environment), right = this.node(2, environment);
                final float left = this.node(1, environment), first = this.node(0, environment);
                if (time <= 0) return first;
                if (time >= 1) return last;
                return bezier(time, first, left, right, last);
            }
            final boolean catmull = this.type.equals("catmull_rom");
            if (size == 0 || catmull && size < 4) return 0F;
            if (time <= 0 || size == 1) return this.node(catmull ? 1 : 0, environment);
            if (time >= 1) return this.node(catmull ? size - 2 : size - 1, environment);
            final float scaled = time * (size - (catmull ? 3 : 1));
            final int index = (int) Math.floor(scaled);
            final float fraction = scaled - index;
            if (!catmull) {
                final float right = this.node(index + 1, environment), left = this.node(index, environment);
                return fraction * (right - left) + left;
            }
            final float a = this.node(index, environment), b = this.node(index + 1, environment);
            final float c = this.node(index + 2, environment), d = this.node(index + 3, environment);
            return ((((b - c) * 3F + (d - a)) * fraction + ((c * 4F - 5F * b + a + a) - d))
                    * fraction + (c - a)) * fraction * .5F + b;
        }

        private float node(final int index, final C environment) {
            return this.nodes.get(index).evaluate(environment);
        }
    }

    private record Node(float time, float left, float right, float leftSlope, float rightSlope) {}
    private record Segment(float start, float end, float left, float right, float leftControl, float rightControl) {}

    private record Chain<C>(Input<C> input, List<Segment> segments) implements Curve<C> {
        @Override
        public Float sample(final C environment) {
            // Without a segment there is no value to assign.
            if (this.segments.isEmpty()) return null;
            final float time = this.input.evaluate(environment);
            if (time <= this.segments.get(0).start) return this.segments.get(0).left;
            if (time >= this.segments.get(this.segments.size() - 1).end) return this.segments.get(this.segments.size() - 1).right;
            for (final Segment segment : this.segments) {
                if (segment.start <= time && time <= segment.end) {
                    final float duration = segment.end - segment.start;
                    if (duration < Math.ulp(1F)) return segment.left;
                    final float fraction = (time - segment.start) / duration;
                    if (fraction <= 0) return segment.left;
                    if (fraction >= 1) return segment.right;
                    return bezier(fraction, segment.left, segment.leftControl, segment.rightControl, segment.right);
                }
            }
            return 0F;
        }
    }

    private static float bezier(final float time, final float first, final float left, final float right, final float last) {
        final float inverse = 1F - time, square = time * time, inverseSquare = inverse * inverse;
        final float leftTerm = time * 3F * inverseSquare * left;
        final float rightTerm = square * 3F * inverse * right;
        final float firstTerm = inverse * inverseSquare * first;
        return time * square * last + (rightTerm + (leftTerm + firstTerm));
    }
}
