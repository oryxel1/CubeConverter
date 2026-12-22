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

import java.util.ArrayList;
import java.util.List;

/** A vertical atlas animation. An omitted frame list uses the whole strip. */
public record Flipbook(String tile, int atlasIndex, int variant, String path, int ticks, boolean blend,
                       List<Integer> frames, int count) {
    public Flipbook {
        frames = List.copyOf(frames);
        if (tile.isBlank() || path.isBlank() || ticks <= 0 || count < 0 || atlasIndex < 0 || variant < 0
                || frames.stream().anyMatch(i -> i < 0) || count > 0 && !frames.isEmpty())
            throw new IllegalArgumentException("Invalid flipbook");
    }

    public static Flipbook read(JsonObject tile) {
        var frames = new ArrayList<Integer>();
        int count = 0;
        if (tile.get("frames") instanceof JsonArray indices) {
            for (var index : indices) frames.add(index.getAsBigDecimal().intValueExact());
        } else count = number(tile, "frames", 0);
        return new Flipbook(tile.get("atlas_tile").getAsString(), number(tile, "atlas_index", 0),
                number(tile, "atlas_tile_variant", 0), tile.get("flipbook_texture").getAsString(),
                number(tile, "ticks_per_frame", 1), !tile.has("blend_frames") || tile.get("blend_frames").getAsBoolean(),
                frames, count);
    }

    private static int number(JsonObject tile, String name, int fallback) {
        return tile.has(name) ? tile.get(name).getAsBigDecimal().intValueExact() : fallback;
    }

    public boolean fits(int width, int height) {
        if (width <= 0 || height <= width || height % width != 0) return false;
        int available = height / width;
        return count <= available && frames.stream().allMatch(index -> index < available);
    }
}
