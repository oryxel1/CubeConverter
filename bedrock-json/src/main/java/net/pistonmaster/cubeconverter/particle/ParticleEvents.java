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
import com.google.gson.JsonPrimitive;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;
import net.pistonmaster.cubeconverter.resource.BedrockCodecs;

import java.util.Comparator;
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
            return actions.has("sound_effect") ? JsonInput.root(actions).field("sound_effect").get("event_name", NAME) : null;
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
        var reader = new Reader(maxNodes);
        JsonDecoder<Event> event = in -> reader.read(in, maxDepth);
        return event.members().decode(definitions);
    }

    private static final class Reader {
        private int remaining;
        Reader(int remaining) { this.remaining = remaining; }

        Event read(JsonInput value, int depth) {
            if (depth < 0 || remaining-- <= 0) throw new IllegalArgumentException("Particle event budget exceeded");
            JsonDecoder<Event> child = in -> read(in, depth - 1);
            var sequence = value.list("sequence", child);
            var randomize = value.list("randomize", in -> {
                float weight = in.get("weight", BedrockCodecs.WEIGHT, 1F);
                return new Weighted(weight, child.decode(in));
            });
            float total = 0;
            for (var option : randomize) total += option.weight();
            if (!Float.isFinite(total)) throw value.expected("finite total weight");
            return new Event(sequence, randomize, total, value.object());
        }
    }

    public record Timed(String key, float seconds, List<String> names) {}
    public record Lifetime(List<String> creation, List<String> expiration, List<Timed> timeline) {}

    private static final JsonDecoder<String> NAME = JsonCodecs.STRING.nonEmpty();
    private static final JsonDecoder<List<String>> NAMES = NAME.singleOrList();
    private static final JsonDecoder<List<Timed>> TIMELINE = JsonCodecs.INPUT.entries((key, in) ->
            new Timed(key, BedrockCodecs.TIME.decode(in.withValue(new JsonPrimitive(key))), NAMES.decode(in)));

    public static final JsonDecoder<Lifetime> LIFETIME = in -> new Lifetime(
            in.get("creation_event", NAMES, List.of()), in.get("expiration_event", NAMES, List.of()),
            in.get("timeline", TIMELINE, List.of()).stream().sorted(Comparator.comparingDouble(Timed::seconds)).toList());

    public static Lifetime lifetime(JsonObject value) { return LIFETIME.decode(value); }

    public static List<String> names(JsonElement value) { return value == null ? List.of() : NAMES.decode(value); }
}
