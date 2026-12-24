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

import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;

import java.util.List;
import java.util.Optional;
import java.util.function.IntUnaryOperator;
import java.util.function.ToIntFunction;

import static net.pistonmaster.cubeconverter.resource.BedrockCodecs.*;

/** One sound_definitions.json entry with the effective positional flag of each sample. */
public record SoundDefinition(String category, String subtitle, Float minDistance, Float maxDistance,
                              List<Sample> samples, boolean legacyMaxDistance, Float volume, Float pitch) {
    public SoundDefinition(String category, String subtitle, Float minDistance, Float maxDistance,
                           List<Sample> samples, boolean legacyMaxDistance) {
        this(category, subtitle, minDistance, maxDistance, samples, legacyMaxDistance, null, null);
    }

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

    private static final JsonDecoder<Float> GAIN = SOUND_FLOAT.nullOrMissing(1F);
    private static final JsonDecoder<Boolean> ENABLED = SOUND_BOOLEAN.nullOrMissing(true);
    private static final JsonDecoder<List<JsonInput>> VALUES = JsonCodecs.INPUT.values(UTF8_ORDER);

    public static final JsonDecoder<SoundDefinition> DECODER = in -> {
        String category = in.get("category", SOUND_STRING, null);
        String group = category == null ? "" : BedrockNames.lowercase(category);
        return new SoundDefinition(category, in.get("subtitle", SOUND_STRING, null),
                in.get("min_distance", SOUND_FLOAT, null), in.get("max_distance", SOUND_FLOAT, null),
                samples(!group.equals("music") && !group.equals("ui")).decode(in.field("sounds")),
                in.get("__use_legacy_max_distance", SOUND_BOOLEAN, false),
                in.get("volume", SOUND_FLOAT, null), in.get("pitch", SOUND_FLOAT, null));
    };

    public static SoundDefinition read(JsonObject definition) { return DECODER.decode(definition); }

    // The native iterator visits object members in UTF-8 order. Only an explicit is3D changes the next default.
    private static JsonDecoder<List<Sample>> samples(boolean positional) {
        return JsonDecoder.scan(VALUES, () -> positional, SoundDefinition::sample, Sample::positional);
    }

    // A bad sample in one server event must not disable other samples or the rest of the catalog.
    static List<Sample> playableSamples(JsonObject source, String category) {
        boolean positional = !"music".equalsIgnoreCase(category) && !"ui".equalsIgnoreCase(category);
        return JsonDecoder.scan(VALUES, () -> positional, (state, item) -> {
            try {
                return sample(state, item).filter(value -> !value.name().isEmpty());
            } catch (IllegalArgumentException invalid) {
                return Optional.<Sample>empty();
            }
        }, Sample::positional).decode(source.get("sounds"));
    }

    private static Optional<Sample> sample(boolean positional, JsonInput item) {
        if (item.value() instanceof JsonPrimitive name && name.isString())
            return Optional.of(new Sample(name.getAsString(), 1, 1, 1, false, positional, false, false));
        if (!item.value().isJsonObject()) return Optional.empty();
        return Optional.of(new Sample(item.get("name", SOUND_STRING, ""), item.get("volume", GAIN, 1F),
                item.get("pitch", GAIN, 1F), item.get("weight", SOUND_INTEGER, 1),
                item.get("stream", SOUND_BOOLEAN, false), SOUND_BOOLEAN.nullOrMissing(positional).decode(item.field("is3D")),
                item.get("interruptible", ENABLED, true), item.get("allow_concurrent_streaming", ENABLED, true)));
    }

    public Sample select(IntUnaryOperator random) {
        return select(samples, Sample::weight, random);
    }

    /** Draw once in [0,total). No playable samples means no draw and a null result. */
    public static <T> T select(List<T> samples, ToIntFunction<T> weight, IntUnaryOperator random) {
        return WeightedSelection.select(samples, weight, random);
    }
}
