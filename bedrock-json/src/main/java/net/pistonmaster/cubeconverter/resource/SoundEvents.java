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

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;
import net.pistonmaster.cubeconverter.codec.MergeSchema;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import static net.pistonmaster.cubeconverter.codec.JsonCodecs.TEXT;

/** sounds.json. Interactive events retain per-surface alternatives and explicit silence. */
public record SoundEvents(Map<String, Sound> individual, Map<String, Sound> named, Groups regular, Groups interactive) {
    public record Range(float min, float max) {
        private void write(JsonObject target, String key) {
            if (min == max) {
                if (min != 1F) target.addProperty(key, min);
            } else {
                var range = new JsonArray(2);
                range.add(min);
                range.add(max);
                target.add(key, range);
            }
        }
    }
    public record Sound(String name, Range volume, Range pitch) {
        public Sound(String name, float minVolume, float maxVolume, float minPitch, float maxPitch) {
            this(name, new Range(minVolume, maxVolume), new Range(minPitch, maxPitch));
        }

        public boolean silent() { return name == null || name.isEmpty(); }

        public JsonObject toJson() {
            var json = new JsonObject();
            json.addProperty("sound", name);
            volume.write(json, "volume");
            pitch.write(json, "pitch");
            return json;
        }

        public static Sound read(JsonElement value) {
            return SOUND.decode(value);
        }
    }
    public record Event(Sound fallback, Map<String, Sound> surfaces) {
        public Sound select(String surface) {
            return surface == null ? fallback : surfaces.getOrDefault(surface, fallback);
        }
    }
    public record Groups(Map<String, Event> defaults, Map<String, Map<String, Event>> entities,
                         Map<String, Map<String, Event>> blocks) {}

    private static final JsonDecoder<Sound> SOUND = in -> sound(in, null);
    public static final JsonDecoder<SoundEvents> DECODER = in -> new SoundEvents(
            in.objectOrEmpty("individual_event_sounds").members("events", SOUND),
            in.objectOrEmpty("individual_named_sounds").members("sounds", SOUND),
            groups(in, false), groups(in.objectOrEmpty("interactive_sounds"), true));

    public static SoundEvents read(JsonObject root) { return DECODER.decode(root); }

    private static Groups groups(JsonInput root, boolean interactive) {
        var entities = root.objectOrEmpty("entity_sounds");
        var defaults = entities.objectOrEmpty("defaults");
        return new Groups(events(defaults, interactive), entities.members("entities", in -> {
            var entity = MergeSchema.inherit(defaults.object(), in.object());
            return events(in.withValue(entity), interactive);
        }), root.members("block_sounds", in -> events(in, false)));
    }

    private static Map<String, Event> events(JsonInput group, boolean interactive) {
        return group.members("events", value -> {
            if (interactive && value.value() instanceof JsonObject choices && !choices.has("sound")) {
                JsonDecoder<Sound> surface = in -> sound(in, group);
                var surfaces = new LinkedHashMap<>(surface.members().decode(value));
                return new Event(surfaces.remove("default"), Collections.unmodifiableMap(surfaces));
            }
            return new Event(sound(value, group), Map.of());
        });
    }

    private static final JsonDecoder<Range> RANGE =
            JsonDecoder.of(in -> in.value().getAsFloat()).rangeOrConstant(Range::new);

    private static Sound sound(JsonInput in, JsonInput group) {
        var entry = in.value().isJsonObject() ? in : JsonInput.root(new JsonObject());
        String name = in.value().isJsonPrimitive() ? TEXT.decode(in) : entry.text("sound");
        return new Sound(name, range(entry, group, "volume"), range(entry, group, "pitch"));
    }

    private static Range range(JsonInput entry, JsonInput group, String key) {
        return entry.inherited(key, RANGE, group, new Range(1, 1));
    }
}
