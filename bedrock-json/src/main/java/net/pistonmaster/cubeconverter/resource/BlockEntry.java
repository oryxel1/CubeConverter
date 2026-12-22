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
import net.pistonmaster.cubeconverter.codec.JsonDecoder;

import java.util.Map;

import static net.pistonmaster.cubeconverter.codec.JsonCodecs.*;

/** blocks.json keeps names as authored. A single value applies to all faces. */
public record BlockEntry(String sound, Map<String, String> textures, Map<String, String> carriedTextures,
                              Map<String, Boolean> isotropic, Float ambientOcclusionExponent, JsonObject source) {
    private static <T> JsonDecoder<Map<String, T>> faces(JsonDecoder<T> value) {
        return value.members().when(JsonElement::isJsonObject, in -> Map.of("*", value.decode(in)));
    }

    private static final JsonDecoder<Map<String, String>> TEXTURES = faces(TEXT);
    private static final JsonDecoder<Map<String, Boolean>> ISOTROPIC = faces(v -> v.value().getAsBoolean());

    public static final JsonDecoder<BlockEntry> DECODER = JsonDecoder.object(in -> new BlockEntry(
            in.text("sound"),
            in.get("textures", TEXTURES, Map.of()), in.get("carried_textures", TEXTURES, Map.of()),
            in.get("isotropic", ISOTROPIC, Map.of()),
            in.get("ambient_occlusion_exponent", NUMBER, null), in.object()));

    public static final JsonDecoder<Map<String, BlockEntry>> RECOVERING_DOCUMENT =
            DECODER.recoveringMembers(key -> !key.equals("format_version"));
    public static final JsonDecoder<Map<String, BlockEntry>> DOCUMENT = DECODER.members(key -> !key.equals("format_version"));

    public static Map<String, BlockEntry> read(JsonObject document) { return DOCUMENT.decode(document); }

    public static BlockEntry readEntry(JsonObject block) { return DECODER.decode(block); }
}
