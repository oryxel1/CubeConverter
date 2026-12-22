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
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntUnaryOperator;

/** An item or terrain atlas. Indexed textures and weighted alternatives are separate dimensions. */
public record TextureAtlas(String name, Map<String, Tile> tiles) {
    public TextureAtlas {
        tiles = Collections.unmodifiableMap(new LinkedHashMap<>(tiles));
    }

    public record Variation(String path, int weight) {
        public BedrockCodecs.ResourcePath resourcePath() { return new BedrockCodecs.ResourcePath(path); }
    }

    public record Tile(boolean indexed, List<List<Variation>> variants) {
        public Tile {
            variants = variants.stream().map(List::copyOf).toList();
        }

        public List<Variation> choices(int index) {
            if (index < 0 || variants.isEmpty() || indexed && index >= variants.size()) return List.of();
            return variants.get(indexed ? index : 0);
        }

        public Variation select(int index, IntUnaryOperator random) {
            return WeightedSelection.select(choices(index), Variation::weight, random);
        }

        /** Deterministic path for consumers that do not randomize texture variations. */
        public String path(int index) {
            var choices = choices(index);
            return choices.isEmpty() ? null : choices.get(0).path();
        }
    }

    private static final JsonDecoder<List<Variation>> VARIATION = JsonDecoder.of(in -> {
        boolean object = in.value() instanceof JsonObject;
        var path = object ? in.raw("path") : in.value();
        int weight = object ? in.get("weight", value -> value.value().getAsBigDecimal().intValueExact(), 1) : 1;
        return path instanceof JsonPrimitive text && text.isString() && weight >= 0
                ? List.of(new Variation(text.getAsString(), weight)) : List.of();
    });
    private static final JsonDecoder<List<Variation>> CHOICES = in ->
            in.value() instanceof JsonObject && in.raw("variations") instanceof JsonArray
                    ? in.get("variations", JsonDecoder.flatten(VARIATION)) : VARIATION.decode(in);
    private static final JsonDecoder<Tile> TILE = in ->
            new Tile(in.raw("textures") instanceof JsonArray, in.get("textures", CHOICES.singleOrList()));

    public static final JsonDecoder<TextureAtlas> DECODER = in -> {
        var data = in.objectOrEmpty("texture_data");
        return new TextureAtlas(in.text("texture_name"), TILE.members(key ->
                data.raw(key) instanceof JsonObject tile && tile.has("textures")).decode(data));
    };

    public static TextureAtlas read(JsonObject document) { return DECODER.decode(document); }

    public static Tile readTile(JsonObject entry) { return entry.has("textures") ? TILE.decode(entry) : null; }
}
