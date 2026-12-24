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
import com.google.gson.JsonPrimitive;
import net.pistonmaster.cubeconverter.codec.CodecException;
import net.pistonmaster.cubeconverter.codec.JsonCodec;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;

import java.util.Map;
import java.util.function.Consumer;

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

    private static final JsonDecoder<String> VALUE = TEXT.primitiveOrDefault(null).wrappedOrDirect("value");
    private static final JsonDecoder<Map<String, String>> ICONS = STRING.membersWhere(ClientItem::isIconName)
            .required("textures").when(value -> value instanceof JsonObject object && object.get("textures") instanceof JsonObject,
                    STRING.when(ClientItem::isIconName, in -> null).wrappedOrDirect("texture")
                            .map(path -> path == null ? Map.of() : Map.of("default", path)));

    private static boolean isIconName(JsonElement value) {
        return value instanceof JsonPrimitive name && name.isString();
    }

    public static final JsonDecoder<ClientItem> DECODER = decoder(COOLDOWN, USE_MODIFIERS);

    static JsonDecoder<ClientItem> recovering(Consumer<CodecException> report) {
        return decoder(component(COOLDOWN, report), component(USE_MODIFIERS, report));
    }

    private static <T> JsonDecoder<T> component(JsonDecoder<T> decoder, Consumer<CodecException> report) {
        return input -> {
            try {
                return decoder.decode(input);
            } catch (CodecException failure) {
                report.accept(failure);
                return null;
            }
        };
    }

    private static JsonDecoder<ClientItem> decoder(JsonDecoder<Cooldown> cooldown, JsonDecoder<UseModifiers> useModifiers) {
        return JsonDecoder.of(input -> {
            var item = input.field("minecraft:item");
            var components = item.objectOrEmpty("components");
            return new ClientItem(item.field("description").get("identifier", STRING),
                    components.get("minecraft:icon", ICONS, Map.of()),
                    components.get("minecraft:display_name", VALUE, null),
                    Boolean.parseBoolean(components.get("minecraft:hand_equipped", VALUE, null)),
                    components.get("minecraft:cooldown", cooldown, null),
                    components.get("minecraft:use_modifiers", useModifiers, null));
        });
    }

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

    public static Map<String, String> icons(JsonElement component) { return ICONS.decode(component); }

    public static String stringValue(JsonElement component) { return VALUE.decode(component); }
}
