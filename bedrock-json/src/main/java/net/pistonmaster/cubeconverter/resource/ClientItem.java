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

import java.util.LinkedHashMap;
import java.util.Map;

import static net.pistonmaster.cubeconverter.resource.Fields.*;

/** Client item properties. Keep every authored icon variant for resource lookup. */
public record ClientItem(String identifier, Map<String, String> icons, String displayName,
                             boolean handEquipped, Cooldown cooldown, UseModifiers useModifiers) {
    public record Cooldown(String category, float duration) {}
    public record UseModifiers(float movementModifier, boolean emitVibrations, Float useDuration) {}

    public ClientItem {
        icons = Map.copyOf(icons);
    }

    public String icon() {
        return icons.get("default");
    }

    public static ClientItem read(JsonObject document) {
        var item = document.getAsJsonObject("minecraft:item");
        var components = object(item, "components");
        var cooldown = components.getAsJsonObject("minecraft:cooldown");
        var modifiers = components.getAsJsonObject("minecraft:use_modifiers");
        return new ClientItem(item.getAsJsonObject("description").get("identifier").getAsString(),
                icons(components.get("minecraft:icon")), stringValue(components.get("minecraft:display_name")),
                Boolean.parseBoolean(stringValue(components.get("minecraft:hand_equipped"))),
                cooldown == null ? null : new Cooldown(text(cooldown, "category"), number(cooldown, "duration")),
                modifiers == null ? null : new UseModifiers(
                        modifiers.has("movement_modifier") ? number(modifiers, "movement_modifier") : 1,
                        !modifiers.has("emit_vibrations") || modifiers.get("emit_vibrations").getAsBoolean(),
                        number(modifiers, "use_duration")));
    }

    public static Map<String, String> icons(JsonElement component) {
        if (component instanceof JsonObject icon) {
            if (icon.get("textures") instanceof JsonObject textures) {
                var result = new LinkedHashMap<String, String>();
                textures.entrySet().forEach(entry -> {
                    if (entry.getValue().isJsonPrimitive()) result.put(entry.getKey(), entry.getValue().getAsString());
                });
                return Map.copyOf(result);
            }
            component = icon.get("texture");
        }
        return component != null && component.isJsonPrimitive() ? Map.of("default", component.getAsString()) : Map.of();
    }

    public static String stringValue(JsonElement component) {
        if (component instanceof JsonObject object) component = object.get("value");
        return component != null && component.isJsonPrimitive() ? component.getAsString() : null;
    }
}
