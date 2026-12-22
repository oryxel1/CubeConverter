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

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;

import java.util.ArrayList;
import java.util.List;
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

    private static final JsonDecoder<String> NAME = in -> string(in.value());
    private static final JsonDecoder<Float> DISTANCE = JsonDecoder.of(in -> scalar(in.value(), 0));

    public static final JsonDecoder<SoundDefinition> DECODER = in -> {
        String category = in.get("category", NAME, null);
        String group = category == null ? "" : BedrockNames.lowercase(category);
        var samples = new Samples(!group.equals("music") && !group.equals("ui"));
        return new SoundDefinition(category, in.get("subtitle", NAME, null),
                in.get("min_distance", DISTANCE, null), in.get("max_distance", DISTANCE, null),
                samples.decode(in.field("sounds")), bool(in.raw("__use_legacy_max_distance"), false));
    };

    public static SoundDefinition read(JsonObject definition) { return DECODER.decode(definition); }

    private record Samples(boolean initial) implements JsonDecoder<List<Sample>> {
        public List<Sample> decode(JsonInput in) {
            var samples = new ArrayList<Sample>();
            boolean positional = initial;
            for (var item : sampleValues(in)) {
                if (item.value().isJsonPrimitive() && item.value().getAsJsonPrimitive().isString()) {
                    samples.add(new Sample(NAME.decode(item), 1, 1, 1, false, positional, false, false));
                } else if (item.value().isJsonObject()) {
                    // The native reader carries each object's is3D value into the next sample.
                    positional = bool(item.raw("is3D"), positional);
                    samples.add(new Sample(item.get("name", NAME, ""), item.get("volume", GAIN, 1F),
                            item.get("pitch", GAIN, 1F), item.get("weight", WEIGHT, 1), bool(item.raw("stream"), false),
                            positional, bool(item.raw("interruptible"), true), bool(item.raw("allow_concurrent_streaming"), true)));
                }
            }
            return samples;
        }
    }

    private static final JsonDecoder<Float> GAIN = JsonDecoder.of(in -> scalar(in.value(), 1));
    private static final JsonDecoder<Integer> WEIGHT = JsonDecoder.of(in -> integer(in.value(), 1));

    /**
     * The 1.26.60.5 reader walks {@code sounds} with its JSON value iterator. Arrays yield their
     * elements, objects yield member values in byte-ordered key order, and scalars yield nothing.
     */
    private static List<JsonInput> sampleValues(JsonInput in) {
        if (in.value() instanceof JsonObject object)
            return object.keySet().stream().sorted(SoundDefinition::compareKeys).map(in::field).toList();
        return in.value() instanceof JsonArray ? JsonCodecs.INPUT.list().decode(in) : List.of();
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

    public Sample select(IntUnaryOperator random) {
        return select(samples, Sample::weight, random);
    }

    /** Draw once in [0,total). No playable samples means no draw and a null result. */
    public static <T> T select(List<T> samples, ToIntFunction<T> weight, IntUnaryOperator random) {
        return WeightedSelection.select(samples, weight, random);
    }
}
