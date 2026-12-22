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

import java.util.Map;

import static net.pistonmaster.cubeconverter.resource.Fields.*;

/** Distance entries can supply just a color. Absent properties stay absent for pack inheritance. */
public record FogSettings(String identifier, Map<String, Distance> distances, Map<String, Density> density,
                          Map<String, Medium> media) {
    public record Distance(String color, Float start, Float end, String type, Transition transition) {}
    public record Transition(Distance initial, float minimumPercent, float midSeconds, float midPercent, float maxSeconds) {}
    public record Density(Float maxDensity, Float zeroDensityHeight, Float maxDensityHeight, Boolean uniform) {}
    public record Medium(JsonElement scattering, JsonElement absorption) {}

    public static FogSettings read(JsonObject document) {
        return settings(document.getAsJsonObject("minecraft:fog_settings"));
    }

    public static FogSettings settings(JsonObject fog) {
        var volumetric = object(fog, "volumetric");
        return new FogSettings(fog.getAsJsonObject("description").get("identifier").getAsString(),
                map(object(fog, "distance"), v -> distance(v.getAsJsonObject(), true)),
                map(object(volumetric, "density"), v -> {
                    var d = v.getAsJsonObject();
                    return new Density(number(d, "max_density"), number(d, "zero_density_height"),
                            number(d, "max_density_height"), d.has("uniform") ? d.get("uniform").getAsBoolean() : null);
                }), map(object(volumetric, "media_coefficients"), v -> {
                    var m = v.getAsJsonObject();
                    return new Medium(m.get("scattering"), m.get("absorption"));
                }));
    }

    private static Distance distance(JsonObject value, boolean allowTransition) {
        Transition transition = null;
        if (allowTransition && value.has("transition_fog")) {
            var t = value.getAsJsonObject("transition_fog");
            if (t.has("init_fog") && t.has("min_percent") && t.has("mid_seconds") && t.has("mid_percent") && t.has("max_seconds"))
                transition = new Transition(distance(t.getAsJsonObject("init_fog"), false), number(t, "min_percent"),
                        number(t, "mid_seconds"), number(t, "mid_percent"), number(t, "max_seconds"));
        }
        return new Distance(text(value, "fog_color"), number(value, "fog_start"), number(value, "fog_end"),
                text(value, "render_distance_type"), transition);
    }
}
