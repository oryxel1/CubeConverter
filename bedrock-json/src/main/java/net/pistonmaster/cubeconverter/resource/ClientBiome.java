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
    public BedrockCodecs.Color skyRgb() { return component("minecraft:sky_color").get("sky_color", BedrockCodecs.COLOR_255, null); }
    public BedrockCodecs.Color waterRgb() { return component("minecraft:water_appearance").get("surface_color", BedrockCodecs.COLOR_255, null); }
    public String skyColor() { return component("minecraft:sky_color").text("sky_color"); }
    public String waterColor() { return component("minecraft:water_appearance").text("surface_color"); }
    public Float waterOpacity() { return component("minecraft:water_appearance").get("surface_opacity", FLOAT.range(0F, 1F), null); }

    public record Addition(String asset, float chance) {}
    public record Ambience(String loop, String mood, Addition addition) {}
    public record Music(String definition, Float volumeMultiplier, boolean underwaterMusic) {}
    public record Vegetation(BedrockCodecs.Color color, String colorMap, boolean shaded) {}
    public record Precipitation(float ash, float whiteAsh, float redSpores, float blueSpores) {}

    private static final JsonDecoder<Addition> ADDITION = in -> new Addition(in.get("asset", STRING),
            in.get("chance", FLOAT.range(0F, 1F)));

    public Ambience ambience(boolean underwater) {
        var sounds = component("minecraft:ambient_sounds");
        String prefix = underwater ? "underwater_" : "";
        return new Ambience(sounds.text(prefix + "loop"), sounds.text(prefix + "mood"),
                sounds.get(prefix + "addition", ADDITION, null));
    }

    public Music music() {
        var music = component("minecraft:biome_music");
        return new Music(music.text("music_definition"), music.get("volume_multiplier", FLOAT.range(0F, 1F), null),
                music.get("underwater_music", BOOLEAN, false));
    }

    public Vegetation grass() { return vegetation("minecraft:grass_appearance"); }
    public Vegetation foliage() { return vegetation("minecraft:foliage_appearance"); }
    public Vegetation dryFoliage() { return vegetation("minecraft:dry_foliage_color"); }

    private Vegetation vegetation(String name) {
        var value = component(name);
        boolean shaded = value.get("grass_is_shaded", BOOLEAN, false);
        if (value.raw("color") instanceof JsonObject)
            return new Vegetation(null, value.field("color").get("color_map", STRING), shaded);
        return new Vegetation(value.get("color", BedrockCodecs.COLOR_255, null), null, shaded);
    }

    public Precipitation precipitation() {
        var value = component("minecraft:precipitation");
        if (value.object().keySet().stream().filter(key -> switch (key) {
            case "ash", "white_ash", "red_spores", "blue_spores" -> true;
            default -> false;
        }).count() > 1) throw value.expected("at most one precipitation type");
        return new Precipitation(value.get("ash", FLOAT, 0F), value.get("white_ash", FLOAT, 0F),
                value.get("red_spores", FLOAT, 0F), value.get("blue_spores", FLOAT, 0F));
    }

    private String reference(String name) { return component("minecraft:" + name).text(name); }
    public String atmosphereIdentifier() { return reference("atmosphere_identifier"); }
    public String lightingIdentifier() { return reference("lighting_identifier"); }
    public String waterIdentifier() { return reference("water_identifier"); }
    public String colorGradingIdentifier() { return reference("color_grading_identifier"); }
    public String cubemapIdentifier() { return reference("cubemap_identifier"); }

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
