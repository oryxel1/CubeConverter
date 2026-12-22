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

import java.util.ArrayList;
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

    public record Variation(String path, int weight) {}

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

    public static TextureAtlas read(JsonObject document) {
        var tiles = new LinkedHashMap<String, Tile>();
        var data = document.getAsJsonObject("texture_data");
        if (data != null) data.entrySet().forEach(entry -> {
            if (!entry.getValue().isJsonObject()) return;
            var tile = readTile(entry.getValue().getAsJsonObject());
            if (tile != null) tiles.put(entry.getKey(), tile);
        });
        return new TextureAtlas(document.has("texture_name") ? document.get("texture_name").getAsString() : null, tiles);
    }

    public static Tile readTile(JsonObject entry) {
        var textures = entry.get("textures");
        if (textures == null) return null;
        var variants = new ArrayList<List<Variation>>();
        if (textures.isJsonArray()) {
            for (var texture : textures.getAsJsonArray()) variants.add(choices(texture));
        } else variants.add(choices(textures));
        return new Tile(textures.isJsonArray(), variants);
    }

    private static List<Variation> choices(JsonElement texture) {
        var result = new ArrayList<Variation>();
        if (texture instanceof JsonObject object && object.get("variations") instanceof JsonArray values) {
            for (var value : values) add(result, value);
        } else add(result, texture);
        return result;
    }

    private static void add(List<Variation> result, JsonElement value) {
        var path = value;
        int weight = 1;
        if (value instanceof JsonObject object) {
            path = object.get("path");
            if (object.has("weight")) weight = object.get("weight").getAsBigDecimal().intValueExact();
        }
        if (path != null && path.isJsonPrimitive() && path.getAsJsonPrimitive().isString() && weight >= 0)
            result.add(new Variation(path.getAsString(), weight));
    }
}
