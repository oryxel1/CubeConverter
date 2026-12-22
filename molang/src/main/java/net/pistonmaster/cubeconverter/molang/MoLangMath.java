/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2026 RK_01/RaphiMC and contributors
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
package net.pistonmaster.cubeconverter.molang;

import net.pistonmaster.cubeconverter.molang.runtime.standard.MochaMath;
import net.pistonmaster.cubeconverter.molang.runtime.value.Function;
import net.pistonmaster.cubeconverter.molang.runtime.value.NumberValue;
import net.pistonmaster.cubeconverter.molang.runtime.value.ObjectProperty;
import net.pistonmaster.cubeconverter.molang.runtime.value.ObjectValue;
import net.pistonmaster.cubeconverter.molang.runtime.value.Value;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import static net.pistonmaster.cubeconverter.molang.BedrockTrigonometry.cosine;
import static net.pistonmaster.cubeconverter.molang.BedrockTrigonometry.sine;

/** Shared Molang functions using the target Bedrock float arithmetic. */
public final class MoLangMath {

    private static final float PI = (float) Math.PI;
    private static final float TAU = 2F * PI;
    /**
     * The library's pure float functions under the names its math binding registers. The library binds them through
     * reflection, so the extension defines them over the same methods.
     */
    private static final Map<String, Numeric> LIBRARY = Map.ofEntries(
            Map.entry("abs", new Numeric(1, (value, ignoredSecond, ignoredThird) -> Math.abs(value))),
            Map.entry("acos", new Numeric(1, (value, ignoredSecond, ignoredThird) -> MochaMath.acos(value))),
            Map.entry("asin", new Numeric(1, (value, ignoredSecond, ignoredThird) -> MochaMath.asin(value))),
            Map.entry("atan", new Numeric(1, (value, ignoredSecond, ignoredThird) -> MochaMath.atan(value))),
            Map.entry("atan2", new Numeric(2, (y, x, ignored) -> MochaMath.atan2(y, x))),
            Map.entry("ceil", new Numeric(1, (value, ignoredSecond, ignoredThird) -> MochaMath.ceil(value))),
            Map.entry("copy_sign", new Numeric(2, (magnitude, sign, ignored) -> MochaMath.copySign(magnitude, sign))),
            Map.entry("cos", new Numeric(1, (value, ignoredSecond, ignoredThird) -> MochaMath.cos(value))),
            Map.entry("exp", new Numeric(1, (value, ignoredSecond, ignoredThird) -> MochaMath.exp(value))),
            Map.entry("floor", new Numeric(1, (value, ignoredSecond, ignoredThird) -> MochaMath.floor(value))),
            Map.entry("hermite_blend", new Numeric(1, (value, ignoredSecond, ignoredThird) -> MochaMath.hermiteBlend(value))),
            Map.entry("lerp", new Numeric(3, MochaMath::lerp)),
            Map.entry("ln", new Numeric(1, (value, ignoredSecond, ignoredThird) -> MochaMath.log(value))),
            Map.entry("max", new Numeric(2, (first, second, ignored) -> Math.max(first, second))),
            Map.entry("min", new Numeric(2, (first, second, ignored) -> Math.min(first, second))),
            Map.entry("mod", new Numeric(2, (value, divisor, ignored) -> MochaMath.mod(value, divisor))),
            Map.entry("pow", new Numeric(2, (base, exponent, ignored) -> MochaMath.pow(base, exponent))),
            Map.entry("round", new Numeric(1, (value, ignoredSecond, ignoredThird) -> MochaMath.round(value))),
            Map.entry("sin", new Numeric(1, (value, ignoredSecond, ignoredThird) -> MochaMath.sin(value))),
            Map.entry("sqrt", new Numeric(1, (value, ignoredSecond, ignoredThird) -> MochaMath.sqrt(value))),
            Map.entry("trunc", new Numeric(1, (value, ignoredSecond, ignoredThird) -> MochaMath.trunc(value))),
            Map.entry("d2r", new Numeric(1, (value, ignoredSecond, ignoredThird) -> MochaMath.d2r(value))),
            Map.entry("r2d", new Numeric(1, (value, ignoredSecond, ignoredThird) -> MochaMath.r2d(value))));
    private static final Map<String, Numeric> NUMERIC = numeric();
    private static final Map<String, ObjectProperty> FUNCTIONS = functions();

    private MoLangMath() {
    }

    public static ObjectValue extend(final ObjectValue standard) {
        return new Extended(standard);
    }

    /** Whether a math function name has a float form, before any binding resolves it. */
    static boolean numeric(final String name) {
        return NUMERIC.containsKey(name.toLowerCase(Locale.ROOT));
    }

    /** The float form of a library function, or {@code null}. It applies only when the math object is {@link #extended}. */
    static Numeric function(final String name) {
        return NUMERIC.get(name.toLowerCase(Locale.ROOT));
    }

    /** Whether a math object is this library's extension, whose functions have float forms. */
    static boolean extended(final Value math) {
        return math instanceof Extended;
    }

    /** The float form of a math function as this binding resolves it, or null when the binding is not this extension. */
    static Numeric numeric(final ObjectValue math, final String name) {
        return math instanceof Extended ? NUMERIC.get(name.toLowerCase(Locale.ROOT)) : null;
    }

    private static Map<String, Numeric> numeric() {
        final Map<String, Numeric> functions = new HashMap<>(LIBRARY);
        functions.put("min_angle", new Numeric(1, (angle, ignoredSecond, ignoredThird) -> minAngle(angle)));
        functions.put("lerprotate", new Numeric(3, MoLangMath::lerpRotate));
        // Native 1.26.60.5 results that differ from the library, measured with BDS 1.26.66.1 behavior pack probes.
        functions.put("sign", new Numeric(1, (value, ignoredSecond, ignoredThird) -> sign(value)));
        functions.put("clamp", new Numeric(3, MoLangMath::clamp));
        for (final Operation operation : Operation.values()) {
            functions.put(operation.name().toLowerCase(Locale.ROOT), new Numeric(3, operation::evaluate));
        }
        return Map.copyOf(functions);
    }

    private static Map<String, ObjectProperty> functions() {
        final Map<String, ObjectProperty> functions = new HashMap<>();
        NUMERIC.forEach((name, numeric) -> functions.put(name, ObjectProperty.property((Function<Object>) (ignoredContext, arguments) -> {
            final float first = numeric.arity() > 0 ? arguments.next().eval().getAsNumber() : 0F;
            final float second = numeric.arity() > 1 ? arguments.next().eval().getAsNumber() : 0F;
            final float third = numeric.arity() > 2 ? arguments.next().eval().getAsNumber() : 0F;
            return NumberValue.of(numeric.body().apply(first, second, third));
        }, true)));
        functions.put("die_roll", ObjectProperty.property((Function<Object>) (ignoredContext, arguments) -> {
            final float count = arguments.next().eval().getAsNumber();
            final float low = arguments.next().eval().getAsNumber();
            final float high = arguments.next().eval().getAsNumber();
            float total = 0F;
            for (int i = 0; i < (int) count; i++) {
                total += low + ThreadLocalRandom.current().nextFloat() * (high - low);
            }
            return NumberValue.of(total);
        }, false));
        functions.put("random_integer", ObjectProperty.property((Function<Object>) (ignoredContext, arguments) -> {
            final float first = arguments.next().eval().getAsNumber();
            final float second = arguments.next().eval().getAsNumber();
            final float low = Math.min(first, second);
            final float high = Math.max(first, second);
            return NumberValue.of(randomInteger(low, high,
                    ThreadLocalRandom.current().nextLong((long) Math.floor(low), (long) Math.ceil(high) + 1L)));
        }, false));
        return Map.copyOf(functions);
    }

    /** Native math.sign answers 1 for zero. */
    public static float sign(final float value) {
        return value < 0F ? -1F : 1F;
    }

    /** Native math.clamp applies the maximum last, so an inverted range answers the maximum. */
    public static float clamp(final float value, final float min, final float max) {
        return Math.min(Math.max(value, min), max);
    }

    /**
     * Native math.random_integer draws a whole number between the bounds rounded outward and clamps it to the bounds,
     * so fractional bounds can be returned themselves.
     */
    public static float randomInteger(final float low, final float high, final long drawn) {
        return Math.min(Math.max((float) drawn, low), high);
    }

    /** Native reduction adds the half-turn before the remainder, including float rounding. */
    public static float minAngle(final float angle) {
        float reduced = (angle + 180F) % 360F;
        if (reduced < 0F) {
            reduced += 360F;
        }
        return reduced - 180F;
    }

    /** Preserve the authored start angle and interpolate its shortest directed delta. */
    public static float lerpRotate(final float start, final float end, final float progress) {
        return minAngle(end - start) * progress + start;
    }

    private enum Operation {
        INVERSE_LERP,
        EASE_IN_QUAD,
        EASE_OUT_QUAD,
        EASE_IN_OUT_QUAD,
        EASE_IN_CUBIC,
        EASE_OUT_CUBIC,
        EASE_IN_OUT_CUBIC,
        EASE_IN_QUART,
        EASE_OUT_QUART,
        EASE_IN_OUT_QUART,
        EASE_IN_QUINT,
        EASE_OUT_QUINT,
        EASE_IN_OUT_QUINT,
        EASE_IN_SINE,
        EASE_OUT_SINE,
        EASE_IN_OUT_SINE,
        EASE_IN_EXPO,
        EASE_OUT_EXPO,
        EASE_IN_OUT_EXPO,
        EASE_IN_CIRC,
        EASE_OUT_CIRC,
        EASE_IN_OUT_CIRC,
        EASE_IN_BOUNCE,
        EASE_OUT_BOUNCE,
        EASE_IN_OUT_BOUNCE,
        EASE_IN_BACK,
        EASE_OUT_BACK,
        EASE_IN_OUT_BACK,
        EASE_IN_ELASTIC,
        EASE_OUT_ELASTIC,
        EASE_IN_OUT_ELASTIC;

        float evaluate(final float start, final float end, final float t) {
            final float distance = end - start;
            final float doubled = t + t;
            final float previous = t - 1F;
            final float after = doubled - 2F;
            return switch (this) {
                case INVERSE_LERP -> (t - start) / distance;
                case EASE_IN_QUAD -> distance * t * t + start;
                case EASE_OUT_QUAD -> -distance * t * (t - 2F) + start;
                case EASE_IN_OUT_QUAD ->
                    doubled >= 1F
                            ? distance * -.5F * ((doubled - 3F) * (doubled - 1F) - 1F) + start
                            : distance * .5F * doubled * doubled + start;
                case EASE_IN_CUBIC -> distance * t * t * t + start;
                case EASE_OUT_CUBIC -> (previous * previous * previous + 1F) * distance + start;
                case EASE_IN_OUT_CUBIC ->
                    doubled >= 1F
                            ? distance * .5F * (after * after * after + 2F) + start
                            : distance * .5F * doubled * doubled * doubled + start;
                case EASE_IN_QUART -> distance * t * t * t * t + start;
                case EASE_OUT_QUART ->
                    start - (previous * previous * previous * previous - 1F) * distance;
                case EASE_IN_OUT_QUART ->
                    doubled >= 1F
                            ? distance * -.5F * (after * after * after * after - 2F) + start
                            : distance * .5F * doubled * doubled * doubled * doubled + start;
                case EASE_IN_QUINT -> distance * t * t * t * t * t + start;
                case EASE_OUT_QUINT ->
                    (previous * previous * previous * previous * previous + 1F) * distance
                                + start;
                case EASE_IN_OUT_QUINT ->
                    doubled >= 1F
                            ? distance * .5F * (after * after * after * after * after + 2F)
                                        + start
                            : distance * .5F * doubled * doubled * doubled * doubled * doubled
                                        + start;
                case EASE_IN_SINE -> distance - cosine(t * (PI / 2F)) * distance + start;
                case EASE_OUT_SINE -> distance * sine(t * (PI / 2F)) + start;
                case EASE_IN_OUT_SINE -> (cosine(t * PI) - 1F) * (distance * -.5F) + start;
                // The target's exponential curves do not special-case their endpoints.
                case EASE_IN_EXPO -> exp2(previous * 10F) * distance + start;
                case EASE_OUT_EXPO -> (1F - exp2(t * -10F)) * distance + start;
                case EASE_IN_OUT_EXPO ->
                    doubled >= 1F
                            ? start + (2F - exp2((doubled - 1F) * -10F)) * distance * .5F
                            : start + exp2((doubled - 1F) * 10F) * distance * .5F;
                case EASE_IN_CIRC -> start - distance * (sqrt(1F - t * t) - 1F);
                case EASE_OUT_CIRC -> start + distance * sqrt(1F - previous * previous);
                case EASE_IN_OUT_CIRC ->
                    doubled >= 1F
                            ? start + distance * .5F * (1F + sqrt(1F - after * after))
                            : start + distance * -.5F * (-1F + sqrt(1F - doubled * doubled));
                case EASE_IN_BOUNCE -> distance - bounce(1F - t) * distance + start;
                case EASE_OUT_BOUNCE -> bounce(t) * distance + start;
                case EASE_IN_OUT_BOUNCE ->
                    t < .5F
                            ? (distance - bounce(1F - doubled) * distance) * .5F + start
                            : bounce(doubled - 1F) * distance * .5F + distance * .5F + start;
                case EASE_IN_BACK -> (t * 2.70158F - 1.70158F) * distance * t * t + start;
                case EASE_OUT_BACK ->
                    ((previous * 2.70158F + 1.70158F) * previous * previous + 1F) * distance
                                + start;
                case EASE_IN_OUT_BACK ->
                    start
                                + (doubled >= 1F
                                            ? (after * 3.5949094F + 2.5949094F) * after * after
                                                        + 2F
                                            : (doubled * 3.5949094F - 2.5949094F)
                                                        * doubled
                                                        * doubled)
                                        * (distance * .5F);
                case EASE_IN_ELASTIC ->
                    t == 0F
                            ? start
                            : t == 1F
                                    ? start + distance
                                    : start
                                                - distance
                                                        * exp2(10F * previous)
                                                        * elasticSine(previous);
                case EASE_OUT_ELASTIC ->
                    t == 0F
                            ? start
                            : t == 1F
                                    ? start + distance
                                    : start
                                                + exp2(-10F * t) * distance * elasticSine(t)
                                                + distance;
                case EASE_IN_OUT_ELASTIC ->
                    t == 0F
                            ? start
                            : doubled == 2F
                                    ? start + distance
                                    : doubled >= 1F
                                            ? start
                                                        + (exp2((doubled - 1F) * -10F)
                                                                        * distance
                                                                        * elasticSine(doubled - 1F)
                                                                        * .5F
                                                                + distance)
                                            : start
                                                        + distance
                                                                * exp2((doubled - 1F) * 10F)
                                                                * elasticSine(doubled - 1F)
                                                                * -.5F;
            };
        }
    }

    private static float bounce(float t) {
        if (t < .36363637F) {
            return 7.5625F * t * t;
        }
        final float offset;
        if (t < .72727275F) {
            t -= .54545456F;
            offset = .75F;
        } else if (t < .90909094F) {
            t -= .8181818F;
            offset = .9375F;
        } else {
            t -= .95454544F;
            offset = .984375F;
        }
        return 7.5625F * t * t + offset;
    }

    private static float sqrt(final float value) {
        return (float) Math.sqrt(value);
    }

    private static float exp2(final float value) {
        return (float) Math.pow(2D, value);
    }

    private static float elasticSine(final float phase) {
        return sine((phase - .075F) * TAU / .3F);
    }

    /** A pure math function over floats. Absent arguments read as zero and extra arguments are not evaluated. */
    record Numeric(int arity, Body body) {
    }

    @FunctionalInterface
    interface Body {
        float apply(float first, float second, float third);
    }

    private record Extended(ObjectValue standard) implements ObjectValue {
        @Override
        public ObjectProperty getProperty(final String name) {
            final ObjectProperty property = FUNCTIONS.get(name.toLowerCase(Locale.ROOT));
            return property == null ? this.standard.getProperty(name) : property;
        }
    }

}
