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
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;

import java.util.Map;

import static net.pistonmaster.cubeconverter.codec.JsonCodecs.*;

/** Authored client biome. Version selection and legacy pack layering belong to the caller. */
public record ClientBiome(String identifier, JsonObject components) {
    public static final JsonDecoder<ClientBiome> DECODER = JsonDecoder.of(input -> {
        var biome = input.field("minecraft:client_biome");
        return new ClientBiome(biome.field("description").get("identifier", STRING),
                biome.get("components", JsonInput::object, new JsonObject()));
    });

    public static ClientBiome read(JsonObject document) { return DECODER.decode(document); }

    private JsonInput component(String name) { return JsonInput.root(components).objectOrEmpty(name); }

    public String fogIdentifier() { return component("minecraft:fog_appearance").text("fog_identifier"); }
    public BedrockCodecs.Color skyRgb() { return component("minecraft:sky_color").get("sky_color", BedrockCodecs.COLOR, null); }
    public BedrockCodecs.Color waterRgb() { return component("minecraft:water_appearance").get("surface_color", BedrockCodecs.COLOR, null); }
    public String skyColor() { return component("minecraft:sky_color").text("sky_color"); }
    public String waterColor() { return component("minecraft:water_appearance").text("surface_color"); }
    public Float waterOpacity() { return component("minecraft:water_appearance").get("surface_opacity", NUMBER, null); }

    public record Legacy(JsonObject source) {
        public String fogIdentifier() { return JsonInput.root(source).text("fog_identifier"); }
        public String fogColor() { return JsonInput.root(source).text("fog_color"); }
        public String waterFogColor() { return JsonInput.root(source).text("water_fog_color"); }
        public Float waterFogDistance() { return JsonInput.root(source).get("water_fog_distance", NUMBER, null); }
        public String waterColor() { return JsonInput.root(source).text("water_surface_color"); }
        public Float waterTransparency() { return JsonInput.root(source).get("water_surface_transparency", NUMBER, null); }
        public boolean inheritFog() { return JsonInput.root(source).flag("inherit_from_prior_fog"); }
        public boolean removePriorFog() { return JsonInput.root(source).flag("remove_all_prior_fog"); }
    }

    public static Map<String, Legacy> legacy(JsonObject document) {
        JsonDecoder<Legacy> biome = in -> new Legacy(in.object());
        return JsonInput.root(document).get("biomes", biome.members());
    }
}
