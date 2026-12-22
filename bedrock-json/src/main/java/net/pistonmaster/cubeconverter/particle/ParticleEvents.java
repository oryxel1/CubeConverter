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

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Authored actions and triggers. The host decides when to dispatch and how to bind expressions. */
public final class ParticleEvents {
    private ParticleEvents() {}

    public record Spawn(String effect, String type, JsonElement initialization) {}
    public record Weighted(float weight, Event event) {}
    public record Event(List<Event> sequence, List<Weighted> randomize, float totalWeight, JsonObject actions) {
        public Spawn spawn() {
            if (!actions.has("particle_effect")) return null;
            var effect = actions.getAsJsonObject("particle_effect");
            return new Spawn(effect.get("effect").getAsString(), effect.get("type").getAsString(),
                    effect.get("pre_effect_expression"));
        }

        public String sound() {
            return actions.has("sound_effect") ? name(actions.getAsJsonObject("sound_effect").get("event_name")) : null;
        }

        public JsonElement expression() { return actions.get("expression"); }

        /** Choose from the weighted children using a draw in [0,1). */
        public Event choose(float draw) {
            if (!(draw >= 0 && draw < 1)) throw new IllegalArgumentException("Invalid event draw");
            float remaining = draw * totalWeight;
            for (var option : randomize) {
                if (remaining < option.weight()) return option.event();
                remaining -= option.weight();
            }
            return null;
        }
    }

    public static Map<String, Event> read(JsonObject definitions) {
        return read(definitions, Integer.MAX_VALUE, Integer.MAX_VALUE);
    }

    public static Map<String, Event> read(JsonObject definitions, int maxDepth, int maxNodes) {
        var result = new LinkedHashMap<String, Event>();
        var reader = new Reader(maxNodes);
        definitions.entrySet().forEach(entry -> result.put(entry.getKey(), reader.read(entry.getValue(), maxDepth)));
        return Collections.unmodifiableMap(result);
    }

    private static final class Reader {
        private int remaining;
        Reader(int remaining) { this.remaining = remaining; }

        Event read(JsonElement value, int depth) {
            if (depth < 0 || remaining-- <= 0) throw new IllegalArgumentException("Particle event budget exceeded");
            var object = value.getAsJsonObject();
            var sequence = new ArrayList<Event>();
            if (object.has("sequence")) for (var child : object.getAsJsonArray("sequence"))
                sequence.add(read(child, depth - 1));
            var randomize = new ArrayList<Weighted>();
            float total = 0;
            if (object.has("randomize")) for (var child : object.getAsJsonArray("randomize")) {
                var fields = child.getAsJsonObject();
                float weight = fields.has("weight") ? fields.get("weight").getAsFloat() : 1;
                total += weight;
                if (weight < 0 || !Float.isFinite(total)) throw new IllegalArgumentException("Invalid particle event weight");
                randomize.add(new Weighted(weight, read(child, depth - 1)));
            }
            return new Event(List.copyOf(sequence), List.copyOf(randomize), total, object);
        }
    }

    public record Timed(String key, float seconds, List<String> names) {}
    public record Lifetime(List<String> creation, List<String> expiration, List<Timed> timeline) {}

    public static Lifetime lifetime(JsonObject value) {
        var times = new ArrayList<Timed>();
        if (value.has("timeline")) for (var entry : value.getAsJsonObject("timeline").entrySet()) {
            float seconds = Float.parseFloat(entry.getKey());
            if (!Float.isFinite(seconds) || seconds < 0) throw new IllegalArgumentException("Invalid event time");
            times.add(new Timed(entry.getKey(), seconds, names(entry.getValue())));
        }
        times.sort(Comparator.comparingDouble(Timed::seconds));
        return new Lifetime(names(value.get("creation_event")), names(value.get("expiration_event")), List.copyOf(times));
    }

    public static List<String> names(JsonElement value) {
        if (value == null) return List.of();
        if (!value.isJsonArray()) return List.of(name(value));
        var names = new ArrayList<String>();
        for (var event : value.getAsJsonArray()) names.add(name(event));
        return List.copyOf(names);
    }

    private static String name(JsonElement value) {
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString() || value.getAsString().isEmpty())
            throw new IllegalArgumentException("Invalid particle event name");
        return value.getAsString();
    }
}
