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

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.resource.BedrockCodecs;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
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
            return readDefinitions(value, compiler, output);
        } catch (RuntimeException invalid) {
            throw new IOException("Invalid particle curves", invalid);
        }
    }

    private static <C> ParticleCurves<C> readDefinitions(JsonElement value, Compiler<C> compiler,
                                                        Function<String, Output<C>> output) throws IOException {
        final Map<String, Curve<C>> curves = new TreeMap<>();
        if (value != null) {
            if (!value.isJsonObject())
                throw new IOException("Invalid particle curves");
            for (final var entry : value.getAsJsonObject().entrySet()) {
                final String name = entry.getKey().toLowerCase(Locale.ROOT);
                if (!name.matches("(?:variable|v)\\.[a-z_][a-z0-9_]*") || !entry.getValue().isJsonObject())
                    throw new IOException("Invalid particle curve variable");
                final String variable = name.substring(name.indexOf('.') + 1);
                if (curves.putIfAbsent(variable, readCurve(entry.getValue().getAsJsonObject(), compiler)) != null)
                    throw new IOException("Duplicate particle curve variable");
            }
        }
        var assignments = new ArrayList<Assignment<C>>();
        curves.forEach((name, curve) -> assignments.add(new Assignment<>(curve, output.apply(name))));
        return new ParticleCurves<>(assignments);
    }

    public void apply(C context) {
        for (var assignment : assignments) {
            Float value = assignment.curve.sample(context);
            if (value != null) assignment.output.set(context, value);
        }
    }

    private static <C> Input<C> input(Compiler<C> compiler, JsonElement value, float fallback) throws IOException {
        if (value == null) return context -> fallback;
        var primitive = value.getAsJsonPrimitive();
        if (primitive.isString()) return compiler.compile(primitive.getAsString(), fallback);
        if (!primitive.isNumber() || !Float.isFinite(primitive.getAsFloat()))
            throw new IOException("Invalid particle curve input");
        float constant = primitive.getAsFloat();
        return context -> constant;
    }

    private sealed interface Nodes permits ChainNodes, SimpleNodes {}
    private record ChainNodes(List<Node> points) implements Nodes {}
    private record SimpleNodes(JsonArray values) implements Nodes {}

    private static final JsonDecoder<Float> PARAMETER = in -> {
        if (!in.value().isJsonPrimitive() || in.value().getAsJsonPrimitive().isBoolean()) throw in.expected("number");
        return JsonCodecs.NUMBER.decode(in);
    };
    private static final JsonDecoder<List<Node>> POINTS = JsonCodecs.INPUT.keyedEntries(
            BedrockCodecs.FLOAT_KEY, (key, time, in) -> {
                float center = in.get("value", PARAMETER, 0F), slope = in.get("slope", PARAMETER, 0F);
                return new Node(time, in.get("left_value", PARAMETER, center), in.get("right_value", PARAMETER, center),
                        in.get("left_slope", PARAMETER, slope), in.get("right_slope", PARAMETER, slope));
            });
    private static final JsonDecoder<SimpleNodes> SIMPLE = in -> new SimpleNodes(in.field("nodes").array());
    private static final JsonDecoder<Nodes> NODES = JsonDecoder.dispatch("type",
            Map.<String, JsonDecoder<? extends Nodes>>of(
            "linear", SIMPLE, "catmull_rom", SIMPLE, "bezier", in -> {
                var nodes = SIMPLE.decode(in);
                if (nodes.values.size() != 4) throw in.field("nodes").expected("four control points");
                return nodes;
            },
            "bezier_chain", in -> new ChainNodes(in.get("nodes", POINTS).stream()
                    .sorted(Comparator.comparingDouble(Node::time)).toList())));

    private static <C> Curve<C> readCurve(JsonObject value, Compiler<C> compiler) throws IOException {
        var nodes = NODES.decode(value);
        final var input = input(compiler, value.get("input"), 0);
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
        for (var node : ((SimpleNodes) nodes).values) programs.add(input(compiler, node, 0));
        return new Simple<>(value.get("type").getAsString(), input, input(compiler, value.get("horizontal_range"), 1),
                List.copyOf(programs));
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
