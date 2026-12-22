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
import com.google.gson.JsonObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;

/** Particle render curves, including the target client's evaluation order and float arithmetic. */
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
            if (!value.isJsonObject() || value.getAsJsonObject().size() > 128)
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

    private static <C> Curve<C> readCurve(JsonObject value, Compiler<C> compiler) throws IOException {
        final String type = value.get("type").getAsString();
        final var input = input(compiler, value.get("input"), 0);
        if (type.equals("bezier_chain")) {
            final JsonObject nodes = value.getAsJsonObject("nodes");
            if (nodes == null || nodes.size() > 256) throw new IOException("Invalid Bezier chain nodes");
            final List<Node> points = new ArrayList<>();
            for (final var entry : nodes.entrySet()) {
                final float time = Float.parseFloat(entry.getKey());
                if (!Float.isFinite(time) || !entry.getValue().isJsonObject())
                    throw new IOException("Invalid Bezier chain node");
                final var node = entry.getValue().getAsJsonObject();
                final float center = number(node, "value", 0), slope = number(node, "slope", 0);
                points.add(new Node(time, number(node, "left_value", center), number(node, "right_value", center),
                        number(node, "left_slope", slope), number(node, "right_slope", slope)));
            }
            points.sort(Comparator.comparingDouble(Node::time));
            final List<Segment> segments = new ArrayList<>();
            for (int index = 1; index < points.size(); index++) {
                final Node left = points.get(index - 1), right = points.get(index);
                segments.add(new Segment(left.time, right.time, left.right, right.left,
                        left.right + left.rightSlope / 3F, right.left - right.leftSlope / 3F));
            }
            return new Chain<>(input, List.copyOf(segments));
        }
        if (!List.of("linear", "bezier", "catmull_rom").contains(type))
            throw new IOException("Unsupported particle curve type: " + type);
        final JsonElement nodes = value.get("nodes");
        if (nodes == null || !nodes.isJsonArray() || nodes.getAsJsonArray().size() > 256
                || type.equals("bezier") && nodes.getAsJsonArray().size() != 4)
            throw new IOException("Invalid particle curve nodes");
        final List<Input<C>> programs = new ArrayList<>();
        for (final var node : nodes.getAsJsonArray()) programs.add(input(compiler, node, 0));
        return new Simple<>(type, input, input(compiler, value.get("horizontal_range"), 1), List.copyOf(programs));
    }

    private static float number(final JsonObject node, final String name, final float fallback) throws IOException {
        if (!node.has(name)) return fallback;
        final var value = node.get(name);
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber() || !Float.isFinite(value.getAsFloat()))
            throw new IOException("Invalid Bezier chain value");
        return value.getAsFloat();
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
                // The native evaluator reads every Bezier node, from last to first, before clamping.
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
            // An empty native chain leaves its registered variable unchanged.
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
