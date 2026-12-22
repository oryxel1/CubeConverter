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
import java.util.function.IntUnaryOperator;
import java.util.function.ToIntFunction;

/** One sound_definitions.json entry. Playback and category defaults belong to the host. */
public record SoundDefinition(String category, String subtitle, Float minDistance, Float maxDistance,
                              List<Sample> samples) {
    public record Sample(String name, float volume, float pitch, int weight, boolean stream, Boolean positional) {}

    public SoundDefinition {
        samples = List.copyOf(samples);
    }

    public static SoundDefinition read(JsonObject entry) {
        var samples = new ArrayList<Sample>();
        if (entry.has("sounds")) for (var value : entry.getAsJsonArray("sounds")) {
            if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
                samples.add(new Sample(value.getAsString(), 1, 1, 1, false, null));
            } else {
                var object = value.getAsJsonObject();
                int weight = object.has("weight") ? object.get("weight").getAsBigDecimal().intValueExact() : 1;
                if (weight < 0) throw new IllegalArgumentException("Negative sound weight");
                samples.add(new Sample(object.get("name").getAsString(), number(object.get("volume"), 1F),
                        number(object.get("pitch"), 1F), weight, object.has("stream") && object.get("stream").getAsBoolean(),
                        object.has("is3D") ? object.get("is3D").getAsBoolean() : null));
            }
        }
        return new SoundDefinition(text(entry, "category"), text(entry, "subtitle"),
                number(entry.get("min_distance"), null), number(entry.get("max_distance"), null), samples);
    }

    private static String text(JsonObject object, String field) {
        return object.has(field) ? object.get(field).getAsString() : null;
    }

    private static Float number(JsonElement element, Float fallback) {
        if (element == null) return fallback;
        float value = element.getAsFloat();
        if (!Float.isFinite(value)) throw new IllegalArgumentException("Non-finite sound parameter");
        return value;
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
