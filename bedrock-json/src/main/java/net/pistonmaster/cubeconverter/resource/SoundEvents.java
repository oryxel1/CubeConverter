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
package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import static net.pistonmaster.cubeconverter.resource.Fields.*;

/** sounds.json. Interactive events retain per-surface alternatives and explicit silence. */
public record SoundEvents(Map<String, Sound> individual, Map<String, Sound> named, Groups regular, Groups interactive) {
    public record Range(float min, float max) {}
    public record Sound(String name, Range volume, Range pitch) {
        public static Sound read(JsonElement value) {
            return sound(value, new JsonObject());
        }
    }
    public record Event(Sound fallback, Map<String, Sound> surfaces) {
        public Sound select(String surface) {
            return surface == null ? fallback : surfaces.getOrDefault(surface, fallback);
        }
    }
    public record Groups(Map<String, Event> defaults, Map<String, Map<String, Event>> entities,
                         Map<String, Map<String, Event>> blocks) {}

    public static SoundEvents read(JsonObject root) {
        return new SoundEvents(map(object(object(root, "individual_event_sounds"), "events"), Sound::read),
                map(object(object(root, "individual_named_sounds"), "sounds"), Sound::read),
                groups(root, false), groups(object(root, "interactive_sounds"), true));
    }

    private static Groups groups(JsonObject root, boolean interactive) {
        var entities = object(root, "entity_sounds");
        var defaults = object(entities, "defaults");
        return new Groups(events(defaults, interactive), map(object(entities, "entities"), v -> {
            var entity = v.getAsJsonObject().deepCopy();
            inherit(entity, defaults);
            return events(entity, interactive);
        }), map(object(root, "block_sounds"), v -> events(v.getAsJsonObject(), false)));
    }

    private static void inherit(JsonObject target, JsonObject defaults) {
        for (var entry : defaults.entrySet()) {
            var current = target.get(entry.getKey());
            if (current == null) target.add(entry.getKey(), entry.getValue());
            else if (current instanceof JsonObject child && entry.getValue() instanceof JsonObject parent)
                inherit(child, parent);
        }
    }

    private static Map<String, Event> events(JsonObject group, boolean interactive) {
        return map(object(group, "events"), value -> {
            if (interactive && value instanceof JsonObject choices && !choices.has("sound")) {
                var surfaces = new LinkedHashMap<>(map(choices, v -> sound(v, group)));
                return new Event(surfaces.remove("default"), Collections.unmodifiableMap(surfaces));
            }
            return new Event(sound(value, group), Map.of());
        });
    }

    private static Sound sound(JsonElement value, JsonObject group) {
        var entry = value.isJsonObject() ? value.getAsJsonObject() : new JsonObject();
        String name = value.isJsonPrimitive() ? value.getAsString() : text(entry, "sound");
        return new Sound(name, range(entry.has("volume") ? entry.get("volume") : group.get("volume")),
                range(entry.has("pitch") ? entry.get("pitch") : group.get("pitch")));
    }

    private static Range range(JsonElement value) {
        if (value == null) return new Range(1, 1);
        if (!value.isJsonArray()) return new Range(value.getAsFloat(), value.getAsFloat());
        var values = value.getAsJsonArray();
        if (values.size() != 2) throw new IllegalArgumentException("Expected a sound range");
        return new Range(values.get(0).getAsFloat(), values.get(1).getAsFloat());
    }
}
