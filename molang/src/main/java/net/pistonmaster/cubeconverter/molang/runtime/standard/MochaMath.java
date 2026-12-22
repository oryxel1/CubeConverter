/*
 * This file is part of mocha, licensed under the MIT license
 *
 * Copyright (c) 2021-2025 Unnamed Team
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */
package net.pistonmaster.cubeconverter.molang.runtime.standard;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import net.pistonmaster.cubeconverter.molang.runtime.value.NumberValue;
import net.pistonmaster.cubeconverter.molang.runtime.value.ObjectProperty;
import net.pistonmaster.cubeconverter.molang.runtime.value.ObjectValue;
import net.pistonmaster.cubeconverter.molang.runtime.util.CaseInsensitiveStringHashMap;
import net.pistonmaster.cubeconverter.molang.runtime.value.Value;

import java.util.Collections;
import java.util.Map;
import java.util.Random;

/**
 * Math function bindings inside an object
 * binding, commonly named 'math'
 */
public final class MochaMath implements ObjectValue {
    public static final float PI = (float) Math.PI;
    public static final float E = (float) Math.E;

    private static final double RADIAN = Math.toRadians(1);

    private static final Random RANDOM = new Random();

    private final Map<String, ObjectProperty> entries = new CaseInsensitiveStringHashMap<>();
    private boolean frozen;

    public MochaMath() {
        set("pi", NumberValue.of(PI));
        set("e", NumberValue.of(E));
        setFunction("abs", Math::abs);
        setFunction("acos", MochaMath::acos);
        setFunction("asin", MochaMath::asin);
        setFunction("atan", MochaMath::atan);
        setFunction("atan2", MochaMath::atan2);
        setFunction("ceil", MochaMath::ceil);
        setFunction("clamp", MochaMath::clamp);
        setFunction("copy_sign", MochaMath::copySign);
        setFunction("cos", MochaMath::cos);
        setFunction("die_roll", MochaMath::dieRoll);
        setFunction("die_roll_integer", MochaMath::dieRollInteger);
        setFunction("exp", MochaMath::exp);
        setFunction("floor", MochaMath::floor);
        setFunction("hermite_blend", MochaMath::hermiteBlend);
        setFunction("inverse_lerp", MochaMath::inverseLerp);
        setFunction("lerp", MochaMath::lerp);
        setFunction("lerprotate", MochaMath::lerpRotate);
        setFunction("ln",  MochaMath::log);
        setFunction("max", Math::max);
        setFunction("min", Math::min);
        setFunction("min_angle", MochaMath::minAngle);
        setFunction("mod", MochaMath::mod);
        setFunction("pow", MochaMath::pow);
        setFunction("random", MochaMath::random);
        setFunction("random_integer", MochaMath::randomInteger);
        setFunction("round", MochaMath::round);
        setFunction("sign", MochaMath::sign);
        setFunction("sin", MochaMath::sin);
        setFunction("sqrt", MochaMath::sqrt);
        setFunction("trunc", MochaMath::trunc);
        setFunction("d2r", MochaMath::d2r);
        setFunction("r2d", MochaMath::r2d);

        // all of our properties are constant
        frozen = true;
    }

    public static float ceil(float a) {
        return (float) StrictMath.ceil(a);
    }

    public static float exp(float a) {
        return (float) StrictMath.exp(a);
    }

    public static float floor(float a) {
        return (float) StrictMath.floor(a);
    }

    public static float log(float a) {
        return (float) StrictMath.log(a);
    }

    public static float pow(float a, float b) {
        return (float) StrictMath.pow(a, b);
    }

    public static float sqrt(float a) {
        return (float) StrictMath.sqrt(a);
    }

    private static float radify(float n) {
        return (((n + 180) % 360) + 180) % 360;
    }

    public static float acos(final float value) {
        return (float) NumberValue.normalize(Math.acos(value) / RADIAN);
    }

    public static float asin(final float value) {
        return (float) NumberValue.normalize(Math.asin(value) / RADIAN);
    }

    public static float atan(final float value) {
        return (float) (Math.atan(value) / RADIAN);
    }

    public static float atan2(final float y, final float x) {
        return (float) (Math.atan2(y, x) / RADIAN);
    }

    public static float clamp(final float value, final float min, final float max) {
        return Math.max(Math.min(value, max), min);
    }

    public static float copySign(float magnitude, final float sign) {
        magnitude = Math.abs(magnitude);
        return sign < 0 ? -magnitude : magnitude;
    }

    public static float cos(final float value) {
        return (float) Math.cos(value * RADIAN);
    }

    // the sum of "amount" random numbers between low and high
    public static float dieRoll(final float amount, final float low, final float high) {
        float result = 0;
        for (int i = 0; i < amount; i++) {
            result += random(low, high);
        }
        return result;
    }

    // the sum of "amount" random whole numbers from low to high, both included
    public static float dieRollInteger(final float amount, final float low, final float high) {
        int result = 0;
        for (int i = 0; i < amount; i++) {
            result += randomInteger(low, high);
        }
        return result;
    }

    public static float hermiteBlend(final float t) {
        final float t2 = t * t;
        final float t3 = t2 * t;
        return 3 * t2 - 2 * t3;
    }

    public static float inverseLerp(final float start, final float end, final float lerp) {
        if (start == end) return 0;
        return (lerp - start) / (end - start);
    }

    public static float lerp(final float start, final float end, final float lerp) {
        return start + lerp * (end - start);
    }

    public static float lerpRotate(float start, float end, float lerp) {
        start = radify(start);
        end = radify(end);

        if (start > end) {
            // swap
            float tmp = start;
            start = end;
            end = tmp;
        }

        float diff = end - start;
        if (diff > 180F) {
            return radify(end + lerp * (360F - diff));
        } else {
            return start + lerp * diff;
        }
    }

    public static float minAngle(float angle) {
        while (angle > 180)
            angle -= 360;
        while (angle < -180)
            angle += 360;
        return angle;
    }

    public static float mod(final float a, final float b) {
        return a % b;
    }

    // between the two bounds, in either order (Random.nextFloat(min, max) would throw unless min < max)
    public static float random(final float min, final float max) {
        return min + RANDOM.nextFloat() * (max - min);
    }

    // from the smaller bound to the bigger one, both included
    public static int randomInteger(final float min, final float max) {
        final int low = (int) Math.min(min, max);
        final int high = (int) Math.max(min, max);
        return (int) (low + RANDOM.nextLong((long) high - low + 1));
    }

    public static float sign(final float value) {
        if (value < 0) return -1;
        if (value > 0) return 1;
        return 0;
    }

    public static float sin(final float value) {
        return (float) Math.sin(value * RADIAN);
    }

    // halves round away from zero like in Bedrock, so -2.5 is -3 (Math.round would give -2)
    public static float round(final float value) {
        return (float) Math.copySign(Math.floor(Math.abs((double) value) + 0.5), value);
    }

    public static float trunc(final float value) {
        return value - value % 1;
    }

    public static float d2r(final float value) {
        return (float) Math.toRadians(value);
    }

    public static float r2d(final float value) {
        return (float) Math.toDegrees(value);
    }

    @Override
    public @Nullable ObjectProperty getProperty(final @NotNull String name) {
        return entries.get(name);
    }

    @Override
    public boolean set(final @NotNull String name, final @Nullable Value value) {
        if (frozen || value == null) {
            return false;
        }
        entries.put(name, ObjectProperty.property(value, true));
        return true;
    }

    @Override
    public @NotNull Map<String, ObjectProperty> entries() {
        return Collections.unmodifiableMap(entries);
    }
}
