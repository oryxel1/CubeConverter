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
import net.pistonmaster.cubeconverter.codec.JsonCodec;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;

import java.util.List;
import java.util.Map;

import static net.pistonmaster.cubeconverter.codec.JsonCodecs.*;
import static net.pistonmaster.cubeconverter.codec.JsonField.field;

/** Distance entries can supply just a color. Absent properties stay absent for pack inheritance. */
public record FogSettings(String identifier, Map<String, Distance> distances, Map<String, Density> density,
                          Map<String, Medium> media) {
    public record Distance(String color, Float start, Float end, String type, Transition transition) {}
    public record Transition(Distance initial, float minimumPercent, float midSeconds, float midPercent, float maxSeconds) {}
    public record Density(Float maxDensity, Float zeroDensityHeight, Float maxDensityHeight, Boolean uniform) {}
    public record Medium(JsonElement scattering, JsonElement absorption) {}

    private static final JsonCodec<Density> DENSITY = JsonCodec.object(
            field("max_density", FLOAT, Density::maxDensity).optional(),
            field("zero_density_height", FLOAT, Density::zeroDensityHeight).optional(),
            field("max_density_height", FLOAT, Density::maxDensityHeight).optional(),
            field("uniform", BOOLEAN, Density::uniform).optional(),
            Density::new);

    private static final JsonCodec<Medium> MEDIUM = JsonCodec.object(
            field("scattering", JSON, Medium::scattering).optional(),
            field("absorption", JSON, Medium::absorption).optional(),
            Medium::new);

    private static final JsonCodec<Distance> INITIAL = JsonCodec.object(
            field("fog_color", STRING, Distance::color).optional(),
            field("fog_start", FLOAT, Distance::start).optional(),
            field("fog_end", FLOAT, Distance::end).optional(),
            field("render_distance_type", STRING, Distance::type).optional(),
            (color, start, end, type) -> new Distance(color, start, end, type, null));

    private static final JsonCodec<Transition> TRANSITION = JsonCodec.object(
            field("init_fog", INITIAL, Transition::initial),
            field("min_percent", FLOAT, Transition::minimumPercent),
            field("mid_seconds", FLOAT, Transition::midSeconds),
            field("mid_percent", FLOAT, Transition::midPercent),
            field("max_seconds", FLOAT, Transition::maxSeconds),
            Transition::new);

    private static Distance distance(JsonInput input) {
        var base = INITIAL.decode(input);
        if (!input.object().has("transition_fog")) return base;
        var transition = input.field("transition_fog");
        if (!transition.object().keySet().containsAll(List.of("init_fog", "min_percent", "mid_seconds", "mid_percent", "max_seconds")))
            return base;
        return new Distance(base.color(), base.start(), base.end(), base.type(), TRANSITION.decode(transition));
    }

    public static final JsonDecoder<FogSettings> SETTINGS = JsonDecoder.of(fog -> {
        var volumetric = fog.objectOrEmpty("volumetric");
        return new FogSettings(fog.field("description").get("identifier", STRING),
                fog.get("distance", JsonDecoder.of(FogSettings::distance).members(), Map.of()),
                volumetric.get("density", DENSITY.map(), Map.of()),
                volumetric.get("media_coefficients", MEDIUM.map(), Map.of()));
    });

    public static final JsonDecoder<FogSettings> DECODER = input -> input.get("minecraft:fog_settings", SETTINGS);

    public static FogSettings read(JsonObject document) { return DECODER.decode(document); }
    public static FogSettings settings(JsonObject fog) { return SETTINGS.decode(fog); }
}
