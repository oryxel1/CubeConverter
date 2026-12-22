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

import java.util.LinkedHashMap;
import java.util.Map;

import static net.pistonmaster.cubeconverter.codec.JsonCodecs.*;

/** Client item properties. Keep every authored icon variant for resource lookup. */
public record ClientItem(String identifier, Map<String, String> icons, String displayName,
                             boolean handEquipped, Cooldown cooldown, UseModifiers useModifiers) {
    public record Cooldown(String category, float duration) {}
    public record UseModifiers(float movementModifier, boolean emitVibrations, Float useDuration) {}

    public static final JsonCodec<Cooldown> COOLDOWN = JsonCodec.object(
            STRING.fieldOf("category", Cooldown::category),
            FLOAT.fieldOf("duration", Cooldown::duration),
            Cooldown::new);

    public static final JsonCodec<UseModifiers> USE_MODIFIERS = JsonCodec.object(
            FLOAT.fieldOf("movement_modifier", UseModifiers::movementModifier).defaulted(1F),
            BOOLEAN.fieldOf("emit_vibrations", UseModifiers::emitVibrations).defaulted(true),
            FLOAT.optionalFieldOf("use_duration", UseModifiers::useDuration),
            UseModifiers::new);

    public static final JsonDecoder<ClientItem> DECODER = JsonDecoder.of(input -> {
        var item = input.field("minecraft:item");
        var components = item.objectOrEmpty("components");
        return new ClientItem(item.field("description").get("identifier", STRING),
                icons(components.object().get("minecraft:icon")),
                stringValue(components.object().get("minecraft:display_name")),
                Boolean.parseBoolean(stringValue(components.object().get("minecraft:hand_equipped"))),
                components.get("minecraft:cooldown", COOLDOWN, null),
                components.get("minecraft:use_modifiers", USE_MODIFIERS, null));
    });

    public ClientItem {
        icons = Map.copyOf(icons);
    }

    public BedrockCodecs.Identifier id() { return BedrockCodecs.Identifier.parse(identifier); }

    public String icon() {
        return icons.get("default");
    }

    public static ClientItem read(JsonObject document) {
        return DECODER.decode(document);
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
