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
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;

import java.util.Map;

import static net.pistonmaster.cubeconverter.resource.Fields.*;

/** Authored client biome. Version selection and legacy pack layering belong to the caller. */
public record ClientBiome(String identifier, JsonObject components) {
    public static final JsonDecoder<ClientBiome> DECODER = JsonDecoder.of(input -> {
        var biome = input.field("minecraft:client_biome");
        return new ClientBiome(biome.field("description").get("identifier", JsonCodecs.STRING),
                biome.get("components", value -> value.object(), new JsonObject()));
    });

    public static ClientBiome read(JsonObject document) { return DECODER.decode(document); }

    public String fogIdentifier() { return text(object(components, "minecraft:fog_appearance"), "fog_identifier"); }
    public String skyColor() { return text(object(components, "minecraft:sky_color"), "sky_color"); }
    public String waterColor() { return text(object(components, "minecraft:water_appearance"), "surface_color"); }
    public Float waterOpacity() { return number(object(components, "minecraft:water_appearance"), "surface_opacity"); }

    public record Legacy(JsonObject source) {
        public String fogIdentifier() { return text(source, "fog_identifier"); }
        public String fogColor() { return text(source, "fog_color"); }
        public String waterFogColor() { return text(source, "water_fog_color"); }
        public Float waterFogDistance() { return number(source, "water_fog_distance"); }
        public String waterColor() { return text(source, "water_surface_color"); }
        public Float waterTransparency() { return number(source, "water_surface_transparency"); }
        public boolean inheritFog() { return source.has("inherit_from_prior_fog") && source.get("inherit_from_prior_fog").getAsBoolean(); }
        public boolean removePriorFog() { return source.has("remove_all_prior_fog") && source.get("remove_all_prior_fog").getAsBoolean(); }
    }

    public static Map<String, Legacy> legacy(JsonObject document) {
        return map(document.getAsJsonObject("biomes"), v -> new Legacy(v.getAsJsonObject()));
    }
}
