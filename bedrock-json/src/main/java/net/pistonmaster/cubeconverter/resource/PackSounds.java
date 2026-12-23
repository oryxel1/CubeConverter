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

import com.google.gson.JsonObject;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Resolved sound catalogs and event bindings. A silent binding still overrides a lower layer. */
public final class PackSounds {
    public record Definition(PackResources.Layer layer, String category, JsonObject source) {
        public SoundDefinition definition() { return SoundDefinition.read(source); }

        /** Check the host limit before decoding or sorting an object-form sample list. */
        public List<SoundDefinition.Sample> samples(int maxSamples) {
            var samples = source.get("sounds");
            if (samples == null) return List.of();
            int size = samples.isJsonArray() ? samples.getAsJsonArray().size()
                    : samples.isJsonObject() ? samples.getAsJsonObject().size() : 0;
            return size == 0 || size > maxSamples ? List.of() : SoundDefinition.playableSamples(source, category);
        }
    }

    private final Map<String, Definition> definitions;
    private final Map<String, SoundEvents.Sound> individual;
    private final Map<String, SoundEvents.Sound> named;
    private final Map<String, SoundEvents.Event> defaults;
    private final Map<String, Map<String, SoundEvents.Event>> entities;
    private final Map<String, Map<String, SoundEvents.Event>> blocks;

    private PackSounds(Builder builder) {
        definitions = Collections.unmodifiableMap(builder.definitions);
        individual = Collections.unmodifiableMap(builder.individual);
        named = Collections.unmodifiableMap(builder.named);
        defaults = Collections.unmodifiableMap(builder.defaults);
        entities = freeze(builder.entities);
        blocks = freeze(builder.blocks);
    }

    private static Map<String, Map<String, SoundEvents.Event>> freeze(Map<String, Map<String, SoundEvents.Event>> events) {
        events.replaceAll((id, group) -> Collections.unmodifiableMap(group));
        return Collections.unmodifiableMap(events);
    }

    public Map<String, Definition> definitions() { return definitions; }
    public Map<String, SoundEvents.Sound> individual() { return individual; }
    public Map<String, SoundEvents.Sound> named() { return named; }
    public Map<String, SoundEvents.Event> defaults() { return defaults; }
    public Map<String, Map<String, SoundEvents.Event>> entities() { return entities; }
    public Map<String, Map<String, SoundEvents.Event>> blocks() { return blocks; }

    static final class Builder {
        private final Map<String, Definition> definitions = new LinkedHashMap<>();
        private final Map<String, SoundEvents.Sound> individual = new LinkedHashMap<>();
        private final Map<String, SoundEvents.Sound> named = new LinkedHashMap<>();
        private final Map<String, SoundEvents.Event> defaults = new LinkedHashMap<>();
        private final Map<String, Map<String, SoundEvents.Event>> entities = new LinkedHashMap<>();
        private final Map<String, Map<String, SoundEvents.Event>> blocks = new LinkedHashMap<>();

        void definition(PackResources.Layer layer, ResourceLibrary.SoundEntry entry) {
            definitions.put(entry.name(), new Definition(layer, entry.category(), entry.source()));
        }

        void add(SoundEvents sounds) {
            individual.putAll(sounds.individual());
            named.putAll(sounds.named());
            add(sounds.regular());
            add(sounds.interactive());
        }

        private void add(SoundEvents.Groups group) {
            merge(defaults, group.defaults());
            group.entities().forEach((id, events) -> merge(entities.computeIfAbsent(
                    BedrockCodecs.Identifier.parse(id).toString(), key -> new LinkedHashMap<>()), events));
            group.blocks().forEach((id, events) -> merge(blocks.computeIfAbsent(id, key -> new LinkedHashMap<>()), events));
        }

        private static void merge(Map<String, SoundEvents.Event> target, Map<String, SoundEvents.Event> events) {
            events.forEach((name, event) -> target.merge(name, event, (lower, upper) -> {
                if (upper.surfaces().isEmpty()) return upper;
                var surfaces = new LinkedHashMap<>(lower.surfaces());
                surfaces.putAll(upper.surfaces());
                return new SoundEvents.Event(upper.fallback() == null ? lower.fallback() : upper.fallback(),
                        Collections.unmodifiableMap(surfaces));
            }));
        }

        PackSounds build() { return new PackSounds(this); }
    }
}
