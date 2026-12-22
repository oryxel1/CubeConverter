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
import java.util.function.Function;

import static net.pistonmaster.cubeconverter.resource.Fields.*;

/** blocks.json keeps names as authored. A single value applies to all faces. */
public record BlockEntry(String sound, Map<String, String> textures, Map<String, String> carriedTextures,
                              Map<String, Boolean> isotropic, Float ambientOcclusionExponent, JsonObject source) {
    public static Map<String, BlockEntry> read(JsonObject document) {
        var blocks = new LinkedHashMap<String, BlockEntry>();
        document.entrySet().forEach(entry -> {
            if (entry.getKey().equals("format_version")) return;
            blocks.put(entry.getKey(), readEntry(entry.getValue().getAsJsonObject()));
        });
        return Collections.unmodifiableMap(blocks);
    }

    public static BlockEntry readEntry(JsonObject block) {
        return new BlockEntry(text(block, "sound"),
                faces(block.get("textures"), JsonElement::getAsString),
                faces(block.get("carried_textures"), JsonElement::getAsString),
                faces(block.get("isotropic"), JsonElement::getAsBoolean),
                number(block, "ambient_occlusion_exponent"), block);
    }

    private static <T> Map<String, T> faces(JsonElement value, Function<JsonElement, T> decode) {
        if (value == null) return Map.of();
        return value.isJsonObject() ? map(value.getAsJsonObject(), decode) : Map.of("*", decode.apply(value));
    }
}
