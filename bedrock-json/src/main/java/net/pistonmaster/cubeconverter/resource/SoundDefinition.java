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

package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.IntUnaryOperator;
import java.util.function.ToIntFunction;

/** One sound_definitions.json entry with the effective positional flag of each sample. */
public record SoundDefinition(String category, String subtitle, Float minDistance, Float maxDistance,
                              List<Sample> samples, boolean legacyMaxDistance) {
    public record Sample(String name, float volume, float pitch, int weight, boolean stream, Boolean positional,
                         boolean interruptible, boolean concurrent) {
        public Sample(String name, float volume, float pitch, int weight, boolean stream, Boolean positional) {
            this(name, volume, pitch, weight, stream, positional, true, true);
        }
    }

    public SoundDefinition(String category, String subtitle, Float minDistance, Float maxDistance, List<Sample> samples) {
        this(category, subtitle, minDistance, maxDistance, samples, false);
    }

    public SoundDefinition {
        samples = List.copyOf(samples);
    }

    public static SoundDefinition read(JsonObject definition) {
        final String category = string(definition.get("category"));
        boolean positional = !asciiEquals(category, "music") && !asciiEquals(category, "ui");
        final List<Sample> samples = new ArrayList<>();
        for (final JsonElement value : sampleValues(definition.get("sounds"))) {
            if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
                samples.add(new Sample(string(value), 1, 1, 1, false, positional, false, false));
            } else if (value.isJsonObject()) {
                final JsonObject sample = value.getAsJsonObject();
                // The native reader carries each object's is3D value into the next sample.
                positional = bool(sample.get("is3D"), positional);
                samples.add(new Sample(
                        string(sample.get("name")),
                        scalar(sample.get("volume"), 1),
                        scalar(sample.get("pitch"), 1),
                        integer(sample.get("weight"), 1),
                        bool(sample.get("stream"), false),
                        positional,
                        bool(sample.get("interruptible"), true),
                        bool(sample.get("allow_concurrent_streaming"), true)));
            }
            // Native skips null, numeric, boolean and nested array values.
        }
        return new SoundDefinition(definition.has("category") ? category : null,
                definition.has("subtitle") ? string(definition.get("subtitle")) : null,
                definition.has("min_distance") ? scalar(definition.get("min_distance"), 0) : null,
                definition.has("max_distance") ? scalar(definition.get("max_distance"), 0) : null,
                samples, bool(definition.get("__use_legacy_max_distance"), false));
    }

    /**
     * The 1.26.60.5 reader walks {@code sounds} with its JSON value iterator. Arrays yield their
     * elements, objects yield member values in byte-ordered key order, and scalars yield nothing.
     */
    private static List<JsonElement> sampleValues(final JsonElement declared) {
        if (declared == null) return List.of();
        if (declared.isJsonArray()) {
            return declared.getAsJsonArray().asList();
        }
        if (!declared.isJsonObject()) return List.of();
        final var members = new ArrayList<>(declared.getAsJsonObject().entrySet());
        members.sort(Map.Entry.comparingByKey(SoundDefinition::compareKeys));
        return members.stream().map(Map.Entry::getValue).toList();
    }

    // UTF-8 byte order is Unicode code point order. UTF-16 puts surrogate pairs before U+E000.
    private static int compareKeys(String left, String right) {
        int i = 0;
        while (i < left.length() && i < right.length()) {
            int a = left.codePointAt(i);
            int b = right.codePointAt(i);
            if (a != b) return Integer.compare(a, b);
            i += Character.charCount(a);
        }
        return Integer.compare(left.length(), right.length());
    }

    private static String string(final JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString())
            return "";
        return value.getAsString();
    }

    private static float scalar(final JsonElement value, final float fallback) {
        if (value == null || value.isJsonNull()) return fallback;
        if (!value.isJsonPrimitive()) return 0;
        final var primitive = value.getAsJsonPrimitive();
        if (primitive.isBoolean()) return primitive.getAsBoolean() ? 1 : 0;
        if (!primitive.isNumber()) return 0;
        final float number = primitive.getAsFloat();
        if (!Float.isFinite(number)) throw new IllegalArgumentException("Non-finite Bedrock sound parameter");
        return number;
    }

    private static int integer(final JsonElement value, final int fallback) {
        if (value == null || value.isJsonNull()) return fallback;
        if (!value.isJsonPrimitive()) return 0;
        final var primitive = value.getAsJsonPrimitive();
        if (primitive.isBoolean()) return primitive.getAsBoolean() ? 1 : 0;
        if (!primitive.isNumber()) return 0;
        final double number = primitive.getAsDouble();
        if (!Double.isFinite(number) || number < Integer.MIN_VALUE || number > Integer.MAX_VALUE)
            throw new IllegalArgumentException("Bedrock sound weight exceeds the limit");
        return (int) number;
    }

    private static boolean bool(final JsonElement value, final boolean fallback) {
        if (value == null || value.isJsonNull()) return fallback;
        if (value.isJsonArray()) return !value.getAsJsonArray().isEmpty();
        if (value.isJsonObject()) return !value.getAsJsonObject().isEmpty();
        final var primitive = value.getAsJsonPrimitive();
        if (primitive.isBoolean()) return primitive.getAsBoolean();
        if (primitive.isNumber()) return primitive.getAsDouble() != 0;
        return !primitive.getAsString().isEmpty();
    }

    private static boolean asciiEquals(final String value, final String lower) {
        if (value.length() != lower.length()) return false;
        for (int index = 0; index < value.length(); index++) {
            final char c = value.charAt(index);
            if ((c >= 'A' && c <= 'Z' ? c + ('a' - 'A') : c) != lower.charAt(index)) return false;
        }
        return true;
    }

    public Sample select(IntUnaryOperator random) {
        return select(samples, Sample::weight, random);
    }

    /** Draw once in [0,total). No playable samples means no draw and a null result. */
    public static <T> T select(List<T> samples, ToIntFunction<T> weight, IntUnaryOperator random) {
        long total = 0;
        for (var sample : samples) {
            int amount = weight.applyAsInt(sample);
            if (amount < 0) throw new IllegalArgumentException("Negative sound weight");
            total += amount;
        }
        if (total == 0) return null;
        if (total > Integer.MAX_VALUE) throw new IllegalArgumentException("Sound weight overflow");
        int draw = random.applyAsInt((int) total);
        if (draw < 0 || draw >= total) throw new IllegalArgumentException("Invalid sound draw");
        for (var sample : samples) {
            draw -= weight.applyAsInt(sample);
            if (draw < 0) return sample;
        }
        throw new IllegalArgumentException("Inconsistent sound weights");
    }
}
